package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 聊天栏 K 线图：用方块字符画每根日 K 线的影线与实体，纯文本、兼容所有客户端。
 * 每根 K 线占 2 个字符宽（图形字符 + 空格）；颜色用旧版 § 色码：阳线红、阴线绿、平盘黄、影线深灰。
 */
public final class KlineChart {
	private KlineChart() {
	}

	public static final String UP = "§c";   // 阳线：红
	public static final String DOWN = "§a"; // 阴线：绿
	public static final String WICK = "§8"; // 影线：深灰
	public static final String FLAT = "§e"; // 平盘：黄

	private static final String LABEL_COLOR = "§7";
	private static final String RESET = "§r";
	private static final String AXIS_PREFIX = "§7         "; // §7 + 9 个空格
	private static final int LABEL_WIDTH = 8;
	private static final int GRAPH_OFFSET = 9;
	private static final int MIN_HEIGHT = 4;
	private static final int MAX_HEIGHT = 16;
	private static final BigDecimal MIN_STEP = new BigDecimal("0.0001");
	private static final BigDecimal FLAT_STEP_RATIO = new BigDecimal("0.002");
	private static final BigDecimal TWO = BigDecimal.valueOf(2);
	private static final BigDecimal STEP_TWO_POINT_FIVE = new BigDecimal("2.5");
	private static final BigDecimal TWO_DECIMAL_THRESHOLD = new BigDecimal("0.1");
	private static final BigDecimal[] MANTISSAS = {
		BigDecimal.ONE, BigDecimal.valueOf(2), STEP_TWO_POINT_FIVE, BigDecimal.valueOf(5), BigDecimal.TEN
	};

	private static final class Candle {
		final long epochDay;
		final BigDecimal open;
		final BigDecimal high;
		final BigDecimal low;
		final BigDecimal close;

		Candle(long epochDay, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close) {
			this.epochDay = epochDay;
			this.open = open;
			this.high = high;
			this.low = low;
			this.close = close;
		}
	}

