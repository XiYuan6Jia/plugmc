package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.KlineBar;
import com.xiyuan.plugmc.stocks.core.KlineChart;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.MarketState;
import com.xiyuan.plugmc.stocks.core.Money;
import com.xiyuan.plugmc.stocks.core.PlayerAccount;
import com.xiyuan.plugmc.stocks.core.Stake;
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

	private final StocksPlugin plugin;
	private final MarketEngine engine;
	private final com.xiyuan.plugmc.economy.api.EconomyService economy;

	StockChat(StocksPlugin plugin, MarketEngine engine, com.xiyuan.plugmc.economy.api.EconomyService economy) {
		this.plugin = plugin;
		this.engine = engine;
		this.economy = economy;
	}

	/**
	 * 在聊天栏给指定玩家显示某公司的 K 线图：标题行 + 价格刻度/蜡烛图 + 日期轴 + 当日开高低收。
	 * 只发给该玩家。
	 */
	void sendKline(Player player, String code) {
		CompanySpec spec = engine.spec(code);
		if (spec == null) {
			player.sendMessage(StockText.component("&c没有这家公司：" + code));
			return;
		}
		MarketEngine.Quote quote = engine.quote(spec.code());
		List<KlineBar> bars = engine.klines(spec.code(), System.currentTimeMillis(), plugin.loaded().market().klineMaxDays());
		BigDecimal change = quote.changePercent(2);
		String arrow = change.signum() > 0 ? "&c▲" : change.signum() < 0 ? "&a▼" : "&e■";
		String title = "&6" + spec.name() + "（" + spec.code() + "）日K线 &7· 现价 &e" + Money.fixed2(quote.mid())
			+ " &7· " + arrow + String.format("%.2f%%", change.abs()) + " &7· 最近 " + bars.size() + " 个交易日";
		player.sendMessage(StockText.component(title));
		for (String line : KlineChart.render("&7价格(金币/股) &8· &c红涨&7/&a绿跌&8/&8灰影线&7/&e平盘", bars, 8)) {
			player.sendMessage(StockText.component(line));
		}
		KlineBar today = bars.isEmpty() ? null : bars.get(bars.size() - 1);
		if (today != null) {
			player.sendMessage(StockText.component("&7今日：开 &f" + Money.fixed2(today.open) + " &7高 &f" + Money.fixed2(today.high)
				+ " &7低 &f" + Money.fixed2(today.low) + " &7收/现 &f" + Money.fixed2(today.close)
				+ " &7成交 &f" + today.volumeShares + " 股 &7营收 &f" + Money.fixed2(today.revenue)));
		}
		player.sendMessage(StockText.component("&8K 线按自然日聚合（北京时间），只发给你自己；数据更新后重新点击查看即可。"));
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
