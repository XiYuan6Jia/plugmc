package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.ui.MenuSound;
import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.Money;
import com.xiyuan.plugmc.stocks.core.PlayerAccount;
import com.xiyuan.plugmc.stocks.core.Stake;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 虚拟公司交易所的全部可视化界面（Bukkit 箱子 GUI）：
 * 首页行情 → 公司详情 → 买入/卖出数量页（逐股报价预览、-/+ 步进、确认成交）
 * 以及我的持仓、经营快报、管理员页。所有交互全部点击完成，玩家不需要输入任何指令。
 */
final class StockGui implements Listener {
	private final StocksPlugin plugin;
	private final MarketEngine engine;
	private final EconomyService economy;
	private final StockChat chat;
	/** 每位玩家当前在买入/卖出数量页选择的股数。 */
	private final Map<UUID, Integer> selectedShares = new HashMap<>();

	StockGui(StocksPlugin plugin, MarketEngine engine, EconomyService economy, StockChat chat) {
		this.plugin = plugin;
		this.engine = engine;
		this.economy = economy;
		this.chat = chat;
	}

	enum Screen {
		HOME,
		COMPANY,
		TRADE,
		HOLDINGS,
		FEED,
		ADMIN,
		ADMIN_COMPANY
	}

	static final class Holder implements InventoryHolder {
		final Screen screen;
		final String code;
		final int page;
		final Inventory inventory;
		final Map<Integer, Runnable> actions = new HashMap<>();

		Holder(Screen screen, String code, int page, String title, int rows) {
			this.screen = screen;
			this.code = code == null ? "" : code;
			this.page = page;
			this.inventory = Bukkit.createInventory(this, rows * 9, StockText.component(title));
		}

		@Override
		public Inventory getInventory() {
			return inventory;
		}
	}

