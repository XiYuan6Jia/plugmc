package com.xiyuan.plugmc.newyear;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.*;
import static com.xiyuan.plugmc.newyear.FestivalSettings.time;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class FestivalAdmin {
	private final FestivalTokens tokens;

	FestivalAdmin(FestivalTokens tokens) { this.tokens = tokens; }

	void command(CommandSender sender, String[] args) {
		if (!sender.hasPermission("newyear.admin")) {
			sender.sendMessage("没有活动管理权限。");
			return;
		}
		try {
			String op = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
			switch (op) {
				case "reload" -> {
					tokens.reload();
					sender.sendMessage("活动商店已重载 · " + tokens.settings.goods().size() + " 款");
				}
				case "check" -> sender.sendMessage("活动商店 " + tokens.journal.check(tokens.currency()));
				case "give", "reset", "player" -> {
					if (args.length < 3) throw new IllegalArgumentException("请指定在线玩家");
					var target = Bukkit.getPlayerExact(args[2]);
					if (target == null) throw new IllegalArgumentException("目标须在线");
					if (op.equals("player")) {
						if (sender instanceof Player p) profile(p, target.getUniqueId(), target.getName());
						else sender.sendMessage(target.getName() + " 持有 " + tokens.balance(target) + " 枚 · 流水 " + tokens.history(target.getUniqueId()).size() + " 笔");
					} else if (op.equals("give")) {
						int amount = args.length > 3 ? Integer.parseInt(args[3]) : 10;
						var result = grant(sender, target, amount);
						sender.sendMessage(result.message());
					} else {
						String id = args.length > 3 ? args[3] : "all";
						if (!id.equals("all") && !tokens.settings.goods().containsKey(id)) throw new IllegalArgumentException("未知商品");
						sender.sendMessage(tokens.reset(target, id, sender.getName()).message());
					}
				}
				default -> {
					if (sender instanceof Player p) home(p);
					else sender.sendMessage(tokens.journal.summary());
				}
			}
		} catch (Exception e) { sender.sendMessage("活动管理操作未完成 · " + e.getMessage()); }
	}

	private EventTokenService.Result grant(CommandSender operator, Player target, int amount) {
		var result = tokens.grant(target, amount, "admin:" + operator.getName(), UUID.randomUUID().toString());
		if (result.success()) target.sendMessage("收到管理员发放的 " + amount + " 枚岁华通宝。");
		return result;
	}

	private FestivalPage page(Player p, String title) {
		return new FestivalPage(p, tokens.settings, true, title);
	}

	private void home(Player p) {
		var page = page(p, "活动商店与通宝管理");
		page.button(4, GOLD_NUGGET, GOLD, "岁华通宝 · " + (tokens.open() ? "营业中" : "休市"), null,
			tokens.journal.summary(), "发放含管理测试币，消耗为未扣除返还的总额");
		page.button(11, PLAYER_HEAD, YELLOW, "玩家查询与管理", () -> players(p, 0), "持有量、限购、流水、发币和重置");
		page.button(13, WRITABLE_BOOK, AQUA, "全服活动流水", () -> log(p, null, "", 0));
		page.button(15, CHEST, LIGHT_PURPLE, "预览与领取测试纪念品", () -> preview(p), "测试样品单独标记，不占玩家限购");
		for (int i = 0; i < SHOPS.size(); i++) {
			String shop = SHOPS.get(i);
			var sales = tokens.journal.all().stream().filter(e -> e.action() == PURCHASE && shop.equals(e.shop())).toList();
			var lines = new ArrayList<String>();
			lines.add(sales.size() + " 笔 · 收入 " + -sales.stream().mapToInt(EventTokenService.Entry::amount).sum() + " 枚");
			for (var g : tokens.settings.store(shop))
				lines.add(g.name() + " × " + sales.stream().filter(e -> g.id().equals(e.source())).count());
			page.button(28 + i * 2, BARREL, GOLD, title(shop), () -> { p.closeInventory(); p.performCommand("newyear shop " + shop); },
				lines.toArray(String[]::new));
		}
		if (tokens.koi!=null) page.button(22, FISHING_ROD, AQUA, "锦鲤活动管理", ()->tokens.koi.menu.admin.home(p));
		page.button(39, COMPARATOR, GREEN, "流水自检", () -> command(p, new String[]{"admin", "check"}));
		page.button(41, REPEATER, YELLOW, "重载 festival.yml", () -> {
			command(p, new String[]{"admin", "reload"});
			home(p);
		}, "校验失败保留原配置，成功后旧订单页失效");
		page.show(() -> { p.closeInventory(); p.performCommand("admin-menu"); });
	}

	private void players(Player p, int offset) {
		var page = page(p, "活动玩家 · " + (offset / 36 + 1));
		var users = new LinkedHashMap<UUID, String>();
		for (Player online : Bukkit.getOnlinePlayers()) users.put(online.getUniqueId(), online.getName());
		for (var e : new ArrayList<>(tokens.journal.all()).reversed()) users.putIfAbsent(e.player(), e.name());
		int slot = 9;
		for (var user : users.entrySet().stream().skip(offset).limit(36).toList()) {
			UUID id = user.getKey();
			String name = user.getValue();
			var target = Bukkit.getPlayer(id);
			page.button(slot++, PLAYER_HEAD, AQUA, name, () -> profile(p, id, name),
				target == null ? "离线 · 查看历史记录" : "在线 · 持有 " + tokens.balance(target) + " 枚");
		}
		if (offset > 0) page.button(48, PAPER, GREEN, "上页", () -> players(p, offset - 36));
		if (offset + 36 < users.size()) page.button(50, PAPER, GREEN, "下页", () -> players(p, offset + 36));
		page.show(() -> home(p));
	}

	private void profile(Player p, UUID id, String name) {
		var target = Bukkit.getPlayer(id);
		var history = tokens.history(id);
		var page = page(p, "玩家 · " + name);
		Runnable refresh = () -> profile(p, id, name);
		page.button(4, PLAYER_HEAD, AQUA, target != null ? "背包持有 " + tokens.balance(target) + " 枚"
			: history.isEmpty() ? "离线" : "离线 · 上次记录 " + history.getLast().balance() + " 枚", refresh, id.toString(), "不统计箱子和已转交的实物");
		int slot = 9;
		for (var g : tokens.settings.goods().values()) {
			page.button(slot++, Material.valueOf(g.model().toUpperCase(Locale.ROOT)), g.color(), g.name(),
				target == null ? null : () -> confirm(p, target, g.id(), 0, refresh),
				"已购 " + tokens.bought(id, g) + " · " + switch (g.period()) {
					case DAILY -> "每日限 " + g.limit();
					case EVENT -> "活动限 " + g.limit();
					case UNLIMITED -> "不限购";
				}, "在线玩家可点击重置该款限购");
		}
		page.button(48, BOOK, AQUA, "查看流水", () -> log(p, id, name, 0));
		if (target != null) {
			page.button(49, GOLD_NUGGET, GOLD, "发放 10 枚测试币", () -> confirm(p, target, "", 10, refresh));
			page.button(50, GOLD_BLOCK, GOLD, "发放 64 枚测试币", () -> confirm(p, target, "", 64, refresh));
			page.button(51, ANVIL, RED, "重置全部商品限购", () -> confirm(p, target, "all", 0, refresh));
		}
		page.show(() -> players(p, 0));
	}

	private void confirm(Player p, Player target, String product, int amount, Runnable back) {
		var page = page(p, "确认管理操作 · " + target.getName());
		String what = amount > 0 ? "发放 " + amount + " 枚可流通测试币"
			: "重置限购 · " + (product.equals("all") ? "全部商品" : tokens.settings.goods().get(product).name());
		page.button(20, LIME_CONCRETE, YELLOW, what, () -> {
			p.closeInventory();
			var result = amount > 0 ? grant(p, target, amount) : tokens.reset(target, product, p.getName());
			FestivalShop.report(p, result, what);
			back.run();
		}, "目标  " + target.getName(), "操作写入流水，不重置参与奖励或全服库存");
		page.button(24, RED_CONCRETE, RED, "取消", back);
		page.show(back);
	}

	private void preview(Player p) {
		var page = page(p, "纪念品预览 · 点击领取样品");
		int slot = 9;
		for (var g : tokens.settings.goods().values()) {
			if (!g.collectible()) continue;
			page.put(slot++, g.issue(p, "预览", System.currentTimeMillis(), true), () -> {
				p.closeInventory();
				FestivalShop.report(p, tokens.sample(p, g), "已领取测试样品");
				preview(p);
			});
		}
		page.show(() -> home(p));
	}

	private void log(Player p, UUID id, String name, int offset) {
		var entries = (id == null ? new ArrayList<>(tokens.journal.all()) : tokens.history(id)).reversed();
		var page = page(p, "活动流水 · " + (id == null ? "全部" : name) + " · " + (offset / 36 + 1));
		int slot = 9;
		for (var e : entries.stream().skip(offset).limit(36).toList()) {
			String action = switch (e.action()) {
				case KEEPSAKE -> "签纸"; case REWARD -> "领奖"; case ISSUE -> "发放"; case DEBIT -> "扣款"; case REFUND -> "返还";
				case PURCHASE -> "兑换"; case RESET -> "重置"; case SAMPLE -> "样品"; case VISIT -> "逛店";
				case TOUR -> "逛遍四店"; case FIRST_THROW -> "首次投掷"; case FIRST_USE -> "首次使用";
				case EXPERIENCE -> "体验"; case ANGLING -> "垂钓"; case RELEASE -> "放生"; case ROD -> "领竿";
			};
			var g = tokens.settings.goods().get(e.source());
			page.button(slot++, PAPER, e.amount() < 0 ? YELLOW : AQUA, "#" + e.number() + " · " + e.name() + " · " + action,
				() -> profile(p, e.player(), e.name()), time(e.time()) + " · " + (g == null ? e.source() : g.name()),
				"变动 " + e.amount() + " · 当时持有 " + e.balance(), e.reference());
		}
		if (offset > 0) page.button(48, PAPER, GREEN, "上页", () -> log(p, id, name, offset - 36));
		if (offset + 36 < entries.size()) page.button(50, PAPER, GREEN, "下页", () -> log(p, id, name, offset + 36));
		page.show(() -> { if (id == null) home(p); else profile(p, id, name); });
	}
}
