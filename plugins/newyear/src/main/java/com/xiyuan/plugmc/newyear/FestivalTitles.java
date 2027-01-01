package com.xiyuan.plugmc.newyear;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.persistence.PersistentDataType.*;

/** 解锁来源和时间随玩家 UUID 存档。聊天线程只读不可变称号组件。 */
final class FestivalTitles implements Listener {
	enum Badge {
		MARKET("灯市常客", "逛遍四家活动商店", Material.BARREL),
		SCHOLAR("灯谜才子", "北京时间单日答对十道不同灯谜", Material.LANTERN),
		ANGLER("初尝渔乐", "首次钓到锦鲤", Material.FISHING_ROD),
		PLENTY("年年有余", "累计钓到十条锦鲤", Material.SALMON),
		SEASONS("四季有福", "亲手钓齐四池基础锦鲤", Material.CHERRY_LEAVES),
		SHIMMER("流光溢彩", "钓到任意流光锦鲤", Material.GLOW_INK_SAC),
		DRAGON("鱼跃龙门", "钓到岁华龙锦", Material.DRAGON_HEAD),
		CHOSEN("天选锦鲤", "钓到天命锦鲤", Material.NETHER_STAR),
		FISHER("岁华渔翁", "完成一百次有效垂钓", Material.BAMBOO),
		WATCH("守岁人", "2027 年元旦零点正式在线", Material.CLOCK);

		final String label, condition;
		final Material icon;
		Badge(String label, String condition, Material icon) {
			this.label = label;
			this.condition = condition;
			this.icon = icon;
		}

		NamespacedKey field(String suffix) {
			return EventCurrency.key("title_2027_" + name().toLowerCase(Locale.ROOT) + "_" + suffix);
		}

		boolean owned(Player p) {
			return p.getPersistentDataContainer().has(field("at"), LONG);
		}
	}

	record Proof(long at, String source) {}

	static Map<Badge, Proof> evidence(List<Entry> history, boolean present) {
		var earned = new EnumMap<Badge, Proof>(Badge.class);
		Map<Long,Set<String>> days = new HashMap<>();
		KoiLog log = new KoiLog();
		for (Entry e : history) {
			if (e.action() == ANGLING) {
				log.add(e);
				var proof = new Proof(e.time(),"锦鲤迎春 #" + e.number());
				if (log.koi >= 1) earned.putIfAbsent(Badge.ANGLER,proof);
				if (log.koi >= 10) earned.putIfAbsent(Badge.PLENTY,proof);
				if (log.bases() == 4) earned.putIfAbsent(Badge.SEASONS,proof);
				if (log.found.contains(e.shop()+"4")) earned.putIfAbsent(Badge.SHIMMER,proof);
				if (log.found.contains("5")) earned.putIfAbsent(Badge.DRAGON,proof);
				if (log.found.contains("6")) earned.putIfAbsent(Badge.CHOSEN,proof);
				if (log.casts >= 100) earned.putIfAbsent(Badge.FISHER,proof);
			}
			if (e.action() == TOUR && "all".equals(e.source()))
				earned.putIfAbsent(Badge.MARKET, new Proof(e.time(), "四店足迹 #" + e.number()));
			if (e.action() != REWARD || !e.source().equals("riddle") || e.amount() <= 0) continue;
			long day = EventJournal.day(e.time());
			var answers = days.computeIfAbsent(day, k -> new HashSet<>());
			answers.addAll(Riddles.solved(List.of(e), day));
			if (answers.size() >= 10) earned.putIfAbsent(Badge.SCHOLAR, new Proof(e.time(), "灯下答题 #" + e.number()));
		}
		if (present) earned.put(Badge.WATCH, new Proof(FestivalClock.MIDNIGHT, "正式零点在场记录"));
		return earned;
	}

	private static final NamespacedKey EQUIPPED = EventCurrency.key("title_equipped");
	private final FestivalTokens tokens;
	private final Midnight midnight;
	private final Map<UUID,Component> display = new ConcurrentHashMap<>();

	FestivalTitles(NewYearPlugin plugin, FestivalTokens tokens, Midnight midnight) {
		this.tokens = tokens;
		this.midnight = midnight;
		Bukkit.getPluginManager().registerEvents(this, plugin);
		Bukkit.getOnlinePlayers().forEach(this::sync);
	}

	static Badge selected(Player p) {
		String key = p.getPersistentDataContainer().get(EQUIPPED, STRING);
		for (var badge : Badge.values()) if (badge.name().equals(key) && badge.owned(p)) return badge;
		return null;
	}

	static List<NamespacedKey> honors(Player p) {
		return p.getPersistentDataContainer().getKeys().stream()
			.filter(k->k.getNamespace().equals("newyear")&&k.getKey().startsWith("honor_badge_"))
			.sorted(Comparator.comparing(NamespacedKey::getKey)).toList();
	}

	static String honor(Player p) {
		String key=p.getPersistentDataContainer().get(EQUIPPED,STRING);
		if(key==null||!key.startsWith("honor_badge_"))return null;
		return p.getPersistentDataContainer().get(EventCurrency.key(key),STRING);
	}

	static String progress(Player p) {
		var current = selected(p);
		return "已收藏 " + Arrays.stream(Badge.values()).filter(t -> t.owned(p)).count() + "/" + Badge.values().length
			+ " · " + (honor(p)!=null ? "佩戴「"+honor(p)+"」" : current == null ? "未佩戴" : "佩戴「" + current.label + "」");
	}

