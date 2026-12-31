package com.xiyuan.plugmc.newyear;

import com.xiyuan.plugmc.hub.*;
import com.xiyuan.plugmc.ui.ArcadeGuard;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

import static com.xiyuan.plugmc.newyear.EventCurrency.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.KoiItems.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.persistence.PersistentDataType.LONG;

final class KoiFestival {
	final FestivalTokens tokens;
	final KoiMenu menu;
	final KoiGarden garden;
	final KoiFishing fishing;
	private final Path path;
	KoiRules rules;
	private final Set<Long> sent = new HashSet<>();

	KoiFestival(NewYearPlugin plugin,FestivalTokens tokens) throws Exception {
		this.tokens = tokens;
		path = plugin.getDataFolder().toPath().resolve("koi.yml");
		if (!Files.exists(path)) plugin.saveResource("koi.yml",false);
		reload(null,null);
		garden = Objects.requireNonNull(Bukkit.getServicesManager().load(KoiGarden.class),"未找到岁华城锦鲤池");
		garden.bind(this::open, () -> rules.blessed(FestivalClock.now()));
		menu = new KoiMenu(this,plugin);
		fishing = new KoiFishing(this,plugin);
		Bukkit.getScheduler().runTaskTimer(plugin,this::notice,20,20);
	}

	void reload(String key,Object value) throws Exception {
		YamlConfiguration config = new YamlConfiguration();
		config.load(path.toFile());
		if (key!=null) config.set(key,value);
		var next = KoiRules.read(config);
		if (key!=null) {
			Path tmp = path.resolveSibling("koi.yml.tmp");
			Files.writeString(tmp,config.saveToString());
			Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
		}
		rules = next;
	}

	boolean open() { return rules.enabled() && tokens.open(); }

	private void notice() {
		if (!open()) return;
		long now = FestivalClock.now();
		long[] times = {rules.start()-300000, rules.start(), rules.end()};
		String[] messages = {"五分钟后，四池锦鲤赐福。一起去桥边等好运！","锦鲤赐福开始，金光入水，稀有钓获机会提升！","赐福落幕，带上今晚的好运，回广场等烟花吧！"};
		for (int i=0;i<3;i++) if (now>=times[i] && now<times[i]+2000 && sent.add(times[i]))
			for (Player p:Bukkit.getOnlinePlayers()) p.sendMessage(text(messages[i],GOLD)
				.append(NewYearPlugin.link(i==2 ? "前往广场" : "前往鱼池",i==2 ? "hub visit plaza" : "newyear koi")));
	}

	KoiLog stats(Player p) { return KoiLog.of(tokens.history(p.getUniqueId())); }

	KoiPond near(Player p) {
		if (ArcadeGuard.active(p) || p.getGameMode()==GameMode.SPECTATOR) return null;
		for (var pond : KoiPond.values()) if (pond.near(p.getLocation())) return pond;
		return null;
	}

	boolean ready(Player p,KoiPond pond) {
		return p.isOnline() && open() && pond!=null && pond==near(p) && pond.ready(p.getWorld());
	}

	Entry order(Player p,Action action,KoiPond pond,int amount,String ref) {
		return new Entry(tokens.journal.next(),FestivalClock.now(),p.getUniqueId(),p.getName(),action,"koi",pond.name(),amount,0,ref);
	}

	boolean validRod(Player p,ItemStack item) {
		if (!rod(item)) return false;
		long number = item.getPersistentDataContainer().getOrDefault(key("rod_order"),LONG,-1L);
		Entry e = tokens.journal.get(number);
		return e!=null && e.action()==ROD && e.player().equals(p.getUniqueId()) && rod(e).equals(item)
			&& number==tokens.history(p.getUniqueId()).stream().filter(row -> row.action()==ROD).mapToLong(Entry::number).max().orElse(0);
	}

	void issue(Player p) {
		KoiPond pond = near(p);
		if (!ready(p,pond)) { p.sendMessage("请在开放时到池边领竿。"); return; }
		long last = stats(p).rod;
		if (last>0) {
			Entry e = tokens.journal.get(last);
			if (p.getInventory().containsAtLeast(rod(e),1) || p.getEnderChest().containsAtLeast(rod(e),1)
				|| rod(e).equals(p.getItemOnCursor())) { p.sendMessage("钓竿已在背包或末影箱。"); return; }
			if (FestivalClock.now()-e.time()<60000) { p.sendMessage("上次领取后满一分钟才可补领。"); return; }
		}
		var e = order(p,ROD,pond,0,"rod");
		var result = tokens.settle(p,e,rod(e),-1,null);
		p.sendMessage(result.success() ? "拿在主手，对准桥外的水面右键。听到水声再收竿！" : result.message());
	}

