package com.xiyuan.plugmc.newyear;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Result.fail;

final class FestivalTokens implements EventTokenService, Listener {
	private final NewYearPlugin plugin;
	private final File config;
	private final EventCurrency currency;
	private final ItemStack coin;
	final EventJournal journal;
	FestivalSettings settings;
	KoiFestival koi;

	FestivalTokens(NewYearPlugin plugin, EventCurrency currency) throws Exception {
		this.plugin = plugin;
		this.currency = currency;
		this.coin = currency.coin();
		config = new File(plugin.getDataFolder(), "festival.yml");
		if (!config.exists()) plugin.saveResource("festival.yml", false);
		reload();
		journal = new EventJournal(plugin.getDataFolder().toPath().resolve("transactions"), currency);
	}

	void extendJanuary() throws Exception {
		var path=config.toPath();
		String original=java.nio.file.Files.readString(path);
		var cfg=FestivalSettings.read(config);
		if(cfg.end()==FestivalSettings.parse("2027-01-06 00:00") && cfg.midnightEnd()==FestivalSettings.parse("2027-01-02 00:00")){
			settings=cfg;
			return;
		}
		if(cfg.end()!=FestivalSettings.parse("2027-01-02 00:00") || original.contains("midnight-end:"))
			throw new IllegalStateException("原配置已改动，请核对");
		String updated=original.replace("end: '2027-01-02 00:00'","end: '2027-01-06 00:00'\nmidnight-end: '2027-01-02 00:00'");
		var temp=path.resolveSibling("festival-january.tmp");
		java.nio.file.Files.writeString(temp,updated);
		var parsed=FestivalSettings.read(temp.toFile());
		if(parsed.end()!=FestivalSettings.parse("2027-01-06 00:00") || parsed.midnightEnd()!=cfg.end()
				|| !original.equals(java.nio.file.Files.readString(path)))throw new IllegalStateException("日期校验失败");
		java.nio.file.Files.move(temp,path,java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		settings=parsed;
	}

	void reload() throws Exception { settings = FestivalSettings.read(config); }
	boolean open() { return settings.open(FestivalClock.now()); }
	@Override public EventCurrency currency() { return currency; }

	@Override public List<Entry> history(UUID pid) {
		return journal.all().stream().filter(e -> e.player().equals(pid)).toList();
	}

	private int count(ItemStack[] items) {
		int total = 0;
		for (int i = 0; i < items.length; i++) {
			if ((i < 36 || i == 40) && coin.isSimilar(items[i])) total += items[i].getAmount();
		}
		return total;
	}

	@Override public int balance(Player p) { return count(p.getInventory().getContents()); }

	// 先在快照上试扣、合堆、放置。没有空间时不触碰真实库存。
	static boolean plan(ItemStack[] slots, ItemStack coin, int amount, ItemStack product) {
		int cost = -amount;
		for (int i = 0; cost > 0 && i < slots.length; i++) {
			if ((i >= 36 && i != 40) || !coin.isSimilar(slots[i])) continue;
			int size = slots[i].getAmount(), used = Math.min(cost, size);
			slots[i] = used == size ? null : slots[i].asQuantity(size - used);
			cost -= used;
		}
		if (cost > 0) return false;
		if (amount <= 0 && product == null) return true;
		ItemStack item = amount > 0 ? coin : product;
		int left = amount > 0 ? amount : item.getAmount();
		for (int i = 0; i < slots.length && left > 0; i++) {
			if ((i >= 36 && i != 40) || !item.isSimilar(slots[i])) continue;
			int size = slots[i].getAmount(), added = Math.min(left, Math.max(0, item.getMaxStackSize() - size));
			slots[i] = slots[i].asQuantity(size + added);
			left -= added;
		}
		for (int i = 0; i < Math.min(36, slots.length) && left > 0; i++) {
			if (slots[i] != null && !slots[i].getType().isAir()) continue;
			int n = Math.min(left, item.getMaxStackSize());
			slots[i] = item.asQuantity(n);
			left -= n;
		}
		return left == 0;
	}

	@EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
	public void join(PlayerJoinEvent e) {
		try { journal.recover(e.getPlayer()); }
		catch (Exception ex) { plugin.getLogger().log(Level.SEVERE, "活动订单恢复失败", ex); }
	}

	// 垂钓、领竿、放生各自只写一张订单。放生时同时替换实物和通宝，不能分两次保存。
	Result settle(Player p, Entry request, ItemStack award, int slot, ItemStack fish) {
		if (!Bukkit.isPrimaryThread() || !p.isOnline() || !p.getUniqueId().equals(request.player())
			|| request.number() != journal.next() || !settings.open(request.time())) return fail("请重新打开锦鲤迎春。");
		ItemStack[] items = p.getInventory().getContents();
		if (request.action() == RELEASE) {
			if (fish == null || slot < 0 || slot >= items.length || !fish.equals(items[slot])
				|| journal.reserved(request.reference())) return fail("锦鲤已移动或已放生。");
			items[slot] = null;
		} else if (request.action() != ANGLING && request.action() != ROD) return fail("无效的垂钓流水。");
		if (!plan(items, coin, request.amount(), award)) return fail("请先腾出一个背包空位，本次未结算。");
		var e = new Entry(request.number(),request.time(),request.player(),request.name(),request.action(),
			request.source(),request.shop(),request.amount(),count(items),request.reference());
		try {
			journal.apply(p,e,items);
		} catch (Exception ex) {
			plugin.getLogger().log(Level.SEVERE,"请核对垂钓订单 #" + e.number(),ex);
			return fail("订单待核对，请重登恢复，勿重复操作。");
		}
		Bukkit.getPluginManager().callEvent(new FestivalActionEvent(currency,e));
		return new Result(true,"已入账",e);
	}

	private Result apply(Player p, Action action, String source, String shop, int amount, String ref, FestivalGoods product) {
		return apply(p, action, source, shop, amount, ref, product, FestivalClock.now());
	}

	private Result apply(Player p, Action action, String source, String shop, int amount, String ref, FestivalGoods product, long now) {
		if (!Bukkit.isPrimaryThread() || !p.isOnline()) return fail("请在线操作。");
		if (source == null || source.isBlank() || ref == null || ref.isBlank()) return fail("缺少业务单号或来源。");
		if (action != REFUND && action != RESET && action != SAMPLE && !settings.open(now)) return fail("不在活动开放时间内。");
		if (history(p.getUniqueId()).stream().anyMatch(e -> e.action() == action && source.equals(e.source()) && ref.equals(e.reference())))
			return fail("本次操作已经处理。");
		var slots = p.getInventory().getContents();
		if (count(slots) + amount < 0) return fail("岁华通宝不足，请先领取活动奖励。");
		long number = journal.next();
		ItemStack item = product == null ? null : product.issue(p, "%06d".formatted(number), now, action == SAMPLE);
		if (!plan(slots, coin, amount, item)) return fail("背包空间不足，未扣款，整理后可重试。");
		var e = new Entry(number, now, p.getUniqueId(), p.getName(), action, source, shop, amount, count(slots), ref);
		try {
			if (product == null && amount == 0) journal.record(e);
			else journal.apply(p, e, slots);
		} catch (Exception ex) {
			plugin.getLogger().log(Level.SEVERE, "活动订单写入异常 #" + number, ex);
			return fail("订单 #" + number + " 写入异常，请联系管理员核对。");
		}
		Bukkit.getPluginManager().callEvent(new FestivalActionEvent(currency, e));
		return new Result(true, "订单 #" + number + " · 背包 " + e.balance() + " 枚", e);
	}

	// A single playerdata save covers both items, the badge and the journal receipt.
	boolean memorial(Player p,String code,ItemStack star,Runnable attach){
		if(!Bukkit.isPrimaryThread()||!p.isOnline())return false;
		String source="honors_2026_tonight";
		var badge=EventCurrency.key("honor_badge_"+code.toLowerCase(Locale.ROOT));
		try{
			journal.recover(p);
			for(var row:history(p.getUniqueId()))if(row.action()==ISSUE&&source.equals(row.source()))
				return code.equals(row.reference())&&p.getPersistentDataContainer().has(badge);
			if(p.getPersistentDataContainer().has(badge))return false;
			var contents=p.getInventory().getContents();
			if(!plan(contents,coin,0,star)||!plan(contents,coin,10,null))return false;
			var e=new Entry(journal.next(),FestivalClock.now(),p.getUniqueId(),p.getName(),ISSUE,
				source,"",10,count(contents),code);
			journal.apply(p,e,contents,attach,()->p.getPersistentDataContainer().remove(badge));
			Bukkit.getPluginManager().callEvent(new FestivalActionEvent(currency,e));
			return true;
		}catch(Exception ex){
			plugin.getLogger().log(Level.SEVERE,"年度纪念奖励待核对 "+code,ex);
			return false;
		}
	}

	@Override public Result grant(Player p, int amount, String source, String reference) {
		if (amount <= 0 || amount > 1024) return fail("发放数量无效。");
		return apply(p, ISSUE, source, "", amount, reference, null);
	}

	@Override public Result debit(Player p, int amount, String source, String reference) {
		if (amount <= 0 || amount > 1024) return fail("扣除数量无效。");
		return apply(p, DEBIT, source, "", -amount, reference, null);
	}

	@Override public Result refund(Player p, long debitNumber) {
		var debit = journal.get(debitNumber);
		if (debit == null || debit.action() != DEBIT || !debit.player().equals(p.getUniqueId())) return fail("未找到对应扣款。");
		return apply(p, REFUND, debit.source(), "", -debit.amount(), Long.toString(debitNumber), null);
	}

	@Override public Result reward(Player p, String source, String reference) {
		return reward(p, source, "", reference);
	}

	Result reward(Player p, String source, String shop, String reference) {
		if (!"join".equals(source) && !"visit".equals(source)) return fail("请从对应玩法领取奖励。");
		return reward(p, source, shop, reference, FestivalClock.now());
	}

	// 只有完成对应玩法后才能进入结算。资格、周期、限额与落账共用同一时刻。
	Result earned(Player p, String source, String key, long now) {
		if ("midnight".equals(source) && now < FestivalClock.MIDNIGHT) return fail("红包将在元旦零点开放。");
		if ("midnight".equals(source) && now >= settings.midnightEnd()) return fail("红包领取已结束。");
		return reward(p, source, "", currency.eventId() + "/" + currency.issueYear() + "/" + source + "/" + key, now);
	}

	private Result reward(Player p, String source, String shop, String reference, long now) {
		if (!Bukkit.isPrimaryThread()) return fail("请在主线程操作。");
		var rule = settings.rewards().get(source);
		if (rule == null || rule.min() <= 0 || ("visit".equals(source) && !SHOPS.contains(shop))) return fail("奖励未开放。");
		String key = shop.isEmpty() ? source : source + "_" + shop;
		if (rule.period() != Period.UNLIMITED && journal.count(p.getUniqueId(), REWARD, key, rule.period(), now) >= rule.limit())
			return fail("本期奖励已经领取。");
		int amount = ThreadLocalRandom.current().nextInt(rule.min(), rule.max() + 1);
		return apply(p, REWARD, key, shop, amount, reference, null, now);
	}

	int purchased(UUID id, Action action, String key, Period period) {
		return journal.count(id, action, key, period, FestivalClock.now());
	}

	int bought(UUID id, FestivalGoods product) {
		return purchased(id, PURCHASE, product.id(), product.period());
	}

	String blocked(Player p, String shop, FestivalGoods g) {
		if (!open()) return "活动已休市";
		if (settings.goods().get(g.id()) != g || !SHOPS.contains(shop) || !settings.store(shop).contains(g)) return "商品已变更，请重新进店";
		if (g.period() != Period.UNLIMITED && bought(p.getUniqueId(), g) >= g.limit()) return "已达个人限购";
		if (g.stock() >= 0 && journal.sold(g.id()) >= g.stock()) return "商品已售罄";
		if (balance(p) < g.price()) return "岁华通宝不足";
		return null;
	}

	Result buy(Player p, String shop, FestivalGoods g) {
		String reason = blocked(p, shop, g);
		if (reason != null) return fail(reason);
		return apply(p, PURCHASE, g.id(), shop, -g.price(), UUID.randomUUID().toString(), g);
	}

	void milestone(Player p, Action action, String source) {
		if (!open() || purchased(p.getUniqueId(), action, source, Period.EVENT) > 0) return;
		apply(p, action, source, "", 0, "first", null);
	}

	void visit(Player p, String shop) {
		milestone(p, VISIT, shop);
		if (SHOPS.stream().allMatch(s -> purchased(p.getUniqueId(), VISIT, s, Period.EVENT) > 0))
			milestone(p, TOUR, "all");
	}

	Result paper(Player p, Entry reward) {
		var slip = Fortunes.saved(reward);
		if (slip == null || journal.get(reward.number()) != reward || !p.getUniqueId().equals(reward.player())
			|| reward.action() != REWARD || !"fortune".equals(reward.source())) return fail("尚未抽取这张签。");
		return apply(p, KEEPSAKE, "fortune", "tea", 0, reward.reference(), slip.paper(EventJournal.day(reward.time())));
	}

	Result sample(Player admin, FestivalGoods product) {
		if (!admin.hasPermission("newyear.admin") || !product.collectible()) return fail("不可领取样品。");
		return apply(admin, SAMPLE, product.id(), product.shop(), 0, UUID.randomUUID().toString(), product);
	}

	Result reset(Player target, String product, String operator) {
		return apply(target, RESET, product, "", 0, operator + "/" + UUID.randomUUID(), null);
	}
}
