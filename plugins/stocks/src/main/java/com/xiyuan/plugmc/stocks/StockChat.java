package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.KlineBar;
import com.xiyuan.plugmc.stocks.core.KlineChart;
import com.xiyuan.plugmc.stocks.core.KlineDigest;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.MarketState;
import com.xiyuan.plugmc.stocks.core.Money;
import com.xiyuan.plugmc.stocks.core.PlayerAccount;
import com.xiyuan.plugmc.stocks.core.Stake;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 聊天栏输出：K 线图、行情摘要、经营快报、成交提示等。整段只发给请求的玩家。 */
final class StockChat {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZONE);
	/** 每页展示的交易日数量：第 0 页为最近 8 根，之后每页再往前 8 根。 */
	static final int KLINE_PAGE_SIZE = 8;
	private static final String KLINE_LEGEND = "&7价格(金币/股) &8· &c红涨&7/&a绿跌&7/&e黄平&7/&8灰影线";
	private static final String KLINE_TABLE_HEADER = "&6逐日价格 &8· &7开高低收 &8· &7涨跌对比前收 &8· &7量/营 当日成交/营收";
	private static final String KLINE_FOOTNOTE = "&8今日为盘中实时价；日期为北京时间自然日，只发给你自己。";

	private final StocksPlugin plugin;
	private final MarketEngine engine;
	private final com.xiyuan.plugmc.economy.api.EconomyService economy;

	StockChat(StocksPlugin plugin, MarketEngine engine, com.xiyuan.plugmc.economy.api.EconomyService economy) {
		this.plugin = plugin;
		this.engine = engine;
		this.economy = economy;
	}

	/**
	 * 在聊天栏给指定玩家显示某公司最近一页的日 K 线（等价于第 0 页）。
	 * 只发给该玩家。
	 */
	void sendKline(Player player, String code) {
		sendKline(player, code, 0);
	}

	/**
	 * 在聊天栏给指定玩家显示某公司的日 K 线：标题 + 蜡烛图 + 逐日精确价格表 + 脚注 + 可点击翻页按钮。
	 * 每页 {@value #KLINE_PAGE_SIZE} 个交易日，旧→新展示；{@code page} 从 0 开始，0 为最近一页，越界自动夹到 [0, pages-1]。
	 * 只发给该玩家。
	 */
	void sendKline(Player player, String code, int page) {
		CompanySpec spec = engine.spec(code);
		if (spec == null) {
			player.sendMessage(StockText.component("&c没有这家公司：" + code));
			return;
		}
		MarketEngine.Quote quote = engine.quote(spec.code());
		List<KlineBar> fetched = engine.klines(spec.code(), System.currentTimeMillis(), plugin.loaded().market().klineMaxDays());
		List<KlineBar> bars = fetched == null ? List.of() : fetched;
		int total = bars.size();
		int pages = Math.max(1, (total + KLINE_PAGE_SIZE - 1) / KLINE_PAGE_SIZE);
		int safePage = Math.max(0, Math.min(pages - 1, page));
		// 第 0 页取最后 8 根（最近），第 1 页取再往前 8 根，切片后仍按旧→新交给 Chart/Table。
		int end = Math.max(0, Math.min(total, total - safePage * KLINE_PAGE_SIZE));
		int start = Math.max(0, end - KLINE_PAGE_SIZE);
		List<KlineBar> pageBars = total == 0 ? List.of() : List.copyOf(bars.subList(start, end));
		BigDecimal change = quote == null ? BigDecimal.ZERO : quote.changePercent(2);
		String arrow = change.signum() > 0 ? "&c▲" : change.signum() < 0 ? "&a▼" : "&e■";
		String title = "&6" + spec.name() + "（" + spec.code() + "）日K线 &7· 现价 &e" + (quote == null ? "—" : Money.fixed2(quote.mid()))
			+ " &7· " + arrow + String.format("%.2f%%", change.abs()) + " &7· 最近 " + total + " 个交易日"
			+ (pages > 1 ? " &8第 " + (safePage + 1) + "/" + pages + " 页" : "");
		player.sendMessage(StockText.component(title));
		if (pageBars.isEmpty()) {
			player.sendMessage(StockText.component("&7暂无日 K 线数据：今日开盘并产生报价或成交后，这里会出现第一根日 K 线。"));
			player.sendMessage(StockText.component(KLINE_FOOTNOTE));
			return;
		}
		for (String line : KlineChart.render(KLINE_LEGEND, pageBars, 8)) {
			player.sendMessage(StockText.component(line));
		}
		player.sendMessage(StockText.component(KLINE_TABLE_HEADER));
		for (String line : KlineDigest.table(pageBars)) {
			player.sendMessage(StockText.component(line));
		}
		player.sendMessage(StockText.component(KLINE_FOOTNOTE));
		if (pages > 1) {
			player.sendMessage(pager(spec.code(), safePage, pages, total));
		}
	}

	/** 翻页按钮行：命令里的页码是 1-based（与 /stock kline 一致），点击后由该玩家自己执行。 */
	private static Component pager(String code, int page, int pages, int total) {
		Component line = StockText.component("&8第 " + (page + 1) + "/" + pages + " 页 · 共 " + total + " 个交易日 ");
		if (page > 0) {
			int newerPage = page - 1;
			line = line.append(button("&e[◀ 较新]", "/stock kline " + code + " " + (newerPage + 1),
				"&7查看较新的 " + pageCount(newerPage, total) + " 天")).append(Component.text(" "));
		}
		if (page + 1 < pages) {
			int olderPage = page + 1;
			line = line.append(button("&6[更早 ▶]", "/stock kline " + code + " " + (olderPage + 1),
				"&7查看更早的 " + pageCount(olderPage, total) + " 天")).append(Component.text(" "));
		}
		if (page > 0) {
			line = line.append(button("&e[最新]", "/stock kline " + code + " 1",
				"&7回到最新 " + pageCount(0, total) + " 天"));
		}
		return line;
	}

	/** 指定 0-based 页实际包含的交易日数量。 */
	private static int pageCount(int page, int total) {
		return Math.max(0, Math.min(KLINE_PAGE_SIZE, total - page * KLINE_PAGE_SIZE));
	}

	/** 聊天栏可点击按钮：左键点击后以该玩家身份执行命令；hover 显示提示。 */
	private static Component button(String label, String command, String hover) {
		return StockText.component(label)
			.clickEvent(ClickEvent.runCommand(command))
			.hoverEvent(HoverEvent.showText(StockText.component(hover)));
	}

	/** 某公司的文字行情摘要（聊天栏）。 */
	void sendQuote(Player player, String code) {
		CompanySpec spec = engine.spec(code);
		MarketEngine.Quote quote = spec == null ? null : engine.quote(spec.code());
		if (quote == null) {
			player.sendMessage(StockText.component("&c没有这家公司：" + code));
			return;
		}
		player.sendMessage(header("行情 " + spec.name()));
		player.sendMessage(StockText.component("&7现价 &e" + Money.fixed2(quote.mid()) + "  买一 &a" + Money.fixed2(quote.bid()) + "  卖一 &c" + Money.fixed2(quote.ask())
			+ "  &7每股价值 &f" + quote.value().setScale(2, RoundingMode.HALF_UP)));
		player.sendMessage(StockText.component("&7柜台可卖 &f" + quote.inventory() + " 股  专户现金 &e" + economy.format(quote.cash())
			+ "  本周期营收 &f" + Money.fixed2(quote.openCycleRevenue()) + "  分红池 &f" + Money.fixed2(quote.openCycleDividendPool())));
		player.sendMessage(StockText.component("&7" + spec.tagline()));
	}

	/** 经营快报：最近 N 条真实事件。 */
	List<String> feedLines(String code, int limit) {
		List<String> lines = new ArrayList<>();
		MarketState state = engine.state();
		for (var entry : state.feed) {
			if (code != null && !code.isBlank() && !entry.code.equalsIgnoreCase(code)) {
				continue;
			}
			CompanySpec spec = engine.spec(entry.code);
			String name = spec == null ? entry.code : spec.name();
			lines.add("&8" + TIME.format(Instant.ofEpochMilli(entry.ts)) + " &f" + name + " &7" + entry.text + " &a+&e" + Money.fixed2(entry.amount));
			if (lines.size() >= limit) break;
		}
		return lines;
	}

	/** 把 K 线以纯文本形式贴到聊天栏（供测试/命令行使用）。 */
	void sendPlain(Player player, List<String> lines) {
		for (String line : lines) {
			player.sendMessage(StockText.component(line));
		}
	}

	private static String header(String text) {
		return "&6&l—— " + text + " &6&l——";
	}

	// ==================== 行情文字行（给 GUI 用） ====================

	/** 例如：&7每股价值 &f12.29 &8| &7柜台可卖 &f50股 &8| &7专户现金 &e$500.00 */
	String liquidityLine(MarketEngine.Quote quote) {
		return "&7柜台可卖 &f" + quote.inventory() + " 股 &8| &7专户可收购现金 &e" + economy.format(quote.cash());
	}

	/** 玩家持仓的平均成本（2 位）与浮动盈亏。 */
	record PositionView(int shares, BigDecimal avgCost, BigDecimal marketValue, BigDecimal unrealized, BigDecimal costBasis) {
	}

	PositionView position(PlayerAccount account, String code) {
		Stake stake = account == null ? null : account.stakes.get(code);
		if (stake == null || stake.shares <= 0) {
			return new PositionView(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
		}
		MarketEngine.Quote quote = engine.quote(code);
		BigDecimal bid = quote == null ? BigDecimal.ZERO : quote.bid();
		BigDecimal cost = new BigDecimal(stake.costBasis);
		BigDecimal avg = cost.divide(BigDecimal.valueOf(stake.shares), 4, RoundingMode.HALF_UP);
		BigDecimal marketValue = bid.multiply(BigDecimal.valueOf(stake.shares));
		return new PositionView(stake.shares, avg, marketValue, marketValue.subtract(cost), cost);
	}

	String time(long epochMillis) {
		return TIME.format(Instant.ofEpochMilli(epochMillis));
	}

	String countdown(long nextSettlementAt, long now) {
		long left = Math.max(0, nextSettlementAt - now) / 1000L;
		long hours = left / 3600;
		long minutes = (left % 3600) / 60;
		long seconds = left % 60;
		if (hours > 0) return hours + "小时" + minutes + "分";
		if (minutes > 0) return minutes + "分" + seconds + "秒";
		return seconds + "秒";
	}
}
