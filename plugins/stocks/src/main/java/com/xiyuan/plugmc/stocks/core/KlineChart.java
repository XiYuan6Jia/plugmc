package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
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

	/**
	 * 把 bars（旧→新）画成聊天栏多行文本。
	 * @param rows 纵向字符行数（建议 8，最多 16）
	 */
	public static List<String> render(String title, List<KlineBar> bars, int rows) {
		int height = Math.max(4, Math.min(16, rows));
		List<String> lines = new ArrayList<>();
		if (bars == null || bars.isEmpty()) {
			lines.add(title + " §7暂无 K 线数据");
			return lines;
		}
		BigDecimal max = null;
		BigDecimal min = null;
		for (KlineBar bar : bars) {
			BigDecimal close = positive(bar.close, BigDecimal.ZERO);
			BigDecimal high = positive(bar.high, close);
			BigDecimal low = positive(bar.low, close);
			if (high.signum() <= 0) continue;
			if (max == null || high.compareTo(max) > 0) max = high;
			if (min == null || low.compareTo(min) < 0) min = low;
		}
		if (max == null || min == null) {
			lines.add(title + " §7暂无有效价格");
			return lines;
		}
		BigDecimal range = max.subtract(min);
		if (range.signum() == 0) {
			BigDecimal pad = max.abs().multiply(new BigDecimal("0.02")).max(new BigDecimal("0.02"));
			max = max.add(pad);
			min = min.subtract(pad);
			range = max.subtract(min);
		} else {
			BigDecimal pad = range.multiply(new BigDecimal("0.06"));
			max = max.add(pad);
			min = min.subtract(pad);
			range = max.subtract(min);
		}
		int width = bars.size() * 2;
		char[] cells = new char[width];
		String[] colors = new String[width];
		Arrays.fill(cells, ' ');
		int[] wickTop = new int[bars.size()];
		int[] wickBottom = new int[bars.size()];
		int[] bodyTop = new int[bars.size()];
		int[] bodyBottom = new int[bars.size()];
		for (int i = 0; i < bars.size(); i++) {
			KlineBar bar = bars.get(i);
			BigDecimal close = positive(bar.close, BigDecimal.ZERO);
			BigDecimal open = positive(bar.open, close);
			BigDecimal high = positive(bar.high, close.max(open));
			BigDecimal low = positive(bar.low, close.min(open));
			boolean up = close.compareTo(open) >= 0;
			String color = close.compareTo(open) == 0 ? FLAT : (up ? UP : DOWN);
			int wTop = rowOf(high, min, range, height);
			int wBottom = rowOf(low, min, range, height);
			int bTop = rowOf(open.max(close), min, range, height);
			int bBottom = rowOf(open.min(close), min, range, height);
			int column = i * 2;
			for (int row = wTop; row <= wBottom; row++) {
				boolean inBody = row >= bTop && row <= bBottom;
				cells[column] = inBody ? '█' : '│';
				colors[column] = inBody ? color : WICK;
			}
		}
		lines.add(title);
		for (int row = 0; row < height; row++) {
			BigDecimal level = max.subtract(range.multiply(BigDecimal.valueOf(row))
				.divide(BigDecimal.valueOf(height - 1), 8, RoundingMode.HALF_UP));
			String label = String.format("%8s ", level.setScale(2, RoundingMode.HALF_UP).toPlainString());
			StringBuilder sb = new StringBuilder("§7").append(label).append("§r");
			String current = null;
			for (int i = 0; i < width; i++) {
				String color = colors[i] == null ? "" : colors[i];
				if (!color.equals(current)) {
					sb.append("§r").append(color);
					current = color;
				}
				sb.append(cells[i]);
			}
			sb.append("§r");
			lines.add(sb.toString());
		}
		StringBuilder axis = new StringBuilder("§7        ");
		long first = bars.get(0).epochDay;
		long last = bars.get(bars.size() - 1).epochDay;
		axis.append(String.format("%-10s", dayLabel(first)));
		if (bars.size() > 2) {
			axis.append(String.format("%-10s", dayLabel(bars.get(bars.size() / 2).epochDay)));
		}
		axis.append(dayLabel(last));
		lines.add(axis.toString());
		return lines;
	}

	private static BigDecimal positive(BigDecimal value, BigDecimal fallback) {
		if (value != null && value.signum() > 0) {
			return value;
		}
		return fallback == null ? BigDecimal.ZERO : fallback;
	}

	/** 价格映射到字符行：0=最高行，height-1=最低行。 */
	private static int rowOf(BigDecimal price, BigDecimal min, BigDecimal range, int height) {
		BigDecimal ratio = price.subtract(min).divide(range, 8, RoundingMode.HALF_UP);
		int fromBottom = ratio.multiply(BigDecimal.valueOf(height - 1)).setScale(0, RoundingMode.HALF_UP).intValue();
		fromBottom = Math.max(0, Math.min(height - 1, fromBottom));
		return height - 1 - fromBottom;
	}

	private static String dayLabel(long epochDay) {
		java.time.LocalDate date = java.time.LocalDate.ofEpochDay(epochDay);
		return String.format("%02d-%02d", date.getMonthValue(), date.getDayOfMonth());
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
