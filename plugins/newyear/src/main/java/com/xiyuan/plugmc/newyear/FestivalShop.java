package com.xiyuan.plugmc.newyear;

import com.xiyuan.plugmc.ui.MenuSound;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventCurrency.text;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.*;
import static com.xiyuan.plugmc.newyear.FestivalSettings.time;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class FestivalShop implements Listener {
	private final NewYearPlugin plugin;
	private final FestivalTokens tokens;
	private final FestivalAdmin admin;

	FestivalShop(NewYearPlugin plugin, FestivalTokens tokens) {
		this.plugin = plugin;
		this.tokens = tokens;
		admin = new FestivalAdmin(tokens);
	}

	String status() {
		return "跨年活动摊 · " + SHOPS.size() + " 家 · " + tokens.settings.goods().size() + " 款 · "
			+ (tokens.open() ? "营业中" : "休市") + " · 岁华通宝 · " + tokens.journal.summary();
	}

	void command(CommandSender sender, String[] args) {
		if (args[0].equalsIgnoreCase("admin")) {
			admin.command(sender, args);
			return;
		}
		if (!(sender instanceof Player p)) {
			sender.sendMessage(status());
			return;
		}
		if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof FestivalPage) return;
		if (args.length == 2 && args[1].equals("sources")) sources(p, "");
		else if (args.length == 2 && args[1].equals("progress")) progress(p);
		else if (args.length == 2 && SHOPS.contains(args[1])) store(p, args[1]);
		else home(p);
	}

	private FestivalPage page(Player p, String name) {
		var s = tokens.settings;
		var page = new FestivalPage(p, s, false, name);
		page.button(4, LANTERN, GOLD, COINS.title() + (tokens.open() ? " · 营业中" : " · 休市"),
			null, "北京时间  " + time(s.start()), "截止时间  " + time(s.end()), "岁华通宝  " + tokens.balance(p) + " 枚 · 背包及副手");
		return page;
	}

	private void home(Player p) {
		var page = page(p, "活动摊 · 岁华城四店");
		for (int i = 0; i < SHOPS.size(); i++) {
			String shop = SHOPS.get(i);
			var list = tokens.settings.store(shop);
			var lines = new ArrayList<String>();
			for (var g : list) lines.add(g.name() + "  " + g.price() + " 枚 · " + quota(p.getUniqueId(), g));
			lines.add("点击进入店铺");
			page.button(10 + i * 2, List.of(PINK_TULIP, FLOWER_POT, CAKE, SWEET_BERRIES).get(i),
				YELLOW, title(shop), () -> store(p, shop), lines.toArray(String[]::new));
		}
		long total = tokens.settings.goods().values().stream().filter(FestivalGoods::collectible).count();
		var history = tokens.history(p.getUniqueId());
		long got = tokens.settings.goods().values().stream().filter(FestivalGoods::collectible)
			.filter(g -> history.stream().anyMatch(e -> e.action() == PURCHASE && e.source().equals(g.id()))).count();
		page.button(30, BOOK, AQUA, "我的收藏  " + got + " / " + total, () -> progress(p), "按本人兑换款式统计，赠送后仍保留记录", "查看各店限购及收藏记录");
		page.button(32, SNOWBALL, AQUA, "瑞雪迎春 · 四店共售", () -> confirm(p, "flowers", tokens.settings.goods().get("snow")),
			"每包 16 个 · 主城无伤害雪仗", "快捷进入花市兑换雪球");
		if (tokens.koi!=null) {
			page.button(28, FISHING_ROD, AQUA, "锦鲤迎春", () -> FestivalSpots.run(p,"newyear koi"),"免费领竿 · 四池垂钓 · 放生换通宝");
			page.button(34, WRITABLE_BOOK, GOLD, "锦鲤图鉴", () -> FestivalSpots.run(p,"newyear koi book"),tokens.koi.stats(p).summary());
		}
		rewards(page, "");
		page.show(() -> {
			p.closeInventory();
			p.performCommand(Bukkit.getPluginManager().isPluginEnabled("server-menu") ? "server-menu:menu world" : "newyear");
		});
	}

	String quota(UUID id, FestivalGoods g) {
		int count = tokens.bought(id, g);
		return "已购 " + count + (g.period() == Period.UNLIMITED ? " · 不限购"
			: (g.period() == Period.DAILY ? " · 今日余 " : " · 本期余 ") + Math.max(0, g.limit() - count));
	}

	private void progress(Player p) {
		var page = page(p, "个人限购与收藏");
		int slot = 9;
		var history = tokens.history(p.getUniqueId());
		for (var g : tokens.settings.goods().values()) {
			String shop = g.shop().equals("all") ? "flowers" : g.shop();
			var first = history.stream().filter(e -> e.action() == PURCHASE && e.source().equals(g.id())).findFirst();
			page.button(slot++, org.bukkit.Material.valueOf(g.model().toUpperCase(Locale.ROOT)), g.color(), g.name(), () -> store(p, shop), title(g.shop()), quota(p.getUniqueId(), g),
				first.map(e -> "首次兑换  " + time(e.time())).orElse("尚未兑换"));
		}
		page.show(() -> { if (!com.xiyuan.plugmc.ui.MenuOrigin.back(p, "collection")) home(p); });
	}

	private void rewards(FestivalPage page, String shop) {
		var p = page.owner;
		if (!tokens.open()) {
			page.button(40, CLOCK, GRAY, "已休市 · 当前仅供浏览", null, "通宝和藏品永久保留");
			return;
		}
		var join = tokens.settings.rewards().get("join");
		var visit = tokens.settings.rewards().get("visit");
		boolean first = tokens.purchased(p.getUniqueId(), REWARD, "join", join.period()) < join.limit();
		page.button(38, GOLD_NUGGET, GOLD, "岁华通宝 · " + tokens.balance(p) + " 枚", () -> sources(p, shop),
			"首次参与 +" + join.amount() + " · 到店各 +" + visit.amount(), "点击查看取得方式和活动时间");
		page.button(40, first ? GOLD_INGOT : GRAY_DYE, first ? YELLOW : GRAY, "首次参与 · " + (first ? "领取 " + join.amount() + " 枚" : "已领取"),
			first ? () -> claim(p, "join", "", shop) : null, "同一位玩家本期只领一次");
		if (!shop.isEmpty()) {
			boolean available = tokens.purchased(p.getUniqueId(), REWARD, "visit_" + shop, visit.period()) < visit.limit();
			page.button(42, available ? EMERALD : GRAY_DYE, available ? GREEN : GRAY, "逛店礼 · " + (available ? "领取 " + visit.amount() + " 枚" : "已领取"),
				available ? () -> claim(p, "visit", shop, shop) : null, "每家店单独领取，按北京时间刷新");
		} else page.button(42, MAP, GREEN, "逛店礼 · 查看四店", () -> sources(p, shop), "进入各店点击逛店礼，单人也能领齐");
	}

	private void sources(Player p, String from) {
		var page = page(p, "怎样获得岁华通宝");
		if (tokens.koi!=null) page.button(42,FISHING_ROD,AQUA,"锦鲤迎春 · 放生祈福",()->FestivalSpots.run(p,"newyear koi"),
			"四池每日合计上限 "+tokens.koi.rules.daily()+" 枚",tokens.koi.stats(p).summary());
		var rule = tokens.settings.rewards().get("visit");
		for (int i = 0; i < SHOPS.size(); i++) {
			String shop = SHOPS.get(i);
			int got = tokens.purchased(p.getUniqueId(), REWARD, "visit_" + shop, rule.period());
			page.button(10 + i * 2, got >= rule.limit() ? GRAY_DYE : GOLD_NUGGET, GOLD, title(shop), () -> store(p, shop),
				"逛店礼  " + rule.amount() + " 枚 · 已领 " + got + "/" + rule.limit(), "进店后点击逛店礼");
		}
		page.button(38, CHERRY_SAPLING, GOLD, "前往许愿树", () -> FestivalSpots.run(p, "newyear wish"),
			"全期一次 " + tokens.settings.rewards().get("wish").amount() + " 枚", WishTree.progress(p, tokens));
		page.button(34, PAINTING, GOLD, "前往合影区", () -> FestivalSpots.run(p, "newyear photo"),
			"全期一次 " + tokens.settings.rewards().get("photo").amount() + " 枚 · " + (tokens.purchased(p.getUniqueId(), REWARD, "photo", Period.EVENT) == 0 ? "未领取" : "已领取"));
		page.button(32, RED_BUNDLE, GOLD, "查看零点红包", () -> FestivalSpots.run(p, "newyear midnight"),
			tokens.settings.rewards().get("midnight").amount() + " 枚 · " + Midnight.state(Midnight.claimed(tokens.history(p.getUniqueId())), tokens.settings, FestivalClock.now()));
		page.button(30, BAMBOO, GOLD, "新年抽签 · 回看", () -> FestivalSpots.run(p, "newyear fortune"),
			"每天 " + tokens.settings.rewards().get("fortune").amount() + " 枚", Fortunes.progress(Fortunes.received(tokens.history(p.getUniqueId()), EventJournal.day(FestivalClock.now()))));
		var riddle = tokens.settings.rewards().get("riddle");
		page.button(28, LANTERN, GOLD, "前往猜灯谜", () -> FestivalSpots.run(p, "newyear riddle"),
			"每题 " + riddle.amount() + " 枚 · 今日 " + tokens.purchased(p.getUniqueId(), REWARD, "riddle", riddle.period()) + "/" + riddle.limit());
		page.button(22, BOOK, AQUA, "先领参与礼，再逛四家店", null, "通宝可以叠放和赠送，不可兑换金币", "休市后保留物品，停止支付");
		boolean first = tokens.purchased(p.getUniqueId(), REWARD, "join", tokens.settings.rewards().get("join").period()) == 0;
		page.button(40, GOLD_INGOT, GOLD, "首次参与 · " + (first ? "领取 " + tokens.settings.rewards().get("join").amount() + " 枚" : "已领取"),
			first ? () -> claim(p, "join", "", from) : null);
		page.show(() -> show(p, from));
	}

	private void show(Player p, String shop) {
		if (shop.isEmpty()) home(p);
		else store(p, shop);
	}

	private void claim(Player p, String source, String shop, String from) {
		var result = tokens.reward(p, source, shop, UUID.randomUUID().toString());
		report(p, result, result.success() ? "领到 " + result.entry().amount() + " 枚岁华通宝" : "");
		show(p, from);
	}

	private void store(Player p, String shop) {
		tokens.visit(p, shop);
		var page = page(p, title(shop) + " · 跨年限定");
		int style = SHOPS.indexOf(shop);
		var trim = List.of(PINK_STAINED_GLASS_PANE, LIME_STAINED_GLASS_PANE, ORANGE_STAINED_GLASS_PANE, RED_STAINED_GLASS_PANE).get(style);
		for (int slot : new int[]{0, 1, 7, 8, 36, 44}) page.button(slot, trim, GRAY, " ", null);
		page.button(13, List.of(PEONY, FLOWER_POT, CAKE, SWEET_BERRIES).get(style), GOLD, title(shop), null,
			List.of("春风送花 · 花笺、花束与盆景", "梅兰花坞 · 清茶、茶盏与茶礼", "金桂飘香 · 糕点、糕印与礼盒", "糖衣映灯 · 糖果、糖画与冰灯").get(style));
		var goods = tokens.settings.store(shop);
		int position = 22 - goods.size() / 2;
		for (var g : goods) {
			if (position == 26) position = 28;
			page.put(position++, offer(p, g), () -> confirm(p, shop, g));
		}
		rewards(page, shop);
		page.show(() -> home(p));
	}

	private ItemStack offer(Player p, FestivalGoods g) {
		var icon = g.icon();
		icon.editMeta(meta -> meta.lore(List.of(text(g.line(), WHITE), text(g.quality() + " · " +
			(g.collectible() ? "永久收藏 · 独立编号" : g.kind() == EventCurrency.Kind.TOY ? "16 个 / 包 · 主城投掷" : "消耗品 · 右键使用"), AQUA),
			text("售价 " + g.price() + " 枚 · 持有 " + tokens.balance(p) + " 枚", GOLD),
			text(quota(p.getUniqueId(), g), YELLOW), text(g.stock() < 0 ? "不限总库存" : "全服剩余 " + Math.max(0, g.stock() - tokens.journal.sold(g.id())), GRAY),
			text("点击查看兑换单", GREEN))));
		return icon;
	}

	private void confirm(Player p, String shop, FestivalGoods g) {
		var page = page(p, "确认兑换 · " + g.name());
		page.put(13, offer(p, g), null);
		String blocked = tokens.blocked(p, shop, g);
		if (blocked != null) page.button(20, GRAY_DYE, GRAY, blocked, () -> store(p, shop), "点击返回店铺");
		else page.button(20, LIME_CONCRETE, GREEN, "支付 " + g.price() + " 枚岁华通宝", () -> {
			p.closeInventory();
			var result = tokens.buy(p, shop, g);
			report(p, result, "已兑换 " + g.name() + " × " + g.quantity());
			p.sendMessage(NewYearPlugin.link("继续逛店", "newyear shop " + shop).append(NewYearPlugin.link("查看四店", "newyear shop")));
		}, "从背包及副手扣除，商品直接放入背包");
		page.button(24, RED_CONCRETE, RED, "取消兑换", () -> store(p, shop));
		page.show(() -> store(p, shop));
	}

	static void report(Player p, EventTokenService.Result result, String title) {
		(result.success() ? MenuSound.SUCCESS : MenuSound.FAIL).play(p);
		p.sendMessage(text((result.success() ? title + " · " : "") + result.message(), result.success() ? GREEN : RED));
	}

	@EventHandler
	public void click(InventoryClickEvent e) {
		if (!(e.getView().getTopInventory().getHolder(false) instanceof FestivalPage page)) return;
		e.setCancelled(true);
		var p = page.owner;
		if (e.getWhoClicked() != p || (!e.isLeftClick() && !e.isRightClick())) return;
		int slot = e.getRawSlot();
		var action = page.actions.get(slot);
		if (action == null) return;
		Bukkit.getScheduler().runTask(plugin, () -> {
			if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != page) return;
			if (page.settings != tokens.settings || page.admin && !p.hasPermission("newyear.admin")) {
				p.closeInventory();
				p.sendMessage(text("权限或活动配置已变化，请重新打开。", RED));
				return;
			}
			(slot == 53 ? MenuSound.CLOSE : slot == 45 ? MenuSound.BACK : MenuSound.OPEN).play(p);
			action.run();
		});
	}

	@EventHandler
	public void drag(InventoryDragEvent e) {
		if (e.getView().getTopInventory().getHolder(false) instanceof FestivalPage) e.setCancelled(true);
	}

	@EventHandler
	public void changeWorld(PlayerChangedWorldEvent e) {
		var p = e.getPlayer();
		if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof FestivalPage) p.closeInventory();
	}
}
