package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.news.api.FinanceItem;
import com.xiyuan.plugmc.news.api.FinanceNewsSource;
import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.KlineBar;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * 把交易所的真实行情/经营/分红数据写成财经新闻，供 {@code news} 插件的「财经新闻」板块只读使用。
 * 纯数据生成（不依赖 Bukkit，只读 {@link MarketEngine}），所有文案都由真实状态计算，不调用大模型、不编造。
 */
final class StockFinanceNews implements FinanceNewsSource {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

	private final MarketEngine engine;
	private final UnaryOperator<String> itemNames;

	StockFinanceNews(MarketEngine engine, UnaryOperator<String> itemNames) {
		this.engine = engine;
		this.itemNames = itemNames == null ? name -> name : itemNames;
	}

	/** 每家公司在一段日期范围内的汇总，供市场综述和公司新闻共用。 */
	private record Summary(String code, String name, String material, String dividendItem,
			BigDecimal startPrice, BigDecimal endPrice, BigDecimal high, BigDecimal low,
			BigDecimal revenue, BigDecimal cycleRevenue, BigDecimal cyclePool, BigDecimal totalRevenue,
			long volumeShares, BigDecimal volumeValue, boolean settledInRange,
			long lastSettledAt, BigDecimal lastCycleRevenue, BigDecimal lastCyclePool, Map<String, Integer> distributed,
			boolean halted, String haltReason, BigDecimal changePercent) {
		boolean traded() {
			return volumeShares > 0;
		}
	}

	@Override
	public List<FinanceItem> financeNews(LocalDate fromDate, LocalDate toDate) {
		if (fromDate == null || toDate == null || toDate.isBefore(fromDate) || engine == null) {
			return List.of();
		}
		long fromMillis = fromDate.atStartOfDay(ZONE).toInstant().toEpochMilli();
		long toMillis = toDate.plusDays(1).atStartOfDay(ZONE).toInstant().toEpochMilli();
		long fromDay = fromDate.toEpochDay();
		long toDay = toDate.toEpochDay();

		List<Summary> summaries = new ArrayList<>();
		for (CompanySpec spec : engine.specs().values()) {
			Summary summary = summarize(spec, fromDay, toDay, fromMillis, toMillis);
			if (summary != null) {
				summaries.add(summary);
			}
		}
		if (summaries.isEmpty()) {
			return List.of();
		}
		List<FinanceItem> items = new ArrayList<>();
		items.add(marketOverview(summaries, fromDate, toDate));
		for (Summary summary : summaries) {
			items.add(companyStory(summary, fromDate, toDate));
		}
		// 分红公告放在最后，只公告落在区间内的最近一次实际结算
		for (Summary summary : summaries) {
			FinanceItem dividend = dividendStory(summary, fromDate, toDate);
			if (dividend != null) {
				items.add(dividend);
			}
		}
		return List.copyOf(items);
	}