	void land(Player p,KoiPond pond,Location at) {
		if (!ready(p,pond)) return;
		var rng = ThreadLocalRandom.current();
		long now = FestivalClock.now();
		if (p.getInventory().firstEmpty()<0) {
			p.sendMessage("背包已满，本次不计次数，请先留一个空位。");
			return;
		}
		int grade = rules.draw(stats(p),pond.name(),now,rng);
		int mm = grade<3 ? 0 : rng.nextInt(220,981) + (grade-3)*70;
		int g = (int)(Math.round(Math.pow(mm/100.,3) * rng.nextDouble(1.1,1.9))*10);
		var data = new KoiLog.Catch(grade,mm,g,rules.blessed(now));
		var e = new Entry(tokens.journal.next(),now,p.getUniqueId(),p.getName(),ANGLING,"koi",pond.name(),0,0,data.encode());
		ItemStack item = grade>=2 ? item(e,false) : null;
		var result = tokens.settle(p,e,item,-1,null);
		if (!result.success()) { p.sendMessage(result.message()); return; }
		if (grade<3) {
			String[] slips = {"愿你所行皆坦途。","愿新岁有花，也有闲。","愿远行皆有归期。","愿旧友常在，新知常来。","愿杯中有茶，灯下有人。"};
			p.sendMessage(text(switch(grade) {
				case 0 -> "小鱼摆了摆尾，游回荷叶下。";
				case 1 -> "福笺 · " + slips[rng.nextInt(slips.length)];
				default -> "一瓣新莲落在你手心，岁华莲瓣已收藏。";
			},YELLOW));
			return;
		}
		garden.splash(at,pond,false);
		var line = text((grade==6 ? "【天降祥瑞】" : grade==5 ? "【鱼跃龙门】" : "")+p.getName()+" 在"+pond.title
			+"钓到了"+QUALITY.get(grade)+"「"+title(pond,grade)+"」"+KoiLog.Catch.size(mm,g),grade>=5 ? GOLD : AQUA)
			.hoverEvent(item.asHoverEvent()).append(NewYearPlugin.link("去桥边","hub visit "+pond.name()));
		for (Player viewer:Bukkit.getOnlinePlayers()) if (viewer==p || grade>=5 || grade==4 && viewer.getWorld()==p.getWorld()
			&& viewer.getLocation().distanceSquared(p.getLocation())<=32*32) viewer.sendMessage(line);
	}

	Entry verified(ItemStack item) {
		if (item==null || item.getType()!=Material.ECHO_SHARD || item.getAmount()!=1) return null;
		Long id = item.getPersistentDataContainer().get(key("koi_order"),LONG);
		if (id==null || id<=0 || tokens.journal.reserved(serial(id))) return null;
		var e = tokens.journal.get(id);
		return e!=null && e.action()==ANGLING && KoiLog.Catch.read(e).grade()>=3 && item(e,false).equals(item) ? e : null;
	}

	void release(Player p,Entry fish,int slot,KoiPond pond) {
		if (!ready(p,pond) || verified(p.getInventory().getItem(slot))!=fish) {
			p.sendMessage("已离开池边、鱼已移动或编号已放生。"); return;
		}
		int grade = KoiLog.Catch.read(fish).grade(), amount = VALUE.get(grade);
		Entry e = order(p,RELEASE,pond,amount,serial(fish.number()));
		if (!stats(p).fits(amount,rules.daily(),e.time())) { p.sendMessage("今日剩余额度不足，整条锦鲤留在背包。"); return; }
		var result = tokens.settle(p,e,null,slot,item(fish,false));
		if (!result.success()) { p.sendMessage(result.message()); return; }
		Location loc = p.getLocation();
		Location water = new Location(p.getWorld(),pond.x+.5+(loc.getX()>pond.x ? 7 : -9),65,
			pond.z+.5+Math.clamp(loc.getZ()-pond.z,-12,12));
		garden.splash(water,pond,true);
		p.sendMessage(text("你将"+title(KoiPond.valueOf(fish.shop()),grade)+"放归"+pond.title+"，获得 "+amount+" 枚岁华通宝。愿来年"+pond.wish+"！",GOLD));
	}

	String check() {
		Set<String> refs = new HashSet<>();
		int casts=0, fish=0, paid=0;
		for (Entry e:tokens.journal.all()) {
			if (e.action()==ANGLING) {
				casts++;
				if (KoiLog.Catch.read(e).grade()>=3) fish++;
			}
			if (e.action()==RELEASE) {
				var caught = tokens.journal.get(Long.parseLong(e.reference().substring(9)));
				if (!refs.add(e.reference()) || caught==null || caught.action()!=ANGLING || !serial(caught.number()).equals(e.reference())
					|| VALUE.get(KoiLog.Catch.read(caught).grade())!=e.amount()) throw new IllegalStateException("放生单异常 #"+e.number());
				paid+=e.amount();
			}
		}
		long ok = Arrays.stream(KoiPond.values()).filter(pond -> pond.ready(Bukkit.getWorld("hub"))).count();
		return "锦鲤迎春 · "+(open() ? "开放" : "关闭")+" · 水池 "+ok+"/4 · 垂钓 "+casts+" · 锦鲤 "+fish
			+" · 放生 "+refs.size()+" · 通宝 "+paid+" · 待核对 "+tokens.journal.unsettled();
	}
}