	/**
	 * 把 bars（旧→新）画成聊天栏多行文本：标题行 + height 行价格刻度/蜡烛图 + 日期轴。
	 * @param rows 纵向字符行数（建议 8，最多 16）
	 */
	public static List<String> render(String title, List<KlineBar> bars, int rows) {
		String safeTitle = title == null ? "" : title;
		int height = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, rows));
		List<String> lines = new ArrayList<>();
		if (bars == null || bars.isEmpty()) {
			lines.add(safeTitle + " §7暂无 K 线数据");
			return lines;
		}
		List<Candle> candles = normalize(bars);
		if (candles.isEmpty()) {
			lines.add(safeTitle + " §7暂无有效价格");
			return lines;
		}
		BigDecimal max = null;
		BigDecimal min = null;
		for (Candle candle : candles) {
			if (max == null || candle.high.compareTo(max) > 0) max = candle.high;
			if (min == null || candle.low.compareTo(min) < 0) min = candle.low;
		}
		BigDecimal range = max.subtract(min);
		BigDecimal step;
		BigDecimal highest;
		if (range.signum() == 0) {
			// 平盘：以价格为中心选一个很小的步长，向上对齐最高刻度，使实体落在中间行附近。
			BigDecimal desired = max.abs().multiply(FLAT_STEP_RATIO).max(MIN_STEP);
			step = niceStep(desired);
			BigDecimal halfSpan = step.multiply(BigDecimal.valueOf(height - 1)).divide(TWO);
			highest = ceilToStep(max.add(halfSpan), step);
		} else {
			BigDecimal rawStep = range.divide(BigDecimal.valueOf(height - 1), 18, RoundingMode.HALF_UP);
			step = coveringStep(rawStep.max(MIN_STEP), max, min, height);
			highest = ceilToStep(max, step);
		}
		BigDecimal lowest = highest.subtract(step.multiply(BigDecimal.valueOf(height - 1)));

		int width = candles.size() * 2;
		char[][] cells = new char[height][width];
		String[][] colors = new String[height][width];
		for (int row = 0; row < height; row++) {
			for (int col = 0; col < width; col++) {
				cells[row][col] = ' ';
			}
		}
		for (int i = 0; i < candles.size(); i++) {
			Candle candle = candles.get(i);
			int cmp = candle.close.compareTo(candle.open);
			String bodyColor = cmp == 0 ? FLAT : (cmp > 0 ? UP : DOWN);
			BigDecimal bodyTopPrice = candle.open.max(candle.close);
			BigDecimal bodyBottomPrice = candle.open.min(candle.close);
			int bodyTop = rowOf(bodyTopPrice, lowest, step, height);
			int bodyBottom = rowOf(bodyBottomPrice, lowest, step, height);
			boolean upperWick = candle.high.compareTo(bodyTopPrice) > 0;
			boolean lowerWick = candle.low.compareTo(bodyBottomPrice) < 0;
			// 只要 high 高于实体顶 / low 低于实体底，就为影线预留至少一行，
			// 避免粗糙刻度下影线与实体四舍五入到同一行而“消失”。
			int topMargin = upperWick ? 1 : 0;
			int bottomMargin = lowerWick ? 1 : 0;
			int minRow = topMargin;
			int maxRow = height - 1 - bottomMargin;
			bodyTop = clamp(bodyTop, minRow, maxRow);
			bodyBottom = clamp(bodyBottom, minRow, maxRow);
			if (bodyTop > bodyBottom) {
				int swap = bodyTop;
				bodyTop = bodyBottom;
				bodyBottom = swap;
			}
			int column = i * 2;
			if (upperWick) {
				int wickTop = Math.min(rowOf(candle.high, lowest, step, height), bodyTop - 1);
				for (int row = Math.max(0, wickTop); row < bodyTop; row++) {
					cells[row][column] = '│';
					colors[row][column] = WICK;
				}
			}
			for (int row = bodyTop; row <= bodyBottom; row++) {
				cells[row][column] = '█';
				colors[row][column] = bodyColor;
			}
			if (lowerWick) {
				int wickBottom = Math.max(rowOf(candle.low, lowest, step, height), bodyBottom + 1);
				for (int row = bodyBottom + 1; row <= Math.min(height - 1, wickBottom); row++) {
					cells[row][column] = '│';
					colors[row][column] = WICK;
				}
			}
		}

		lines.add(safeTitle);
		for (int row = 0; row < height; row++) {
			BigDecimal level = highest.subtract(step.multiply(BigDecimal.valueOf(row)));
			String label = formatLevel(level, step);
			int pad = LABEL_WIDTH - label.length();
			StringBuilder sb = new StringBuilder(LABEL_COLOR);
			for (int p = 0; p < pad; p++) sb.append(' ');
			sb.append(label).append(' ').append(RESET);
			String current = null;
			for (int col = 0; col < width; col++) {
				String color = colors[row][col];
				boolean changed = color == null ? current != null : !color.equals(current);
				if (changed) {
					sb.append(RESET);
					if (color != null) sb.append(color);
					current = color;
				}
				sb.append(cells[row][col]);
			}
			sb.append(RESET);
			lines.add(sb.toString());
		}
		lines.add(axisLine(candles));
		return lines;
	}

	/** 清洗数据：缺失或非正价格用同日其他价格兜底，并把 high/low 修正到包住实体。 */
	private static List<Candle> normalize(List<KlineBar> bars) {
		List<Candle> candles = new ArrayList<>();
		for (KlineBar bar : bars) {
			if (bar == null) continue;
			BigDecimal open = positiveOrNull(bar.open);
			BigDecimal high = positiveOrNull(bar.high);
			BigDecimal low = positiveOrNull(bar.low);
			BigDecimal close = positiveOrNull(bar.close);
			if (open == null && high == null && low == null && close == null) continue;
			if (close == null) close = open != null ? open : (high != null ? high : low);
			if (open == null) open = close;
			BigDecimal bodyTop = open.max(close);
			BigDecimal bodyBottom = open.min(close);
			if (high == null) {
				high = bodyTop;
			} else if (high.compareTo(bodyTop) < 0) {
				high = bodyTop;
			}
			if (low == null) {
				low = bodyBottom;
			} else if (low.compareTo(bodyBottom) > 0) {
				low = bodyBottom;
			}
			candles.add(new Candle(bar.epochDay, open, high, low, close));
		}
		return candles;
	}

	private static BigDecimal positiveOrNull(BigDecimal value) {
		return value != null && value.signum() > 0 ? value : null;
	}

	/** 选不小于 raw 的最小 nice 步长：1、2、2.5、5、10 × 10^n。 */
	private static BigDecimal niceStep(BigDecimal raw) {
		BigDecimal target = raw.max(MIN_STEP);
		int exponent = target.precision() - target.scale() - 1;
		BigDecimal best = null;
		for (int k = exponent - 1; k <= exponent + 1; k++) {
			for (BigDecimal mantissa : MANTISSAS) {
				BigDecimal candidate = mantissa.scaleByPowerOfTen(k);
				if (candidate.compareTo(target) >= 0 && (best == null || candidate.compareTo(best) < 0)) {
					best = candidate;
				}
			}
		}
		return best == null ? BigDecimal.TEN.scaleByPowerOfTen(exponent + 1) : best;
	}

	/**
	 * 选一个 nice 步长，使“最高刻度向上取整到步长整数倍、最低刻度 = 最高 - (height-1)×步长”
	 * 能同时覆盖 max 和 min。步长只向上抬档（通常 range/(height-1) 已足够；仅当最高刻度进位
	 * 导致最低刻度高于 min 时才升一档），保证不会漏掉最低价。
	 */
	private static BigDecimal coveringStep(BigDecimal raw, BigDecimal max, BigDecimal min, int height) {
		BigDecimal step = niceStep(raw);
		for (int guard = 0; guard < 32; guard++) {
			BigDecimal highest = ceilToStep(max, step);
			BigDecimal lowest = highest.subtract(step.multiply(BigDecimal.valueOf(height - 1)));
			if (lowest.compareTo(min) <= 0) return step;
			step = nextNiceStep(step);
		}
		return step;
	}

	/** nice 步长序列的下一档：1 → 2 → 2.5 → 5 → 10 → 20 → … */
	private static BigDecimal nextNiceStep(BigDecimal step) {
		BigDecimal normalized = step.stripTrailingZeros();
		int exponent = normalized.precision() - normalized.scale() - 1;
		BigDecimal mantissa = normalized.movePointLeft(exponent);
		if (mantissa.compareTo(BigDecimal.ONE) == 0) return BigDecimal.valueOf(2).scaleByPowerOfTen(exponent);
		if (mantissa.compareTo(BigDecimal.valueOf(2)) == 0) return STEP_TWO_POINT_FIVE.scaleByPowerOfTen(exponent);
		if (mantissa.compareTo(STEP_TWO_POINT_FIVE) == 0) return BigDecimal.valueOf(5).scaleByPowerOfTen(exponent);
		return BigDecimal.ONE.scaleByPowerOfTen(exponent + 1);
	}

	/** 向上取整到步长的整数倍。 */
	private static BigDecimal ceilToStep(BigDecimal value, BigDecimal step) {
		return value.divide(step, 0, RoundingMode.CEILING).multiply(step);
	}

	/** 价格映射到字符行：0=最高刻度行，height-1=最低刻度行。 */
	private static int rowOf(BigDecimal price, BigDecimal lowest, BigDecimal step, int height) {
		BigDecimal units = price.subtract(lowest).divide(step, 0, RoundingMode.HALF_UP);
		int fromBottom;
		if (units.signum() <= 0) {
			fromBottom = 0;
		} else if (units.compareTo(BigDecimal.valueOf(height - 1)) >= 0) {
			fromBottom = height - 1;
		} else {
			fromBottom = units.intValue();
		}
		return height - 1 - fromBottom;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	/**
	 * 刻度标签：步长 >= 0.1 时保留 2 位小数；更小的步长最多 4 位小数，
	 * 去掉多余尾零但至少保留 2 位（如 10.00、9.995、14.9475）。
	 */
	private static String formatLevel(BigDecimal level, BigDecimal step) {
		if (step.compareTo(TWO_DECIMAL_THRESHOLD) >= 0) {
			return level.setScale(2, RoundingMode.HALF_UP).toPlainString();
		}
		BigDecimal rounded = level.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
		String text = rounded.toPlainString();
		int dot = text.indexOf('.');
		if (dot < 0) {
			return text + ".00";
		}
		int decimals = text.length() - dot - 1;
		if (decimals < 2) {
			text += "0".repeat(2 - decimals);
		}
		return text;
	}

	private static String dayLabel(long epochDay) {
		LocalDate date = LocalDate.ofEpochDay(epochDay);
		return String.format("%02d-%02d", date.getMonthValue(), date.getDayOfMonth());
	}

	/**
	 * 日期轴：图形区从 index 9 开始；首标签贴第一根 bar 起始列，尾标签右对齐到整体右边界
	 * （9 + width），总宽度允许时在中间 bar 起始列居中放中间标签，绝不重叠/截断。
	 */
	private static String axisLine(List<Candle> candles) {
		int count = candles.size();
		String first = dayLabel(candles.get(0).epochDay);
		if (count == 1) {
			return AXIS_PREFIX + first;
		}
		String last = dayLabel(candles.get(count - 1).epochDay);
		int minTotal = GRAPH_OFFSET + count * 2;
		int firstEnd = GRAPH_OFFSET + first.length();
		int lastStart = minTotal - last.length();
		if (lastStart <= firstEnd) {
			// 极窄（2~4 根 bar）时 9+width 放不下两个 MM-dd，向右顺延并留一个空格，保证不重叠。
			lastStart = firstEnd + 1;
		}
		int total = Math.max(minTotal, lastStart + last.length());
		char[] out = new char[total];
		for (int i = 0; i < total; i++) out[i] = ' ';
		writeAt(out, GRAPH_OFFSET, first);
		writeAt(out, lastStart, last);
		if (count > 2) {
			int midIndex = count / 2;
			String middle = dayLabel(candles.get(midIndex).epochDay);
			int centerColumn = GRAPH_OFFSET + midIndex * 2;
			int midStart = centerColumn - middle.length() / 2;
			// 与首/尾标签之间至少要留 1 个空格，避免日期糊在一起（如 12-2312-26）。
			if (midStart > firstEnd && midStart + middle.length() < lastStart) {
				writeAt(out, midStart, middle);
			}
		}
		int end = total;
		while (end > GRAPH_OFFSET && out[end - 1] == ' ') end--;
		return AXIS_PREFIX + new String(out, GRAPH_OFFSET, end - GRAPH_OFFSET);
	}

	private static void writeAt(char[] target, int offset, String text) {
		for (int i = 0; i < text.length(); i++) {
			target[offset + i] = text.charAt(i);
		}
	}

	/** 迷你趋势条（sparkline）：用 ▁▂▃▄▅▆▇█ 表示最近 N 个收盘价。 */
	public static String sparkline(List<BigDecimal> closes) {
		if (closes == null || closes.isEmpty()) {
			return "§8—";
		}
		String blocks = "▁▂▃▄▅▆▇█";
		BigDecimal min = null;
		BigDecimal max = null;
		for (BigDecimal value : closes) {
			if (value == null) continue;
			if (min == null || value.compareTo(min) < 0) min = value;
			if (max == null || value.compareTo(max) > 0) max = value;
		}
		if (min == null || max == null) {
			return "§8—";
		}
		BigDecimal range = max.subtract(min);
		StringBuilder sb = new StringBuilder();
		for (BigDecimal value : closes) {
			if (value == null) continue;
			int index = range.signum() == 0 ? 4
				: value.subtract(min).multiply(BigDecimal.valueOf(blocks.length() - 1)).divide(range, 0, RoundingMode.HALF_UP).intValue();
			index = Math.max(0, Math.min(blocks.length() - 1, index));
			sb.append(blocks.charAt(index));
		}
		return sb.toString();
	}
}