	private Summary summarize(CompanySpec spec, long fromDay, long toDay, long fromMillis, long toMillis) {
		var company = engine.company(spec.code());
		if (company == null) {
			return null;
		}
		// K 线按日期升序；只取落在 [fromDay, toDay] 的日线。直接读持久化状态，不修改任何内容。
		List<KlineBar> inRange = new ArrayList<>();
		KlineBar previous = null;
		for (Map.Entry<Long, KlineBar> entry : company.klines.entrySet()) {
			if (entry.getValue() == null) {
				continue;
			}
			if (entry.getKey() < fromDay) {
				if (previous == null || entry.getKey() > previous.epochDay) {
					previous = entry.getValue();
				}
			} else if (entry.getKey() <= toDay) {
				inRange.add(entry.getValue());
			}
		}
		boolean settledInRange = company.lastSettledAt >= fromMillis && company.lastSettledAt < toMillis;
		if (inRange.isEmpty() && !settledInRange) {
			return null;
		}
		inRange.sort(Comparator.comparingLong(bar -> bar.epochDay));
		BigDecimal startPrice;
		if (previous != null && previous.close != null && previous.close.signum() > 0) {
			startPrice = previous.close;
		} else if (!inRange.isEmpty() && inRange.get(0).open != null && inRange.get(0).open.signum() > 0) {
			startPrice = inRange.get(0).open;
		} else {
			startPrice = new BigDecimal(company.referencePrice == null || company.referencePrice.isBlank() ? "0" : company.referencePrice);
		}
		BigDecimal endPrice = startPrice;
		BigDecimal high = startPrice;
		BigDecimal low = startPrice;
		BigDecimal revenue = BigDecimal.ZERO;
		long volumeShares = 0;
		BigDecimal volumeValue = BigDecimal.ZERO;
		for (KlineBar bar : inRange) {
			if (bar.close != null && bar.close.signum() > 0) {
				endPrice = bar.close;
			}
			if (bar.high != null && bar.high.signum() > 0 && (high.signum() <= 0 || bar.high.compareTo(high) > 0)) {
				high = bar.high;
			}
			if (bar.low != null && bar.low.signum() > 0 && (low.signum() <= 0 || bar.low.compareTo(low) < 0)) {
				low = bar.low;
			}
			volumeShares += bar.volumeShares;
			if (bar.volumeValue != null) {
				volumeValue = volumeValue.add(bar.volumeValue);
			}
			if (bar.revenue != null) {
				revenue = revenue.add(bar.revenue);
			}
		}
		BigDecimal changePercent = startPrice.signum() > 0
			? endPrice.subtract(startPrice).multiply(BigDecimal.valueOf(100)).divide(startPrice, 2, RoundingMode.HALF_UP)
			: BigDecimal.ZERO;
		Map<String, Integer> distributed = new java.util.LinkedHashMap<>();
		if (company.lastCycleDistributed != null) {
			for (var entry : company.lastCycleDistributed.entrySet()) {
				if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
					distributed.put(entry.getKey(), entry.getValue());
				}
			}
		}
		return new Summary(spec.code(), spec.name(), spec.material(), spec.dividendItem(),
			startPrice, endPrice, high, low, revenue,
			dec(company.cycleRevenue), dec(company.cycleDividendPool), dec(company.totalRevenue),
			volumeShares, volumeValue, settledInRange,
			company.lastSettledAt, dec(company.lastCycleRevenue), dec(company.lastCycleDividendPool), distributed,
			company.halted, company.haltReason == null ? "" : company.haltReason, changePercent);
	}

	private static BigDecimal dec(String raw) {
		if (raw == null || raw.isBlank()) {
			return BigDecimal.ZERO;
		}
		try {
			return new BigDecimal(raw);
		} catch (NumberFormatException exception) {
			return BigDecimal.ZERO;
		}
	}

	// ==================== 市场综述 ====================

	private FinanceItem marketOverview(List<Summary> summaries, LocalDate fromDate, LocalDate toDate) {
		int up = 0;
		int down = 0;
		int flat = 0;
		int tradedCompanies = 0;
		long totalVolumeShares = 0;
		BigDecimal totalVolumeValue = BigDecimal.ZERO;
		BigDecimal totalRevenue = BigDecimal.ZERO;
		BigDecimal totalPool = BigDecimal.ZERO;
		int halted = 0;
		Summary best = null;
		Summary worst = null;
		for (Summary summary : summaries) {
			int cmp = summary.endPrice().compareTo(summary.startPrice());
			if (cmp > 0) up++;
			else if (cmp < 0) down++;
			else flat++;
			if (summary.traded()) tradedCompanies++;
			totalVolumeShares += summary.volumeShares();
			totalVolumeValue = totalVolumeValue.add(summary.volumeValue());
			totalRevenue = totalRevenue.add(summary.revenue());
			totalPool = totalPool.add(summary.cyclePool());
			if (summary.halted()) halted++;
			if (best == null || summary.changePercent().compareTo(best.changePercent()) > 0) best = summary;
			if (worst == null || summary.changePercent().compareTo(worst.changePercent()) < 0) worst = summary;
		}

		List<String> paragraphs = new ArrayList<>();
		String title;
		String tone;
		if (tradedCompanies == 0) {
			title = "财经快报：" + summaries.size() + " 家公司 " + up + " 涨 " + down + " 跌 " + flat + " 平，本期暂无成交";
			tone = up > down ? FinanceItem.UP : (down > up ? FinanceItem.DOWN : FinanceItem.FLAT);
			paragraphs.add("本期交易所没有公司录得成交，市场交投清淡。各公司股价主要随经营成本与真实经营收入变化。");
		} else {
			String mood = up > down ? "市场情绪偏暖" : (down > up ? "市场情绪偏冷" : "市场整体平稳");
			title = "财经快报：" + up + " 家公司上涨、" + down + " 家下跌、" + flat + " 家平盘，" + mood;
			tone = up > down ? FinanceItem.UP : (down > up ? FinanceItem.DOWN : FinanceItem.FLAT);
			paragraphs.add("本期 " + summaries.size() + " 家公司中 " + up + " 家上涨、" + down + " 家下跌、" + flat + " 家平盘，"
				+ tradedCompanies + " 家公司有成交，合计成交 " + totalVolumeShares + " 股、金额 " + money(totalVolumeValue) + " 金币。");
		}
		paragraphs.add("区间经营收入合计 " + money(totalRevenue) + " 金币，当前待分红的周期分红池合计 " + money(totalPool) + " 金币。");
		if (best != null && worst != null && !best.code().equals(worst.code())) {
			paragraphs.add("表现最好的是" + best.name() + "（" + signedPercent(best.changePercent()) + "），表现最弱的是"
				+ worst.name() + "（" + signedPercent(worst.changePercent()) + "）。");
		}
		if (halted > 0) {
			paragraphs.add("停牌提示：目前有 " + halted + " 家公司处于停牌状态，停牌期间暂停买卖，经营与结算仍照常进行。");
		}
		paragraphs.add("综述统计区间：" + fromDate + " 至 " + toDate + "（按日 K 线，含区间内全部已记录的自然日）。");
		return new FinanceItem("market", FinanceItem.MARKET, "", title, "GOLD_INGOT", paragraphs, tone);
	}

	// ==================== 公司新闻 ====================

	private FinanceItem companyStory(Summary s, LocalDate fromDate, LocalDate toDate) {
		String direction = s.changePercent().signum() > 0 ? "上涨" : (s.changePercent().signum() < 0 ? "下跌" : "持平");
		String tone = s.changePercent().signum() > 0 ? FinanceItem.UP : (s.changePercent().signum() < 0 ? FinanceItem.DOWN : FinanceItem.FLAT);
		BigDecimal revenue = s.revenue();
		String title;
		if (revenue.signum() > 0) {
			title = s.name() + "本期营收 " + money(revenue) + " 金币，股价" + direction + " " + signedPercent(s.changePercent());
		} else if (s.traded()) {
			title = s.name() + "本期成交 " + s.volumeShares() + " 股，股价" + direction + " " + signedPercent(s.changePercent());
		} else {
			title = s.name() + "本期无经营收入与成交，股价" + direction + " " + signedPercent(s.changePercent());
		}
		List<String> paragraphs = new ArrayList<>();
		paragraphs.add("股价从 " + price(s.startPrice()) + " 变为 " + price(s.endPrice()) + "（" + signedPercent(s.changePercent())
			+ "），区间最高 " + price(s.high()) + "、最低 " + price(s.low()) + "。");
		paragraphs.add("区间经营收入 " + money(revenue) + " 金币，累计经营收入 " + money(s.totalRevenue()) + " 金币；"
			+ "当前周期营收 " + money(s.cycleRevenue()) + " 金币、周期分红池 " + money(s.cyclePool()) + " 金币。");
		if (s.traded()) {
			paragraphs.add("区间成交 " + s.volumeShares() + " 股、成交金额 " + money(s.volumeValue()) + " 金币。");
		} else {
			paragraphs.add("区间内没有玩家与做市商成交。");
		}
		var quote = engine.quote(s.code());
		if (quote != null) {
			paragraphs.add("做市商当前报价：买一 " + price(quote.bid()) + " / 卖一 " + price(quote.ask()) + " 金币；柜台库存 "
				+ quote.inventory() + " 股，做市专户现金 " + money(quote.cash()) + " 金币。");
		}
		if (s.halted()) {
			paragraphs.add("风险提示：该公司已停牌" + (s.haltReason().isBlank() ? "" : "（" + s.haltReason() + "）") + "，停牌期间不能买卖。");
		}
		CompanySpec spec = engine.spec(s.code());
		if (spec != null && spec.tagline() != null && !spec.tagline().isBlank()) {
			paragraphs.add("经营来源：" + spec.tagline());
		}
		paragraphs.add("统计区间：" + fromDate + " 至 " + toDate + "。");
		return new FinanceItem("company:" + s.code(), FinanceItem.COMPANY, s.code(), title, s.material(), paragraphs, tone);
	}

	// ==================== 分红公告 ====================

	private FinanceItem dividendStory(Summary s, LocalDate fromDate, LocalDate toDate) {
		if (!s.settledInRange()) {
			return null;
		}
		BigDecimal pool = s.lastCyclePool();
		int distributed = 0;
		for (int count : s.distributed().values()) {
			distributed += count;
		}
		if (pool.signum() <= 0 && distributed <= 0) {
			return null;
		}
		String itemName = itemNames.apply(s.dividendItem());
		String settledDate = java.time.LocalDate.ofInstant(Instant.ofEpochMilli(s.lastSettledAt()), ZONE).toString();
		List<String> paragraphs = new ArrayList<>();
		String title;
		if (distributed > 0) {
			title = "分红公告：" + s.name() + "最近一次结算派发 " + distributed + " 个" + itemName;
			paragraphs.add(s.name() + "在 " + settledDate + " 的最近一次营业周期结算中，上期经营收入 " + money(s.lastCycleRevenue()) + " 金币，"
				+ "分红池 " + money(pool) + " 金币（估值）折算成 " + distributed + " 个" + itemName + "，已按结算时持股比例记入股东的实物分红。");
			paragraphs.add("实物分红由系统自动尝试放进背包；放不下或当时不在线的会保留在「虚拟公司交易所 → 我的持仓 → 领取分红」里，不会丢失。");
		} else {
			title = "分红公告：" + s.name() + "本期分红池 " + money(pool) + " 金币滚存，暂无可派实物";
			paragraphs.add(s.name() + "在 " + settledDate + " 的最近一次营业周期结算中，上期经营收入 " + money(s.lastCycleRevenue()) + " 金币，"
				+ "分红池有 " + money(pool) + " 金币（估值），但结算时没有玩家持股，因此本期不派发实物，分红池滚存到下一周期。");
			paragraphs.add("只要在结算时持有该公司股份，就能按持股比例参与下一期实物分红。");
		}
		paragraphs.add("结算日期：" + settledDate + "；本板块公告范围为 " + fromDate + " 至 " + toDate + " 内最近一次结算。");
		return new FinanceItem("dividend:" + s.code(), FinanceItem.DIVIDEND, s.code(), title, s.dividendItem(), paragraphs, FinanceItem.NEUTRAL);
	}

	// ==================== 格式 ====================

	private static String money(BigDecimal value) {
		return Money.fixed2(value == null ? BigDecimal.ZERO : value);
	}

	/** 价格：最多 4 位小数、去掉多余尾零，但至少保留 2 位（10.00 / 9.975 / 14.9 -> 14.90）。 */
	private static String price(BigDecimal value) {
		BigDecimal v = (value == null ? BigDecimal.ZERO : value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
		if (v.scale() < 2) {
			v = v.setScale(2, RoundingMode.UNNECESSARY);
		}
		return v.toPlainString();
	}

	private static String signedPercent(BigDecimal percent) {
		BigDecimal v = (percent == null ? BigDecimal.ZERO : percent).setScale(2, RoundingMode.HALF_UP);
		String body = v.abs().toPlainString() + "%";
		int sign = v.signum();
		return sign > 0 ? "+" + body : (sign < 0 ? "-" + body : "0.00%");
	}
}
