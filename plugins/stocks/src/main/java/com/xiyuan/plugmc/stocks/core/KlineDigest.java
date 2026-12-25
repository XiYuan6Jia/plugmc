package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 聊天栏 K 线逐日精确价格表：每根日 K 线输出一行，直接列出当日开/高/低/收、涨跌幅、成交量与公司营收。
 * 纯 Java（只依赖 core 类型与 JDK），由 {@code StockChat} 在蜡烛图下方逐行发送。
 * 行内统一使用旧版 § 色码，可直接交给 {@code StockText.component}。
 */
public final class KlineDigest {
	/** 正涨：红。 */
	public static final String UP = "§c";
	/** 负跌：绿。 */
	public static final String DOWN = "§a";
	/** 平盘：黄。 */
	public static final String FLAT = "§e";

	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
	private static final BigDecimal ZERO_PERCENT = new BigDecimal("0.00");

	private KlineDigest() {
	}

	/**
	 * 把日 K 线（旧→新，与 {@code MarketEngine.klines} 顺序一致）格式化为逐日价格表。
	 * null/空列表返回空列表；null 元素跳过。不修改入参列表、顺序及任何 {@link KlineBar} 字段。
	 * 每行形如（刻意紧凑：少用空格、量/营用 1 字标签，避免在默认聊天栏宽度下折行）：
	 * {@code §7 12-26 §f开§e9.97 §f高§e14.9475 §f低§e9.965 §f收§e14.9475 §c+49.92% §8量100 §7营0.00}
	 * 超过 4 位小数的价格按 HALF_UP 保留 4 位显示（原始数据本身通常就是 4 位）。
	 *
	 * @param bars 旧→新排列的 K 线，可为 null
	 * @return 每根有效 K 线一行（旧→新），含旧版 § 色码
	 */
	public static List<String> table(List<KlineBar> bars) {
		if (bars == null || bars.isEmpty()) {
			return new ArrayList<>();
		}
		List<String> lines = new ArrayList<>(bars.size());
		KlineBar previous = null;
		for (KlineBar bar : bars) {
			if (bar == null) {
				continue;
			}
			lines.add(line(bar, changePercent(bar, previous)));
			previous = bar;
		}
		return lines;
	}

	/**
	 * 统一价格格式：HALF_UP 四舍五入到最多 4 位小数，去掉多余尾零，但至少保留 2 位小数；
	 * 始终用 {@link BigDecimal#toPlainString()} 输出，不使用科学计数法。null 视作 0。
	 * 例：10.0→10.00、9.995→9.995、14.9475→14.9475、0/null→0.00。
	 */
	public static String price(BigDecimal value) {
		BigDecimal v = (value == null ? BigDecimal.ZERO : value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
		if (v.scale() < 2) {
			v = v.setScale(2, RoundingMode.UNNECESSARY);
		}
		return v.toPlainString();
	}

	/**
	 * 第 index 根 K 线相对上一交易日收盘的涨跌幅（百分数，保留 2 位小数，HALF_UP）。
	 * 第一根（或前面没有有效 bar 时）相对自身 open；前收盘或开盘缺失、{@code <= 0}、
	 * index 越界或指向 null bar 时返回 0.00，避免除零与 NaN。
	 * null bar 被跳过，因此“前一根”指 index 之前最近的一根非 null bar。
	 */
	public static BigDecimal changePercent(List<KlineBar> bars, int index) {
		if (bars == null || index < 0 || index >= bars.size()) {
			return ZERO_PERCENT;
		}
		KlineBar bar = bars.get(index);
		if (bar == null) {
			return ZERO_PERCENT;
		}
		KlineBar previous = null;
		for (int i = index - 1; i >= 0; i--) {
			if (bars.get(i) != null) {
				previous = bars.get(i);
				break;
			}
		}
		return changePercent(bar, previous);
	}

	/** 一根有效 bar 的涨跌幅：有前一根有效 bar 用 close/prev.close-1，否则用 close/open-1。 */
	private static BigDecimal changePercent(KlineBar bar, KlineBar previous) {
		BigDecimal close = bar.close == null ? BigDecimal.ZERO : bar.close;
		BigDecimal base;
		if (previous != null) {
			base = previous.close == null ? BigDecimal.ZERO : previous.close;
		} else {
			base = bar.open == null ? BigDecimal.ZERO : bar.open;
		}
		if (base.signum() <= 0) {
			return ZERO_PERCENT;
		}
		return close.subtract(base).multiply(HUNDRED).divide(base, 2, RoundingMode.HALF_UP);
	}

	/** 单行：§7 日期 §f开§e… §f高§e… §f低§e… §f收§e… <涨跌色><带符号百分比> §8量… §7营… */
	private static String line(KlineBar bar, BigDecimal percent) {
		BigDecimal pct = percent == null ? ZERO_PERCENT : percent.setScale(2, RoundingMode.HALF_UP);
		int sign = pct.signum();
		String color = sign > 0 ? UP : sign < 0 ? DOWN : FLAT;
		String percentText;
		if (sign > 0) {
			percentText = "+" + pct.abs().toPlainString() + "%";
		} else if (sign < 0) {
			percentText = "-" + pct.abs().toPlainString() + "%";
		} else {
			percentText = "0.00%";
		}
		return "§7 " + dayLabel(bar.epochDay)
			+ " §f开§e" + price(bar.open)
			+ " §f高§e" + price(bar.high)
			+ " §f低§e" + price(bar.low)
			+ " §f收§e" + price(bar.close)
			+ " " + color + percentText
			+ " §8量" + bar.volumeShares
			+ " §7营" + Money.fixed2(bar.revenue);
	}

	/** epochDay 即按 Asia/Shanghai 自然日折算出的 LocalDate 天数，直接转 LocalDate 取 MM-dd。 */
	private static String dayLabel(long epochDay) {
		LocalDate date = LocalDate.ofEpochDay(epochDay);
		return two(date.getMonthValue()) + "-" + two(date.getDayOfMonth());
	}

	private static String two(int value) {
		return value < 10 ? "0" + value : Integer.toString(value);
	}
}