	static Component honorText(String name){
		if(!"今夜有你".equals(name))return EventCurrency.text("〔"+name+"〕",GOLD);
		String label="【今夜有你】";
		int[] colors={0xffde72,0xffcb55,0xffb54a,0xff9849,0xff7850,0xff6356};
		Component text=Component.empty();
		for(int i=0;i<colors.length;i++)
			text=text.append(Component.text(label.substring(i,i+1),net.kyori.adventure.text.format.TextColor.color(colors[i])));
		return text;
	}

	private void refresh(Player p) {
		var badge = selected(p);
		if (honor(p)!=null) display.put(p.getUniqueId(),honorText(honor(p)));
		else if (badge == null) display.remove(p.getUniqueId());
		else display.put(p.getUniqueId(), EventCurrency.text("〔" + badge.label + "〕", GOLD));
	}

	void sync(Player p) {
		UUID id = p.getUniqueId();
		var data = p.getPersistentDataContainer();
		boolean changed = false;
		for (var e : evidence(tokens.history(id), midnight.present(id)).entrySet()) {
			var badge = e.getKey();
			if (badge.owned(p)) continue;
			data.set(badge.field("at"), LONG, e.getValue().at);
			data.set(badge.field("source"), STRING, e.getValue().source);
			changed = true;
		}
		if (changed) {
			p.saveData();
			if (FestivalClock.now() < FestivalClock.MIDNIGHT - 10000 || FestivalClock.now() > FestivalClock.MIDNIGHT + FestivalClock.END)
				p.sendMessage(NewYearPlugin.link("新称号已收藏 · 查看", "newyear titles"));
		}
		refresh(p);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void join(PlayerJoinEvent e) { sync(e.getPlayer()); }

	@EventHandler
	public void quit(PlayerQuitEvent e) { display.remove(e.getPlayer().getUniqueId()); }

	@EventHandler
	public void earned(FestivalActionEvent event) {
		var e = event.entry();
		if (!tokens.currency().equals(event.currency()) || !(e.action() == ANGLING || e.action() == TOUR || e.action() == REWARD && e.source().equals("riddle"))) return;
		var player = Bukkit.getPlayer(e.player());
		if (player != null) sync(player);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void decorate(AsyncChatEvent e) {
		Component badge = display.get(e.getPlayer().getUniqueId());
		if (badge == null) return;
		var original = e.renderer();
		e.renderer((player, name, message, viewer) -> Component.empty().append(badge)
			.append(original.render(player, name, message, viewer)));
	}

	private void wear(Player p, Badge badge) {
		if (badge == null) p.getPersistentDataContainer().remove(EQUIPPED);
		else if (badge.owned(p)) p.getPersistentDataContainer().set(EQUIPPED, STRING, badge.name());
		p.saveData();
		refresh(p);
		open(p);
	}

	void gallery(Player p,int start) {
		var page=new FestivalPage(p,tokens.settings,false,"荣誉称号 · 永久收藏");
		var items=honors(p);
		for(int i=start;i<Math.min(start+36,items.size());i++){
			var k=items.get(i);
			String name=p.getPersistentDataContainer().get(k,STRING);
			boolean star="今夜有你".equals(name);
			var icon=new org.bukkit.inventory.ItemStack(star?Material.NETHER_STAR:Material.GOLD_INGOT);
			icon.editMeta(m->{
				m.displayName(honorText(name));
				m.lore(List.of(EventCurrency.text("点击佩戴 · "+k.getKey().substring(12).toUpperCase(Locale.ROOT),GRAY),
					EventCurrency.text(star?"2026 跨年限定 · 永久收藏":"年度荣誉 · 永久收藏",GOLD)));
			});
			page.put(9+i-start,icon,()->{
				if(!p.getPersistentDataContainer().has(k,STRING))return;
				p.getPersistentDataContainer().set(EQUIPPED,STRING,k.getKey());p.saveData();refresh(p);open(p);
			});
		}
		if(start>0)page.button(47,Material.ARROW,AQUA,"上一页",()->gallery(p,start-36));
		if(items.size()>start+36)page.button(51,Material.ARROW,AQUA,"下一页",()->gallery(p,start+36));
		page.show(() -> { if (!com.xiyuan.plugmc.ui.MenuOrigin.back(p, "honors")) open(p); });
	}

	void open(Player p) {
		sync(p);
		var current = selected(p);
		var page = new FestivalPage(p, tokens.settings, false, "我的称号 · 永久收藏");
		page.button(4, Material.NAME_TAG, GOLD, progress(p), null, "单选佩戴 · 公开聊天时展示", "活动结束后仍可使用");
		for (var badge : Badge.values()) {
			boolean owned = badge.owned(p);
			var data = p.getPersistentDataContainer();
			page.button(11 + badge.ordinal() / 5 * 18 + badge.ordinal() % 5, owned ? badge.icon : Material.GRAY_DYE,
				owned ? GREEN : GRAY, badge.label + (badge == current ? " · 佩戴中" : owned ? " · 点击佩戴" : " · 未解锁"),
				owned ? () -> wear(p, badge) : null, badge.condition,
				owned ? "解锁 " + FestivalSettings.time(data.get(badge.field("at"), LONG)) : "条件达成后自动收藏",
				owned ? data.getOrDefault(badge.field("source"), STRING, "岁华灯市") : "管理发币、样品和预演不计入");
		}
		if(!honors(p).isEmpty())page.button(40,Material.NETHER_STAR,GOLD,"年度荣誉 · "+honors(p).size(),()->gallery(p,0));
		page.button(49, Material.SHEARS, AQUA, "卸下称号", () -> wear(p, null), "保留所有收藏");
		page.show(() -> FestivalSpots.run(p, Bukkit.getPluginManager().isPluginEnabled("server-menu") ? "server-menu:menu mine-profile" : "newyear"));
	}
}