	void closeAll() {
		for (Player player : Bukkit.getOnlinePlayers()) {
			if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder) {
				player.closeInventory();
			}
		}
	}

	private static final int SLOT_BACK = 45;
	private static final int SLOT_CLOSE = 49;
	private static final int SLOT_REFRESH = 53;

	// ==================== 首页：行情 ====================

	void openHome(Player player) {
		Holder holder = new Holder(Screen.HOME, "", 0, "&8虚拟公司交易所 &7· 行情", 6);
		fill(holder);
		long now = System.currentTimeMillis();
		BigDecimal balance = economy.getBalance(player.getUniqueId());
		holder.inventory.setItem(4, item(Material.GOLD_INGOT, "&6&l虚拟公司交易所",
			"&7用 &e金币 &7买卖虚拟公司股票，官方做市商随时报价",
			"&7你的余额：&e" + economy.format(balance),
			"&7下次分红外加结算：&f" + chat.countdown(engine.nextSettlementAt(), now) + "后",
			"&8真实服务器活动 → 公司营收 → 股价与实物分红"));

		List<String> codes = new ArrayList<>(engine.specs().keySet());
		int[] slots = {20, 21, 22, 23, 24};
		for (int i = 0; i < codes.size() && i < slots.length; i++) {
			String code = codes.get(i);
			MarketEngine.Quote quote = engine.quote(code);
			CompanySpec spec = engine.spec(code);
			if (quote == null) continue;
			PlayerAccount account = engine.account(player.getUniqueId());
			int shares = account == null || account.stakes.get(code) == null ? 0 : account.stakes.get(code).shares;
			BigDecimal change = quote.changePercent(2);
			String color = change.signum() > 0 ? "&c" : change.signum() < 0 ? "&a" : "&e";
			String arrow = change.signum() > 0 ? "▲" : change.signum() < 0 ? "▼" : "■";
			List<String> lore = new ArrayList<>();
			lore.add("&7" + spec.tagline());
			lore.add(" ");
			lore.add("&7现价：&e" + Money.fixed2(quote.mid()) + "  今日 " + color + arrow + String.format("%.2f%%", change.abs()));
			lore.add("&7你买入价 &c" + Money.fixed2(quote.ask()) + "  &8| &7你卖出价 &a" + Money.fixed2(quote.bid()));
			lore.add("&7每股价值：&f" + quote.value().setScale(2, RoundingMode.HALF_UP) + "  &7涨跌停：无");
			lore.add("&7本周期营收：&f" + Money.fixed2(quote.openCycleRevenue()) + "  分红池：&f" + Money.fixed2(quote.openCycleDividendPool()));
			lore.add("&7分红实物：&f" + plugin.itemName(spec.dividendItem()));
			if (quote.halted()) lore.add("&c已停牌：" + quote.haltReason());
			lore.add(shares > 0 ? "&d你持有：" + shares + " 股" : "&8你未持有");
			lore.add("&e点击查看详情 / 买卖 / K 线");
			holder.inventory.setItem(slots[i], item(materialOf(spec.material(), Material.PAPER), "&6&l" + spec.name() + " &7(" + spec.code() + ")", lore));
			holder.actions.put(slots[i], () -> openCompany(player, code));
		}

		if (plugin.getServer().getPluginManager().isPluginEnabled("server-menu")) {
			holder.inventory.setItem(SLOT_BACK, item(Material.ARROW, "&e返回交易与经济"));
			holder.actions.put(SLOT_BACK, () -> player.performCommand("server-menu:menu economy"));
		}
		// 底部功能区
		holder.inventory.setItem(38, item(Material.CHEST, "&e我的持仓", "&7查看持股、成本、浮盈与分红", "&8点击进入"));
		holder.actions.put(38, () -> openHoldings(player));
		int pending = engine.pendingTotal(player.getUniqueId());
		holder.inventory.setItem(40, item(Material.HOPPER, "&e经营快报", "&7看看服务器里谁在养这些公司", "&8点击查看"));
		holder.actions.put(40, () -> openFeed(player, 0));
		holder.inventory.setItem(42, pending > 0 ? item(Material.EMERALD, "&a待领分红：&e" + pending + " 件", "&7点击一次性领取到背包", "&e点击领取") : item(Material.GRAY_DYE, "&7暂无待领分红", "&7结算时会自动尝试放进背包", "&7放不下的会存到这里"));
		holder.actions.put(42, () -> claim(player));
		if (player.hasPermission("stock.admin")) {
			holder.inventory.setItem(44, item(Material.COMMAND_BLOCK, "&c交易所管理", "&7结算、停牌、追加做市资金", "&8管理员专用"));
			holder.actions.put(44, () -> openAdmin(player));
		}
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c关闭"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		holder.inventory.setItem(SLOT_REFRESH, item(Material.COMPASS, "&b刷新行情", "&7重新读取最新报价"));
		holder.actions.put(SLOT_REFRESH, () -> openHome(player));
		player.openInventory(holder.inventory);
	}

	// ==================== 公司详情 ====================

	void openCompany(Player player, String code) {
		CompanySpec spec = engine.spec(code);
		MarketEngine.Quote quote = spec == null ? null : engine.quote(code);
		if (spec == null || quote == null) {
			openHome(player);
			return;
		}
		Holder holder = new Holder(Screen.COMPANY, spec.code(), 0, "&8" + spec.name() + " &7· 公司详情", 6);
		fill(holder);
		long now = System.currentTimeMillis();
		BigDecimal change = quote.changePercent(2);
		String color = change.signum() > 0 ? "&c" : change.signum() < 0 ? "&a" : "&e";
		String arrow = change.signum() > 0 ? "▲" : change.signum() < 0 ? "▼" : "■";

		holder.inventory.setItem(4, item(materialOf(spec.material(), Material.PAPER), "&6&l" + spec.name() + " &7(" + spec.code() + ")",
			"&7" + spec.tagline(),
			" ",
			"&7做市报价（你买入 / 你卖出）：",
			"&7卖一价 &c" + Money.fixed2(quote.ask()) + "  &8| &7买一价 &a" + Money.fixed2(quote.bid()),
			"&7现价（中间价）：&e" + Money.fixed2(quote.mid()) + "  " + color + arrow + String.format("%.2f%%", change.abs()),
			"&7每股价值 V：&f" + quote.value().setScale(2, RoundingMode.HALF_UP),
			"&7上一参考价：&f" + Money.fixed2(quote.referencePrice())));

		// 行情/经营数据
		holder.inventory.setItem(20, item(Material.GOLD_INGOT, "&6价格与股份",
			"&7现价：&e" + Money.fixed2(quote.mid()) + " 金币/股",
			"&7每股价值 V：&f" + quote.value().setScale(2, RoundingMode.HALF_UP),
			"&7总股本：&f" + quote.totalShares() + " 股（柜台初始 " + quote.initialInventory() + " 股）",
			"&7柜台剩余可卖：&f" + quote.inventory() + " 股",
			"&7参考价：&f" + Money.fixed2(quote.referencePrice())));
		holder.inventory.setItem(22, item(Material.EMERALD, "&a经营与分红",
			"&7本周期营收：&f" + Money.fixed2(quote.openCycleRevenue()),
			"&7本周期分红池：&f" + Money.fixed2(quote.openCycleDividendPool()) + "（分红品折算价 " + Money.fixed2(spec.dividendUnitValue()) + "）",
			"&7上周期营收：&f" + Money.fixed2(quote.lastCycleRevenue()),
			"&7上周期分红池：&f" + Money.fixed2(quote.lastCycleDividendPool()),
			"&7分红实物：&f" + plugin.itemName(spec.dividendItem()),
			"&8营收的一半留存进公司抬高 V，另一半进分红池"));
		holder.inventory.setItem(24, item(Material.DIAMOND, "&b分红怎么拿",
			"&7每个营业周期结算一次，按结算时玩家之间的",
			"&7持股比例把分红池折成 &f" + plugin.itemName(spec.dividendItem()) + " 发放",
			"&7做市商库存股与创始锁定股不参与分红",
			"&7满 1 个自动入背包，零头累计到下次",
			"&7下次结算：&f" + chat.countdown(engine.nextSettlementAt(), now) + "后"));
		holder.inventory.setItem(30, item(Material.BOOK, "&e经营快报 · 最近影响",
			chat.feedLines(spec.code(), 6).isEmpty() ? new String[]{"&7还没有影响这家公司的记录", "&7去做对应的事，营收会实时涨"} : chat.feedLines(spec.code(), 6).toArray(String[]::new)));
		BigDecimal balance = economy.getBalance(player.getUniqueId());
		List<String> posLore = new ArrayList<>(java.util.Arrays.asList(positionLines(player, spec.code())));
		posLore.add(" ");
		posLore.add("&7钱包余额：&e" + economy.format(balance));
		holder.inventory.setItem(32, item(Material.PAPER, "&e我的持仓", posLore));

		// 操作按钮
		if (quote.halted()) {
			holder.inventory.setItem(11, item(Material.RED_STAINED_GLASS_PANE, "&c已停牌，暂停买卖", "&7原因：" + (quote.haltReason().isBlank() ? "管理员停牌" : quote.haltReason())));
		} else {
			holder.inventory.setItem(11, item(Material.LIME_WOOL, "&a买入（做多）", "&7按卖一价逐股成交", "&7现金买入股份，上涨后卖出赚差价", "&7满 1 股起买，单笔最多 " + engine.config().maxOrderShares() + " 股", "&e点击选择买入数量"));
			holder.actions.put(11, () -> openTrade(player, spec.code(), true));
			holder.inventory.setItem(15, item(Material.RED_WOOL, "&c卖出", "&7按买一价逐股成交", "&7把手里的股份卖回给做市商", "&e点击选择卖出数量"));
			holder.actions.put(15, () -> openTrade(player, spec.code(), false));
		}
		holder.inventory.setItem(13, item(Material.BOOKSHELF, "&b查看日 K 线（聊天栏）",
			"&7把这支股票最近 8 个交易日的日 K 线",
			"&7用蜡烛图画在聊天栏，并附每天开高低收精确价格",
			"&7可在聊天栏点击按钮翻看更早交易日",
			"&7只发给你自己看",
			"&e点击后在聊天栏查看"));
		holder.actions.put(13, () -> chat.sendKline(player, spec.code()));
		holder.inventory.setItem(SLOT_BACK, item(Material.ARROW, "&e返回交易所首页"));
		holder.actions.put(SLOT_BACK, () -> openHome(player));
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c关闭"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		holder.inventory.setItem(SLOT_REFRESH, item(Material.COMPASS, "&b刷新", "&7刷新报价与数据"));
		holder.actions.put(SLOT_REFRESH, () -> openCompany(player, spec.code()));
		player.openInventory(holder.inventory);
	}

	private String[] positionLines(Player player, String code) {
		PlayerAccount account = engine.account(player.getUniqueId());
		Stake stake = account == null ? null : account.stakes.get(code);
		if (stake == null || stake.shares <= 0) {
			return new String[]{"&8你当前没有持有这家公司的股份"};
		}
		StockChat.PositionView view = chat.position(account, code);
		return new String[]{
			"&7持股：&f" + stake.shares + " 股",
			"&7买入均价：&f" + view.avgCost().toPlainString(),
			"&7当前卖出价：&f" + Money.fixed2(engine.quote(code).bid()),
			"&7持仓市值：&f" + Money.fixed2(view.marketValue()) + "  浮动盈亏：" + (view.unrealized().signum() >= 0 ? "&c+" : "&a") + Money.fixed2(view.unrealized()),
			"&7分红零头：&f" + new BigDecimal(stake.dividendCarry).setScale(2, RoundingMode.DOWN).toPlainString() + " 份",
			stake.pendingCount() > 0 ? "&a待领分红：" + stake.pendingCount() + " 件" : "&8暂无待领分红"
		};
	}

	// ==================== 买入/卖出数量页 ====================

	private void openTrade(Player player, String code, boolean buy) {
		CompanySpec spec = engine.spec(code);
		MarketEngine.Quote quote = spec == null ? null : engine.quote(code);
		if (spec == null || quote == null) {
			openHome(player);
			return;
		}
		if (quote.halted()) {
			player.sendMessage(StockText.component("&c" + spec.name() + " 已停牌，暂停买卖。"));
			openCompany(player, code);
			return;
		}
		BigDecimal balance = economy.getBalance(player.getUniqueId());
		int max = buy ? engine.maxAffordableBuy(player.getUniqueId(), code, balance) : engine.maxSellable(player.getUniqueId(), code);
		int selected = selectedShares.getOrDefault(player.getUniqueId(), 0);
		if (selected <= 0 && max > 0) selected = Math.min(max, 1);
		if (selected > max) selected = Math.max(0, max);
		selectedShares.put(player.getUniqueId(), selected);
		final int chosenShares = selected;

		String title = "&8" + spec.name() + " &7· " + (buy ? "买入" : "卖出") + "数量";
		Holder holder = new Holder(Screen.TRADE, spec.code(), buy ? 1 : 0, title, 6);
		fill(holder);
		MarketEngine.OrderPreview preview = buy
			? engine.previewBuy(player.getUniqueId(), code, selected, balance)
			: engine.previewSell(player.getUniqueId(), code, selected);

		holder.inventory.setItem(4, item(materialOf(spec.material(), Material.PAPER), "&6&l" + spec.name() + " &7· " + (buy ? "&a买入" : "&c卖出"),
			"&7行情：卖一 &c" + Money.fixed2(quote.ask()) + " &8| &7买一 &a" + Money.fixed2(quote.bid()),
			buy ? "&7钱包余额：&e" + economy.format(balance) + "  最多可买 &f" + max + " 股"
				: "&7你持有 &f" + engine.maxSellable(player.getUniqueId(), code) + " 股  最多可卖 &f" + max + " 股",
			buy ? "&7柜台可卖总量：&f" + quote.inventory() + " 股" : "&7做市现金：&e" + economy.format(quote.cash())));

		// 数量：中间大号数量，左右步进
		holder.inventory.setItem(22, item(Material.PAPER, "&e已选数量：&f&l" + selected + " &e股",
			"&7点击下方按钮调整数量",
			preview.valid() ? (buy ? "&7预计应付：&6" + Money.fixed2(preview.cashAmount()) + " 金币（货款 " + Money.fixed2(preview.goodsTotal()) + (preview.tax().signum() > 0 ? " + 税 " + Money.fixed2(preview.tax()) : "") + "）"
				: "&7预计到账：&6" + Money.fixed2(preview.cashAmount()) + " 金币（货款 " + Money.fixed2(preview.goodsTotal()) + (preview.tax().signum() > 0 ? " − 税 " + Money.fixed2(preview.tax()) : "") + "）")
				: "&c" + preview.error()));

		// 从左到右依次为 −10、−5、−1、数量、+1、+5、+10。
		holder.inventory.setItem(19, item(Material.RED_STAINED_GLASS_PANE, "&c−10 股", "&7减少 10 股"));
		holder.actions.put(19, () -> stepTrade(player, code, buy, -10));
		holder.inventory.setItem(20, item(Material.RED_STAINED_GLASS_PANE, "&c−5 股", "&7减少 5 股"));
		holder.actions.put(20, () -> stepTrade(player, code, buy, -5));
		holder.inventory.setItem(21, item(Material.RED_STAINED_GLASS_PANE, "&c−1 股", "&7减少 1 股"));
		holder.actions.put(21, () -> stepTrade(player, code, buy, -1));
		holder.inventory.setItem(23, item(Material.LIME_STAINED_GLASS_PANE, "&a+1 股", "&7增加 1 股"));
		holder.actions.put(23, () -> stepTrade(player, code, buy, 1));
		holder.inventory.setItem(24, item(Material.LIME_STAINED_GLASS_PANE, "&a+5 股", "&7增加 5 股"));
		holder.actions.put(24, () -> stepTrade(player, code, buy, 5));
		holder.inventory.setItem(25, item(Material.LIME_STAINED_GLASS_PANE, "&a+10 股", "&7增加 10 股"));
		holder.actions.put(25, () -> stepTrade(player, code, buy, 10));
		holder.inventory.setItem(30, item(Material.EMERALD_BLOCK, "&a最大（" + max + " 股）", "&7按当前余额/持仓/库存/单笔上限", "&7自动填入最多可" + (buy ? "买" : "卖") + "的数量"));
		holder.actions.put(30, () -> {
			MenuSound.change(player, chosenShares, max);
			selectedShares.put(player.getUniqueId(), max);
			openTrade(player, code, buy);
		});
		// 逐股报价预览：取前 9 档成交价
		List<String> priceLines = new ArrayList<>();
		priceLines.add("&7逐股成交价（台阶价，买越多越贵 / 卖越多越便宜）：");
		int shown = 0;
		for (BigDecimal price : preview.prices()) {
			if (shown >= 12) {
				priceLines.add("&8……共 " + preview.prices().size() + " 股，其余略");
				break;
			}
			priceLines.add("&8  #" + (shown + 1) + " &f" + Money.fixed2(price));
			shown++;
		}
		holder.inventory.setItem(32, item(Material.GOLD_INGOT, "&6价格预览",
			priceLines.isEmpty() ? new String[]{"&c" + (preview.error().isBlank() ? "请先选择数量" : preview.error())} : priceLines.toArray(String[]::new)));
		holder.inventory.setItem(34, item(Material.BOOKSHELF, "&b看日 K 线（聊天栏）",
			"&7把这支股票最近 8 个交易日的日 K 线",
			"&7用蜡烛图画在聊天栏，并附每天开高低收精确价格",
			"&7可在聊天栏点击按钮翻看更早交易日",
			"&7只发给你自己看",
			"&e点击在聊天栏查看"));
		holder.actions.put(34, () -> chat.sendKline(player, code));

		// 确认按钮
		boolean canConfirm = preview.valid() && selected > 0;
		holder.inventory.setItem(40, canConfirm
			? item(buy ? Material.LIME_CONCRETE : Material.RED_CONCRETE, buy ? "&a&l确认买入 " + selected + " 股" : "&c&l确认卖出 " + selected + " 股",
				buy ? "&7将从钱包扣 &6" + Money.fixed2(preview.cashAmount()) + " 金币" : "&7将向钱包入 &6" + Money.fixed2(preview.cashAmount()) + " 金币",
				"&7成交后不可撤销（可再反向交易）", "&e点击立即成交")
			: item(Material.GRAY_CONCRETE, "&8暂时无法成交", "&7" + (preview.error().isBlank() ? "请选择要交易的股数" : preview.error())));
		if (canConfirm) {
			holder.actions.put(40, () -> confirmTrade(player, code, buy, chosenShares));
		} else {
			holder.actions.put(40, () -> MenuSound.FAIL.play(player));
		}
		holder.inventory.setItem(45, item(Material.ARROW, "&e返回公司详情"));
		holder.actions.put(45, () -> openCompany(player, spec.code()));
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c取消"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		player.openInventory(holder.inventory);
	}

	private void stepTrade(Player player, String code, boolean buy, int delta) {
		int current = selectedShares.getOrDefault(player.getUniqueId(), 0);
		BigDecimal balance = economy.getBalance(player.getUniqueId());
		int max = buy ? engine.maxAffordableBuy(player.getUniqueId(), code, balance) : engine.maxSellable(player.getUniqueId(), code);
		int next = max == 0 ? 0 : Math.clamp((long) current + delta, 1, max);
		MenuSound.change(player, current, next);
		selectedShares.put(player.getUniqueId(), next);
		openTrade(player, code, buy);
	}

	private void confirmTrade(Player player, String code, boolean buy, int shares) {
		CompanySpec spec = engine.spec(code);
		if (spec == null || shares <= 0) {
			openCompany(player, code);
			return;
		}
		long now = System.currentTimeMillis();
		boolean success = buy
			? engine.buy(player.getUniqueId(), player.getName(), code, shares, now)
			: engine.sell(player.getUniqueId(), player.getName(), code, shares, now);
		MenuSound.result(player, success);
		if (!success) {
			player.sendMessage(StockText.component("&c交易失败：" + (engine.lastError().isBlank() ? "未知原因" : engine.lastError())));
			openTrade(player, code, buy);
			return;
		}
		try {
			plugin.saveNow();
		} catch (RuntimeException exception) {
			plugin.getLogger().severe("成交后保存 state.json 失败：" + exception.getMessage());
		}
		BigDecimal balance = economy.getBalance(player.getUniqueId());
		player.sendMessage(StockText.component((buy ? "&a已买入 " : "&a已卖出 ") + "&f" + shares + " 股 &6" + spec.name()
			+ " &7，现价 &e" + Money.fixed2(engine.quote(code).mid()) + " &7，钱包余额 &e" + economy.format(balance)));
		openCompany(player, code);
	}

	// ==================== 我的持仓 ====================

	void openHoldings(Player player) {
		Holder holder = new Holder(Screen.HOLDINGS, "", 0, "&8虚拟公司交易所 &7· 我的持仓", 6);
		fill(holder);
		PlayerAccount account = engine.account(player.getUniqueId());
		BigDecimal balance = economy.getBalance(player.getUniqueId());
		int totalMarket = 0;
		int totalPending = 0;
		int slot = 9;
		if (account != null) {
			for (String code : engine.specs().keySet()) {
				Stake stake = account.stakes.get(code);
				if (stake == null) continue;
				if (stake.shares > 0) {
					CompanySpec spec = engine.spec(code);
					StockChat.PositionView view = chat.position(account, code);
					List<String> lore = new ArrayList<>();
					lore.add("&7持股：&f" + stake.shares + " 股  &8| &7买入均价：&f" + view.avgCost().toPlainString());
					lore.add("&7当前卖出价：&f" + Money.fixed2(engine.quote(code).bid()) + "  &7市值：&f" + Money.fixed2(view.marketValue()));
					lore.add("&7浮动盈亏：" + (view.unrealized().signum() >= 0 ? "&c+" : "&a") + Money.fixed2(view.unrealized()) + " &8(成本 " + Money.fixed2(view.costBasis()) + ")");
					lore.add("&7分红零头：&f" + new BigDecimal(stake.dividendCarry).setScale(4, RoundingMode.DOWN).toPlainString() + " 份  &7累计已得份数：&f" + new BigDecimal(stake.totalDividendUnits).setScale(2, RoundingMode.DOWN).toPlainString());
					lore.add("&7已领实物：" + itemsText(stake.receivedItems));
					lore.add(stake.pendingItems.isEmpty() ? "&8暂无待领分红" : "&a待领分红：" + itemsText(stake.pendingItems));
					lore.add("&e点击进入公司详情（可卖出）");
					holder.inventory.setItem(slot++, item(materialOf(spec.material(), Material.PAPER), "&6" + spec.name() + " &7(" + code + ")", lore));
					final String target = code;
					holder.actions.put(slot - 1, () -> openCompany(player, target));
					totalMarket += view.marketValue().intValue();
				}
				totalPending += stake.pendingCount();
			}
		}
		if (slot == 9) {
			holder.inventory.setItem(22, item(Material.GRAY_DYE, "&7你还没有持有任何公司股份", "&7返回首页挑一家公司买入吧", "&7真实活动会提升公司业绩与分红"));
		}
		holder.inventory.setItem(4, item(Material.GOLD_INGOT, "&6我的持仓",
			"&7钱包余额：&e" + economy.format(balance),
			"&7持仓市值（按当前卖出价）：&e" + Money.fixed2(BigDecimal.valueOf(totalMarket)),
			"&7待领分红：&f" + totalPending + " 件",
			"&8持有股票 = 股东，每个营业周期按持股比例分实物"));
		holder.inventory.setItem(40, totalPending > 0 ? item(Material.EMERALD, "&a领取全部分红 &7(" + totalPending + " 件)", "&7把待领实物放进背包", "&7背包放不下的继续保留待领", "&e点击领取") : item(Material.GRAY_DYE, "&7暂无待领分红", "&8待领是离线或背包满时暂存的实物分红"));
		holder.actions.put(40, () -> claim(player));
		holder.inventory.setItem(SLOT_BACK, item(Material.ARROW, "&e返回交易所首页"));
		holder.actions.put(SLOT_BACK, () -> openHome(player));
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c关闭"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		player.openInventory(holder.inventory);
	}

	private String itemsText(Map<String, Integer> items) {
		if (items == null || items.isEmpty()) return "&8无";
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, Integer> entry : items.entrySet()) {
			if (sb.length() > 0) sb.append("&7、");
			sb.append("&f").append(plugin.itemName(entry.getKey())).append(" ×").append(entry.getValue());
		}
		return sb.toString();
	}

	private void claim(Player player) {
		int delivered = plugin.claimAll(player);
		int left = engine.pendingTotal(player.getUniqueId());
		MenuSound.result(player, delivered > 0);
		if (delivered > 0) {
			player.sendMessage(StockText.component("&a已领取 " + delivered + " 件实物分红到背包" + (left > 0 ? "，背包满，仍有 " + left + " 件待领" : "")));
		} else if (left > 0) {
			player.sendMessage(StockText.component("&c背包已满，无法领取，请先腾出空间。"));
		} else {
			player.sendMessage(StockText.component("&7没有待领分红。"));
		}
		// 回到之前的页面刷新
		Inventory top = player.getOpenInventory().getTopInventory();
		if (top.getHolder(false) instanceof Holder holder) {
			if (holder.screen == Screen.HOLDINGS) {
				openHoldings(player);
				return;
			}
			if (holder.screen == Screen.ADMIN || holder.screen == Screen.ADMIN_COMPANY) {
				openAdmin(player);
				return;
			}
		}
		openHome(player);
	}

	// ==================== 经营快报 ====================

	void openFeed(Player player, int page) {
		Holder holder = new Holder(Screen.FEED, "", page, "&8交易所 &7· 经营快报 &8(" + (page + 1) + ")", 6);
		fill(holder);
		List<String> lines = chat.feedLines(null, 1000);
		int perPage = 28;
		int pages = Math.max(1, (lines.size() + perPage - 1) / perPage);
		int safe = Math.max(0, Math.min(page, pages - 1));
		holder.inventory.setItem(4, item(Material.BOOK, "&6经营快报",
			"&7服务器里真实发生的事，正在给公司带来营收",
			"&7挖矿→深岩矿业 &8| &7收获→金穗农庄 &8| &7炼铁→赤炉钢铁",
			"&7钓鱼→蓝湾渔业 &8| &7商店/市场/拍卖/收购成交→远方商行",
			"&7每页 28 条，共 " + lines.size() + " 条 · 第 " + (safe + 1) + "/" + pages + " 页"));
		int start = safe * perPage;
		for (int i = 0; i < perPage && start + i < lines.size(); i++) {
			String raw = lines.get(start + i);
			// 解析公司名用于配色图标
			Material icon = Material.PAPER;
			for (CompanySpec spec : engine.specs().values()) {
				if (raw.contains(spec.name())) {
					icon = materialOf(spec.material(), Material.PAPER);
					break;
				}
			}
			holder.inventory.setItem(9 + i, item(icon, "&f" + stripColor(raw), "&8服务器真实经营事件"));
		}
		if (lines.isEmpty()) {
			holder.inventory.setItem(22, item(Material.GRAY_DYE, "&7暂时还没有经营记录", "&7去挖矿、种地、炼铁、钓鱼或做一笔买卖试试"));
		}
		if (safe > 0) {
			holder.inventory.setItem(47, item(Material.ARROW, "&e上一页"));
			holder.actions.put(47, () -> openFeed(player, safe - 1));
		}
		if (safe + 1 < pages) {
			holder.inventory.setItem(51, item(Material.ARROW, "&e下一页"));
			holder.actions.put(51, () -> openFeed(player, safe + 1));
		}
		holder.inventory.setItem(SLOT_BACK, item(Material.ARROW, "&e返回交易所首页"));
		holder.actions.put(SLOT_BACK, () -> openHome(player));
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c关闭"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		player.openInventory(holder.inventory);
	}

	private String stripColor(String raw) {
		return raw.replaceAll("&[0-9a-fk-or]", "");
	}

	// ==================== 管理员页 ====================

	void openAdmin(Player player) {
		if (!player.hasPermission("stock.admin")) {
			player.sendMessage(StockText.component("&c你没有权限管理交易所。"));
			return;
		}
		Holder holder = new Holder(Screen.ADMIN, "", 0, "&8交易所 &7· 管理", 6);
		fill(holder);
		long now = System.currentTimeMillis();
		StringBuilder fundSummary = new StringBuilder();
		for (CompanySpec spec : engine.specs().values()) {
			MarketEngine.Quote quote = engine.quote(spec.code());
			if (quote == null) continue;
			if (fundSummary.length() > 0) fundSummary.append(" &8| ");
			fundSummary.append("&f").append(spec.code()).append(" &e").append(Money.fixed2(quote.cash()));
		}
		holder.inventory.setItem(4, item(Material.COMMAND_BLOCK, "&c&l交易所管理",
			"&7下次自动结算：&f" + chat.time(engine.nextSettlementAt()),
			"&7做市专户现金：" + fundSummary,
			"&7点击下方公司可单独停牌/复牌、追加资金、单独结算"));

		List<String> codes = new ArrayList<>(engine.specs().keySet());
		int[] slots = {20, 21, 22, 23, 24};
		for (int i = 0; i < codes.size() && i < slots.length; i++) {
			String code = codes.get(i);
			MarketEngine.Quote quote = engine.quote(code);
			CompanySpec spec = engine.spec(code);
			if (quote == null) continue;
			holder.inventory.setItem(slots[i], item(materialOf(spec.material(), Material.PAPER), "&6" + spec.name() + " &7(" + code + ")" + (quote.halted() ? " &c[停牌]" : " &a[交易中]"),
				"&7现价：&e" + Money.fixed2(quote.mid()) + "  柜台库存：&f" + quote.inventory() + "/" + quote.initialInventory() + " 股",
				"&7做市专户现金：&e" + economy.format(quote.cash()),
				"&7本周期营收：&f" + Money.fixed2(quote.openCycleRevenue()) + "  分红池：&f" + Money.fixed2(quote.openCycleDividendPool()),
				"&7每股价值 V：&f" + quote.value().setScale(2, RoundingMode.HALF_UP),
				quote.halted() ? "&c停牌原因：" + quote.haltReason() : "&a正常交易",
				"&e点击管理这家公司"));
			final String target = code;
			holder.actions.put(slots[i], () -> openAdminCompany(player, target));
		}
		holder.inventory.setItem(38, item(Material.CLOCK, "&e立即结算全部公司", "&7马上执行一次营业周期结算：", "&7扣经营成本、按持股发实物分红", "&e点击结算"));
		holder.actions.put(38, () -> {
			MarketEngine.SettlementResult result = plugin.settleNow(System.currentTimeMillis());
			player.sendMessage(StockText.component("&a已手动结算：发放实物 " + result.grants.size() + " 笔；无股东滚存 " + result.carriedPool.size() + " 家"));
			openAdmin(player);
		});
		holder.inventory.setItem(40, item(Material.WRITABLE_BOOK, "&b对账自检", "&7股份守恒 / 专户余额检查", "&e点击运行并查看结果"));
		holder.actions.put(40, () -> {
			List<String> report = new ArrayList<>();
			for (MarketEngine.AuditCheck check : engine.auditChecks()) {
				report.add((check.passed() ? "&a✔ " : "&c✘ ") + check.name() + " &8" + check.detail());
			}
			player.sendMessage(StockText.component("&6—— 交易所对账自检 ——"));
			chat.sendPlain(player, report);
		});
		holder.inventory.setItem(42, item(Material.REDSTONE, "&e重载配置", "&7重新读取 config.yml 中的参数与公司定义", "&7（公司/玩家状态保留）", "&e点击重载"));
		holder.actions.put(42, () -> {
			try {
				plugin.reloadConfig();
				StockConfig.Loaded fresh = StockConfig.load(plugin.getConfig(), economy.getDecimalPlaces());
				plugin.applyReload(fresh);
				player.sendMessage(StockText.component("&a交易所配置已重载。"));
			} catch (RuntimeException exception) {
				player.sendMessage(StockText.component("&c重载失败：" + exception.getMessage()));
			}
			openAdmin(player);
		});
		holder.inventory.setItem(SLOT_BACK, item(Material.ARROW, "&e返回交易所首页"));
		holder.actions.put(SLOT_BACK, () -> openHome(player));
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c关闭"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		player.openInventory(holder.inventory);
	}

	private void openAdminCompany(Player player, String code) {
		if (!player.hasPermission("stock.admin")) {
			openHome(player);
			return;
		}
		CompanySpec spec = engine.spec(code);
		MarketEngine.Quote quote = spec == null ? null : engine.quote(code);
		if (spec == null || quote == null) {
			openAdmin(player);
			return;
		}
		Holder holder = new Holder(Screen.ADMIN_COMPANY, spec.code(), 0, "&8管理 &7· " + spec.name(), 6);
		fill(holder);
		holder.inventory.setItem(4, item(materialOf(spec.material(), Material.PAPER), "&6&l" + spec.name() + " &7(" + spec.code() + ")",
			"&7现价：&e" + Money.fixed2(quote.mid()) + "  买一 &a" + Money.fixed2(quote.bid()) + "  卖一 &c" + Money.fixed2(quote.ask()),
			"&7做市专户 " + engine.accountKey(spec.code()) + "：&e" + economy.format(quote.cash()),
			"&7做市库存：&f" + quote.inventory() + "/" + quote.initialInventory() + " 股  总股本 " + quote.totalShares(),
			"&7状态：" + (quote.halted() ? "&c已停牌（" + quote.haltReason() + "）" : "&a交易中"),
			quote.halted() ? "&e点击下方按钮复牌" : "&e点击下方按钮停牌（仅暂停买卖）"));
		holder.inventory.setItem(20, item(quote.halted() ? Material.LIME_WOOL : Material.RED_WOOL, quote.halted() ? "&a复牌" : "&c停牌",
			quote.halted() ? "&7恢复玩家买卖" : "&7暂停玩家买卖，经营数据与分红仍正常",
			"&e点击切换"));
		holder.actions.put(20, () -> {
			if (quote.halted()) {
				engine.resume(code);
				player.sendMessage(StockText.component("&a" + spec.name() + " 已复牌。"));
			} else {
				engine.halt(code, "管理员停牌");
				player.sendMessage(StockText.component("&c" + spec.name() + " 已停牌。"));
			}
			plugin.saveNow();
			openAdminCompany(player, code);
		});
		// 追加做市资金：+100 / +500 / +1000 / +5000
		int[] amounts = {100, 500, 1000, 5000};
		int[] fundSlots = {29, 30, 32, 33};
		for (int i = 0; i < amounts.length; i++) {
			int amount = amounts[i];
			holder.inventory.setItem(fundSlots[i], item(Material.GOLD_BLOCK, "&6追加做市资金 &e+" + amount + " 金币", "&7从系统铸币向该公司做市专户转入 " + amount, "&7用于收购玩家卖出的股票（记审计）", "&e点击追加"));
			holder.actions.put(fundSlots[i], () -> {
				boolean ok = engine.fundCompany(code, BigDecimal.valueOf(amount), "STOCK_EXCHANGE_ADMIN_FUND");
				MenuSound.result(player, ok);
				if (ok) {
					plugin.saveNow();
					player.sendMessage(StockText.component("&a已向 " + spec.name() + " 做市专户追加 " + amount + " 金币，当前 " + economy.format(engine.quote(code).cash())));
				} else {
					player.sendMessage(StockText.component("&c追加失败：" + engine.lastError()));
				}
				openAdminCompany(player, code);
			});
		}
		holder.inventory.setItem(24, item(Material.CLOCK, "&e只结算这家公司", "&7马上对 " + spec.name() + " 执行一次营业周期结算", "&7扣经营成本、按当前持股发实物", "&e点击结算"));
		holder.actions.put(24, () -> {
			MarketEngine.SettlementResult result = plugin.settleCompanyNow(code, System.currentTimeMillis());
			player.sendMessage(StockText.component("&a已结算 " + spec.name() + "：本期营收 " + Money.fixed2(result.revenue.getOrDefault(code, BigDecimal.ZERO))
				+ "，分红池 " + Money.fixed2(result.pool.getOrDefault(code, BigDecimal.ZERO))
				+ "，发出实物 " + result.distributed.getOrDefault(code, 0) + " 件"
				+ (result.carriedPool.containsKey(code) ? "（暂无股东，分红池滚存）" : "")));
			openAdminCompany(player, code);
		});
		holder.inventory.setItem(SLOT_BACK, item(Material.ARROW, "&e返回管理页"));
		holder.actions.put(SLOT_BACK, () -> openAdmin(player));
		holder.inventory.setItem(SLOT_CLOSE, item(Material.BARRIER, "&c关闭"));
		holder.actions.put(SLOT_CLOSE, player::closeInventory);
		player.openInventory(holder.inventory);
	}

	// ==================== 事件分发 ====================

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onClick(InventoryClickEvent event) {
		Inventory top = event.getView().getTopInventory();
		if (!(top.getHolder(false) instanceof Holder holder)) {
			return;
		}
		event.setCancelled(true);
		if (!(event.getWhoClicked() instanceof Player player)) {
			return;
		}
		if (!event.isLeftClick() && !event.isRightClick()) return;
		int raw = event.getRawSlot();
		if (raw < 0 || raw >= top.getSize()) {
			return;
		}
		Runnable action = holder.actions.get(raw);
		if (action == null) {
			return;
		}
		// 延迟到当前点击事件结束后再打开新界面/执行交易，避免 InventoryClickEvent 内重入
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder current && current == holder) {
				if (raw == SLOT_BACK) MenuSound.BACK.play(player);
				else if (raw == SLOT_CLOSE) MenuSound.CLOSE.play(player);
				else if (raw == SLOT_REFRESH) MenuSound.REFRESH.play(player);
				else if (holder.screen == Screen.FEED && (raw == 47 || raw == 51)) MenuSound.PAGE.play(player);
				else if (holder.screen == Screen.COMPANY || (holder.screen == Screen.HOME && raw != 42)
					|| (holder.screen == Screen.HOLDINGS && raw != 40)) MenuSound.OPEN.play(player);
				action.run();
			}
		});
	}

	@EventHandler
	public void onDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory().getHolder(false) instanceof Holder) {
			event.setCancelled(true);
		}
	}

	// ==================== 物品工具 ====================

	private void fill(Holder holder) {
		ItemStack pane = item(Material.BLACK_STAINED_GLASS_PANE, " ");
		for (int slot = 0; slot < holder.inventory.getSize(); slot++) {
			holder.inventory.setItem(slot, pane.clone());
		}
	}

	private static Material materialOf(String name, Material fallback) {
		Material material = name == null ? null : Material.matchMaterial(name);
		return material == null || material.isAir() ? fallback : material;
	}

	static ItemStack item(Material material, String name, String... lore) {
		ItemStack stack = new ItemStack(material);
		ItemMeta meta = stack.getItemMeta();
		if (meta != null) {
			meta.displayName(StockText.component(name));
			List<net.kyori.adventure.text.Component> components = new ArrayList<>();
			for (String line : lore) {
				components.add(StockText.component(line));
			}
			meta.lore(components);
			stack.setItemMeta(meta);
		}
		return stack;
	}

	private static ItemStack item(Material material, String name, List<String> lore) {
		return item(material, name, lore.toArray(String[]::new));
	}
}
