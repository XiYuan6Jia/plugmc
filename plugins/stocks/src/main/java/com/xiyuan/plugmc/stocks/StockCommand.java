package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.KlineBar;
import com.xiyuan.plugmc.stocks.core.KlineChart;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.Money;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /stock 只作为打开可视化界面的便捷入口；玩家所有买卖/领取/看 K 线都在菜单子页里点击完成。
 * /stock admin ... 仅供控制台/OP 做结算、对账、停牌、追加做市资金等运维操作。
 */
final class StockCommand implements CommandExecutor, TabCompleter {
	private final StocksPlugin plugin;
	private final MarketEngine engine;
	private final StockGui gui;
	private final StockChat chat;
	private final EconomyService economy;

	StockCommand(StocksPlugin plugin, MarketEngine engine, StockGui gui, StockChat chat, EconomyService economy) {
		this.plugin = plugin;
		this.engine = engine;
		this.gui = gui;
		this.chat = chat;
		this.economy = economy;
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (args.length == 0) {
			if (sender instanceof Player player) {
				if (!player.hasPermission("stock.use")) {
					sender.sendMessage(StockText.component("&c你没有权限使用虚拟公司交易所。"));
					return true;
				}
				gui.openHome(player);
			} else {
				sender.sendMessage(StockText.component("&6虚拟公司交易所 &7· 玩家请在游戏内从服务器菜单进入，或 /stock"));
			}
			return true;
		}
		String sub = args[0].toLowerCase(Locale.ROOT);
		if (sender instanceof Player player && sub.equals("holdings")) {
			if (player.hasPermission("stock.use")) gui.openHoldings(player);
			else player.sendMessage("没有使用交易所的权限。");
			return true;
		}
		if (sender instanceof Player player && sub.equals("manage")) {
			if (player.hasPermission("admin-menu.use")) gui.openAdmin(player);
			return true;
		}
		if (sub.equals("kline")) {
			kline(sender, args);
			return true;
		}
		if (!sub.equals("admin")) {
			sender.sendMessage(StockText.component("&e请直接输入 &f/stock &e打开交易所界面；所有买卖都在界面里点击完成。"));
			sender.sendMessage(StockText.component("&7也可以输入 &f/stock kline <公司代码> [页码] &7在聊天栏查看日 K 线。"));
			return true;
		}
		if (!sender.hasPermission("stock.admin")) {
			sender.sendMessage(StockText.component("&c你没有权限执行交易所管理操作。"));
			return true;
		}
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
		try {
			switch (action) {
				case "status" -> status(sender);
				case "doctor" -> doctor(sender);
				case "settle" -> {
					MarketEngine.SettlementResult result = plugin.settleNow(System.currentTimeMillis());
					sender.sendMessage(StockText.component("&a已执行营业周期结算：发放实物 " + result.grants.size() + " 笔，无股东滚存 " + result.carriedPool.keySet()));
				}
				case "reload" -> {
					plugin.reloadConfig();
					plugin.applyReload(StockConfig.load(plugin.getConfig(), economy.getDecimalPlaces()));
					sender.sendMessage(StockText.component("&a交易所配置已重载（运行参数与事件单价；结构变更仍需重启）。"));
				}
				case "halt" -> {
					if (args.length < 3) { sender.sendMessage(StockText.component("&c用法：/stock admin halt <公司代码> [原因]")); return true; }
					CompanySpec spec = engine.spec(args[2]);
					if (spec == null) { sender.sendMessage(StockText.component("&c没有这家公司：" + args[2])); return true; }
					String reason = args.length > 3 ? String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length)) : "管理员停牌";
					engine.halt(spec.code(), reason);
					plugin.saveNow();
					sender.sendMessage(StockText.component("&a" + spec.name() + " 已停牌：" + reason));
				}
				case "resume" -> {
					if (args.length < 3) { sender.sendMessage(StockText.component("&c用法：/stock admin resume <公司代码>")); return true; }
					CompanySpec spec = engine.spec(args[2]);
					if (spec == null) { sender.sendMessage(StockText.component("&c没有这家公司：" + args[2])); return true; }
					engine.resume(spec.code());
					plugin.saveNow();
					sender.sendMessage(StockText.component("&a" + spec.name() + " 已复牌。"));
				}
				case "fund" -> {
					if (args.length < 4) { sender.sendMessage(StockText.component("&c用法：/stock admin fund <公司代码> <金额>")); return true; }
					CompanySpec spec = engine.spec(args[2]);
					if (spec == null) { sender.sendMessage(StockText.component("&c没有这家公司：" + args[2])); return true; }
					BigDecimal amount = new BigDecimal(args[3]);
					if (engine.fundCompany(spec.code(), amount, "STOCK_EXCHANGE_ADMIN_FUND")) {
						plugin.saveNow();
						sender.sendMessage(StockText.component("&a已向 " + spec.name() + " 做市专户追加 " + Money.fixed2(amount) + " 金币，当前 " + economy.format(engine.quote(spec.code()).cash())));
					} else {
						sender.sendMessage(StockText.component("&c追加失败：" + engine.lastError()));
					}
				}
				case "kline" -> {
					if (args.length < 3 || !(sender instanceof Player player)) { sender.sendMessage(StockText.component("&c玩家在游戏内使用：/stock admin kline <公司代码>")); return true; }
					chat.sendKline(player, args[2]);
				}
				case "grant" -> {
					if (args.length < 5) { sender.sendMessage(StockText.component("&c用法：/stock admin grant <玩家名> <公司代码> <股数>")); return true; }
					Player target = Bukkit.getPlayerExact(args[2]);
					CompanySpec spec = engine.spec(args[3]);
					if (target == null || spec == null) { sender.sendMessage(StockText.component("&c找不到在线玩家或公司。")); return true; }
					int shares = Integer.parseInt(args[4]);
					// 测试辅助：等价于以当前价买入并从做市库存扣减，仍走真实账本
					if (engine.buy(target.getUniqueId(), target.getName(), spec.code(), shares, System.currentTimeMillis())) {
						plugin.saveNow();
						sender.sendMessage(StockText.component("&a已为 " + target.getName() + " 买入 " + shares + " 股 " + spec.name() + "。"));
					} else {
						sender.sendMessage(StockText.component("&c失败：" + engine.lastError()));
					}
				}
				default -> sender.sendMessage(StockText.component("&e用法：/stock admin status|doctor|settle|reload|halt <代码> [原因]|resume <代码>|fund <代码> <金额>|kline <代码>|grant <玩家> <代码> <股数>"));
			}
		} catch (RuntimeException exception) {
			sender.sendMessage(StockText.component("&c操作失败：" + exception.getMessage()));
		}
		return true;
	}

	private void status(CommandSender sender) {
		long now = System.currentTimeMillis();
		sender.sendMessage(StockText.component("&6—— 虚拟公司交易所状态 ——"));
		sender.sendMessage(StockText.component("&7下次结算：&f" + chat.time(engine.nextSettlementAt()) + " &7（还有 " + chat.countdown(engine.nextSettlementAt(), now) + "）"
			+ " &8| &7news 联动：" + (plugin.newsAvailable() ? "&a开" : "&c关")));
		for (CompanySpec spec : engine.specs().values()) {
			MarketEngine.Quote q = engine.quote(spec.code());
			if (q == null) continue;
			sender.sendMessage(StockText.component("&f" + spec.code() + " " + spec.name() + " &7现价 &e" + Money.fixed2(q.mid())
				+ " &7买一 &a" + Money.fixed2(q.bid()) + " &7卖一 &c" + Money.fixed2(q.ask())
				+ " &7V &f" + q.value().setScale(2, java.math.RoundingMode.HALF_UP)
				+ " &7库存 &f" + q.inventory() + "/" + q.initialInventory()
				+ " &7专户 &e" + economy.format(q.cash())
				+ " &7周期营收 &f" + Money.fixed2(q.openCycleRevenue()) + " &7分红池 &f" + Money.fixed2(q.openCycleDividendPool())
				+ (q.halted() ? " &c[停牌]" : "")));
		}
	}

	/**
	 * 玩家兼容入口：/stock kline <公司代码> [页码]。
	 * 页码对玩家是 1-based：不传=第 1 页（最近 8 个交易日），2=再往前 8 个交易日；内部转为 0-based 交给 {@link StockChat#sendKline(Player, String, int)}。
	 * 聊天栏翻页按钮执行的就是这条命令，由点击的玩家自己执行。
	 */
	private void kline(CommandSender sender, String[] args) {
		if (!(sender instanceof Player player)) {
			sender.sendMessage(StockText.component("&c该命令仅限玩家在游戏内使用：/stock kline <公司代码> [页码]"));
			sender.sendMessage(StockText.component("&7控制台请用 &f/stock admin kline <公司代码>&7；可选公司代码：&f" + String.join(" / ", engine.specs().keySet())));
			return;
		}
		if (!player.hasPermission("stock.use")) {
			sender.sendMessage(StockText.component("&c你没有权限使用虚拟公司交易所。"));
			return;
		}
		if (args.length < 2 || args.length > 3) {
			klineUsage(sender);
			return;
		}
		CompanySpec spec = engine.spec(args[1]);
		if (spec == null) {
			sender.sendMessage(StockText.component("&c没有这家公司：" + args[1]));
			klineUsage(sender);
			return;
		}
		int page = 1;
		if (args.length == 3) {
			try {
				page = Integer.parseInt(args[2].trim());
			} catch (NumberFormatException exception) {
				page = -1;
			}
			if (page < 1) {
				sender.sendMessage(StockText.component("&c页码必须是大于等于 1 的整数（1=最新，2=再早 8 天，依次类推）。"));
				klineUsage(sender);
				return;
			}
		}
		chat.sendKline(player, spec.code(), page - 1);
	}

	private void klineUsage(CommandSender sender) {
		sender.sendMessage(StockText.component("&e用法：/stock kline <公司代码> [页码] &7（页码从 1 起：1=最新 8 天，2=再早 8 天，依次类推）"));
		sender.sendMessage(StockText.component("&7可选公司代码：&f" + String.join(" / ", engine.specs().keySet())));
	}

	private void doctor(CommandSender sender) {
		sender.sendMessage(StockText.component("&6—— 交易所对账 ——"));
		boolean all = true;
		for (MarketEngine.AuditCheck check : engine.auditChecks()) {
			all &= check.passed();
			sender.sendMessage(StockText.component((check.passed() ? "&a✔ " : "&c✘ ") + check.name() + " &8" + check.detail()));
		}
		sender.sendMessage(StockText.component(all ? "&a全部通过" : "&c存在异常项，请检查"));
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		List<String> out = new ArrayList<>();
		if (args.length == 1) {
			out.add("admin");
			out.add("kline");
		} else if (args.length == 2 && args[0].equalsIgnoreCase("admin")) {
			out.addAll(List.of("status", "doctor", "settle", "reload", "halt", "resume", "fund", "kline", "grant"));
		} else if (args.length == 3 && args[0].equalsIgnoreCase("admin") && !args[1].equalsIgnoreCase("grant")) {
			out.addAll(engine.specs().keySet());
		} else if (args[0].equalsIgnoreCase("kline") && args.length == 2) {
			out.addAll(engine.specs().keySet());
		} else if (args[0].equalsIgnoreCase("kline") && args.length == 3) {
			for (int page = 1; page <= 6; page++) {
				out.add(String.valueOf(page));
			}
		}
		return out.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
	}
}
