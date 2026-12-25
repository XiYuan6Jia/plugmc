package com.xiyuan.plugmc.stocks.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * KlineChart 纯 Java 渲染测试：二维蜡烛网格、nice tick 刻度、日期轴对齐与 sparkline。
 * 断言时先剥离 § 色码，只看等宽字符画布。
 */
class KlineChartTest {
	private static final String TITLE = "§7STEEL 日K";

	/** 去掉 §x 旧版色码，保留等宽字符。 */
	private static String strip(String line) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c == '§' && i + 1 < line.length()) {
				i++;
				continue;
			}
			sb.append(c);
		}
		return sb.toString();
	}

	private static KlineBar bar(String day, String open, String high, String low, String close) {
		KlineBar b = new KlineBar(java.time.LocalDate.parse(day).toEpochDay(), new BigDecimal(open));
		b.open = new BigDecimal(open);
		b.high = new BigDecimal(high);
		b.low = new BigDecimal(low);
		b.close = new BigDecimal(close);
		return b;
	}

	private static List<String> graphLines(List<String> lines, int rows) {
		assertEquals(1 + rows + 1, lines.size(), "应返回 标题 + height + 日期轴");
		return lines.subList(1, 1 + rows);
	}

	/** 数据行的 8 字符标签（去色码后）。 */
	private static String labelOf(String line) {
		String plain = strip(line);
		assertEquals(' ', plain.charAt(8), "标签第 9 个字符应为空格: [" + plain + "]");
		return plain.substring(0, 8);
	}

	private static int graphColumnStart() {
		return 9;
	}

	/** 某一行、某根 bar 的图形字符（去色码后）。 */
	private static char cellAt(String line, int barIndex) {
		String plain = strip(line);
		return plain.charAt(graphColumnStart() + barIndex * 2);
	}

	/** 带色码行里某根 bar 图形列前的颜色码（取紧邻该字符的 §x；若被重置则返回空串）。 */
	private static String colorAt(String rawLine, int barIndex) {
		int plainIndex = graphColumnStart() + barIndex * 2;
		int i = 0;
		int plain = 0;
		String color = "";
		while (i < rawLine.length()) {
			char c = rawLine.charAt(i);
			if (c == '§') {
				color = rawLine.substring(i, i + 2);
				i += 2;
				continue;
			}
			if (plain == plainIndex) {
				return color;
			}
			plain++;
			i++;
		}
		return "";
	}

	private static int bodyRows(List<String> lines, int rows, int barIndex) {
		int n = 0;
		for (String line : graphLines(lines, rows)) {
			if (cellAt(line, barIndex) == '█') n++;
		}
		return n;
	}

	private static List<Integer> wickRows(List<String> lines, int rows, int barIndex) {
		List<Integer> result = new ArrayList<>();
		List<String> data = graphLines(lines, rows);
		for (int r = 0; r < data.size(); r++) {
			if (cellAt(data.get(r), barIndex) == '│') result.add(r);
		}
		return result;
	}

	private static void assertNoNull(List<String> lines) {
		for (String line : lines) {
			assertNotNull(line);
			assertFalse(line.contains("null"), line);
		}
	}

	private static void assertOnlySectionCodes(List<String> lines) {
		for (String line : lines) {
			assertFalse(line.contains("&"), "不应出现 & 色码: " + line);
			for (int i = 0; i < line.length(); i++) {
				if (line.charAt(i) == '§') {
					assertTrue(i + 1 < line.length(), "§ 色码不能悬空: " + line);
					assertTrue("0123456789abcdefklmnor".indexOf(Character.toLowerCase(line.charAt(i + 1))) >= 0,
						"非法 § 色码: " + line);
				}
			}
		}
	}

	// ------------------------------------------------------------------ 单根平盘

	@Test
	void singleFlatBarDrawsBodyOnOnlyOneRow() {
		KlineBar flat = bar("2026-12-26", "10.00", "10.00", "10.00", "10.00");
		List<String> lines = KlineChart.render(TITLE, List.of(flat), 8);
		assertEquals(10, lines.size());
		assertEquals(TITLE, lines.get(0));
		assertNoNull(lines);
		assertOnlySectionCodes(lines);
		List<String> data = graphLines(lines, 8);
		int width = 2;
		for (String raw : data) {
			String plain = strip(raw);
			assertEquals(9 + width, plain.length(), "行为 9 + bars*2 宽: [" + plain + "]");
		}
		int occupiedRows = 0;
		int bodyOn = -1;
		for (int r = 0; r < data.size(); r++) {
			char c = cellAt(data.get(r), 0);
			if (c == '█' || c == '│') occupiedRows++;
			if (c == '█') bodyOn = r;
		}
		assertEquals(1, occupiedRows, "平盘只应有 1 行有图形，不能每行都有");
		assertTrue(bodyOn >= 0, "必须存在实体块 █");
		assertEquals(KlineChart.FLAT, colorAt(data.get(bodyOn), 0), "平盘实体用 §e");
		assertEquals(' ', strip(data.get(bodyOn)).charAt(10), "图形列后面必须是空格列");
		// 实体落在中间行附近，不是贴顶或贴底
		assertTrue(bodyOn >= 2 && bodyOn <= 5, "平盘实体应居中附近，实际行 " + bodyOn);
		// 日期轴：只有 1 根 bar 时只出现一次日期
		String axis = strip(lines.get(lines.size() - 1));
		assertTrue(axis.startsWith("         "), "轴前缀应为 9 个空格: [" + axis + "]");
		assertEquals("         12-26", axis, "单根 bar 日期放 index 9，不重复打印");
		assertEquals(1, lines.get(lines.size() - 1).split("12-26", -1).length - 1, "日期只打印一次");
		assertTrue(lines.get(lines.size() - 1).startsWith("§7"), "轴以 §7 开头");
	}

	@Test
	void flatBarWithHighLowWicksKeepsYellowBodyBetweenGreyWicks() {
		KlineBar flat = bar("2026-12-26", "10.00", "11.00", "9.00", "10.00");
		List<String> lines = KlineChart.render("平盘带影线", List.of(flat), 8);
		List<String> data = graphLines(lines, 8);
		assertEquals(1, bodyRows(lines, 8, 0), "平盘实体至少 1 行且不高于 1 行");
		List<Integer> wicks = wickRows(lines, 8, 0);
		assertFalse(wicks.isEmpty(), "high/low 超出实体应有影线");
		int bodyRow = -1;
		for (int r = 0; r < data.size(); r++) {
			if (cellAt(data.get(r), 0) == '█') bodyRow = r;
		}
		assertTrue(bodyRow >= 0);
		assertEquals(KlineChart.FLAT, colorAt(data.get(bodyRow), 0));
		boolean above = false;
		boolean below = false;
		for (int w : wicks) {
			assertEquals(KlineChart.WICK, colorAt(data.get(w), 0), "影线用 §8");
			if (w < bodyRow) above = true;
			if (w > bodyRow) below = true;
		}
		assertTrue(above && below, "平盘上下都应有影线，行=" + wicks + " 实体=" + bodyRow);
	}

	// ------------------------------------------------------------------ 单根大阳/大阴

	@Test
	void singleBigBullBarHasRedBodyAndGreyWicksAboveAndBelow() {
		KlineBar bull = bar("2026-12-26", "10.0", "15.25", "9.67", "14.95");
		List<String> lines = KlineChart.render(TITLE, List.of(bull), 8);
		List<String> data = graphLines(lines, 8);
		assertNoNull(lines);
		assertOnlySectionCodes(lines);
		int bodyRows = bodyRows(lines, 8, 0);
		assertTrue(bodyRows > 1, "大阳线实体应跨多行，实际 " + bodyRows);
		int firstBody = -1;
		int lastBody = -1;
		for (int r = 0; r < data.size(); r++) {
			char c = cellAt(data.get(r), 0);
			if (c == '█') {
				if (firstBody < 0) firstBody = r;
				lastBody = r;
				assertEquals(KlineChart.UP, colorAt(data.get(r), 0), "阳线实体用 §c");
			}
		}
		assertTrue(firstBody >= 0, "必须存在实体");
		// high 15.25 > max(open,close)=14.95：实体上方出现 §8│
		assertTrue(firstBody > 0, "实体上方应留出影线行");
		assertEquals('│', cellAt(data.get(firstBody - 1), 0), "实体上方一行必须是影线");
		assertEquals(KlineChart.WICK, colorAt(data.get(firstBody - 1), 0), "上影线用 §8");
		assertTrue(wickRows(lines, 8, 0).contains(firstBody - 1));
		// low 9.67 < min(open,close)=10.0：实体下方出现影线
		assertTrue(lastBody < 7, "实体下方应留出影线行");
		assertEquals('│', cellAt(data.get(lastBody + 1), 0), "实体下方一行必须是影线");
		assertEquals(KlineChart.WICK, colorAt(data.get(lastBody + 1), 0), "下影线用 §8");
		assertTrue(wickRows(lines, 8, 0).contains(lastBody + 1));
		// 无 & 色码
		for (String line : lines) assertFalse(line.contains("&"), line);
		// 刻度覆盖：顶 >= high, 底 <= low
		List<BigDecimal> levels = levels(lines, 8);
		assertTrue(levels.get(0).compareTo(new BigDecimal("15.25")) >= 0);
		assertTrue(levels.get(levels.size() - 1).compareTo(new BigDecimal("9.67")) <= 0);
	}

	@Test
	void singleBigBearBarIsGreenWithWicks() {
		KlineBar bear = bar("2026-12-26", "14.95", "15.25", "9.67", "10.0");
		List<String> lines = KlineChart.render(TITLE, List.of(bear), 8);
		List<String> data = graphLines(lines, 8);
		int rows = 0;
		int first = -1;
		int last = -1;
		for (int r = 0; r < data.size(); r++) {
			if (cellAt(data.get(r), 0) == '█') {
				if (first < 0) first = r;
				last = r;
				rows++;
				assertEquals(KlineChart.DOWN, colorAt(data.get(r), 0), "阴线实体用 §a");
			}
		}
		assertTrue(rows > 1, "大阴线实体应多行");
		assertEquals('│', cellAt(data.get(first - 1), 0), "上影线位置");
		assertEquals(KlineChart.WICK, colorAt(data.get(first - 1), 0));
		assertEquals('│', cellAt(data.get(last + 1), 0), "下影线位置");
		assertEquals(KlineChart.WICK, colorAt(data.get(last + 1), 0));
	}

	@Test
	void bearAndFlatColorsDistinctAndSmallBodyAtLeastOneRow() {
		List<KlineBar> bars = List.of(
			bar("2026-12-20", "10.00", "10.01", "9.99", "10.00"),   // 平盘 §e
			bar("2026-12-21", "10.00", "10.04", "9.96", "10.02"),   // 小阳 §c
			bar("2026-12-22", "10.02", "10.04", "9.96", "9.99")     // 小阴 §a
		);
		List<String> lines = KlineChart.render(TITLE, bars, 8);
		List<String> data = graphLines(lines, 8);
		for (int i = 0; i < bars.size(); i++) {
			String expected = i == 0 ? KlineChart.FLAT : (i == 1 ? KlineChart.UP : KlineChart.DOWN);
			boolean foundBody = false;
			for (String line : data) {
				if (cellAt(line, i) == '█') {
					foundBody = true;
					assertEquals(expected, colorAt(line, i), "第 " + i + " 根实体颜色");
				} else if (cellAt(line, i) == '│') {
					assertEquals(KlineChart.WICK, colorAt(line, i), "第 " + i + " 根影线颜色");
				}
			}
			assertTrue(foundBody, "第 " + i + " 根至少有 1 行实体");
		}
		// 每根 bar 的颜色只作用图形列：后一列始终是空格
		for (String line : data) {
			String plain = strip(line);
			for (int i = 0; i < bars.size(); i++) {
				assertEquals(' ', plain.charAt(9 + i * 2 + 1), "图形列后为空格列");
			}
		}
	}

	// ------------------------------------------------------------------ 8 根多日

	private static List<KlineBar> eightBars() {
		List<KlineBar> bars = new ArrayList<>();
		// 12-19..12-25 七根微跌，12-26 最后一根大阳线
		String[] highs = {"10.08", "10.03", "9.99", "9.96", "9.93", "9.90", "9.87", "12.30"};
		String[] lows = {"9.96", "9.91", "9.87", "9.84", "9.81", "9.78", "9.75", "9.60"};
		for (int i = 0; i < 8; i++) {
			String date = java.time.LocalDate.of(2026, 12, 19).plusDays(i).toString();
			String open;
			String close;
			if (i < 7) {
				open = String.format("%.2f", 10.00 - 0.02 * i);
				close = String.format("%.2f", 9.97 - 0.02 * i);
			} else {
				open = "9.80";
				close = "12.00";
			}
			bars.add(bar(date, open, highs[i], lows[i], close));
		}
		return bars;
	}

	@Test
	void eightBarsEachHasGraphGlyphAtCorrectColumnAndDatesAlign() {
		List<KlineBar> bars = eightBars();
		int rows = 8;
		int width = bars.size() * 2;
		List<String> lines = KlineChart.render(TITLE, bars, rows);
		assertEquals(1 + rows + 1, lines.size());
		assertEquals(TITLE, lines.get(0));
		assertNoNull(lines);
		assertOnlySectionCodes(lines);
		List<String> data = graphLines(lines, rows);
		for (String raw : data) {
			String plain = strip(raw);
			assertEquals(9 + width, plain.length(), "宽度应为 9 + width: [" + plain + "]");
			assertFalse(plain.contains("null"));
		}
		// 每根 bar 至少一个非空格图形字符，且只出现在自己的图形列
		for (int i = 0; i < bars.size(); i++) {
			boolean any = false;
			for (String line : data) {
				// 图形列
				char glyph = cellAt(line, i);
				if (glyph == '█' || glyph == '│') any = true;
				assertEquals(' ', strip(line).charAt(9 + i * 2 + 1), "每根 bar 的空格列必须为空");
				// 除本列外，其它列不会串入本 bar 的图形附近：只检查位置正确性
			}
			assertTrue(any, "第 " + i + " 根 bar 没有任何图形字符");
		}
		// 最后一根大阳线：红实体多行 + 上影线
		assertTrue(bodyRows(lines, rows, 7) > 3, "最后一根大阳线实体应明显更高");
		for (String line : data) {
			if (cellAt(line, 7) == '█') assertEquals(KlineChart.UP, colorAt(line, 7));
		}
		// 日期轴：首标签贴 index 9，尾标签右对齐到整体右边界 9+width，中间标签存在且不重叠
		String axisRaw = lines.get(lines.size() - 1);
		String axis = strip(axisRaw);
		assertTrue(axisRaw.startsWith("§7"), "轴前缀 §7");
		assertTrue(axis.startsWith("         "), "轴前缀 9 空格: [" + axis + "]");
		int total = 9 + width;
		assertEquals("12-19", axis.substring(9, 14), "首标签在 index 9");
		assertEquals("12-26", axis.substring(total - 5, total), "尾标签右对齐到 9+width");
		assertEquals(total - 1, axis.length() - 1, "轴行无多余右尾空格");
		assertEquals('6', axis.charAt(total - 1), "最后字符为日期末尾");
		// 8 根时首尾标签已占 9..13 与 20..24；中间标签 15..19 与尾标签之间无空格可隔，故不放中间标签。
		int midIndex = bars.size() / 2;
		String midLabel = "12-23";
		int center = 9 + midIndex * 2;
		int midStart = center - midLabel.length() / 2;
		int firstEnd = 9 + "12-19".length();
		int lastStart = total - "12-26".length();
		if (midStart > firstEnd && midStart + midLabel.length() < lastStart) {
			assertEquals(midLabel, axis.substring(midStart, midStart + midLabel.length()), "中间标签居中");
		} else {
			assertFalse(axis.contains(midLabel), "放不下且无间隔时不应硬塞中间标签: [" + axis + "]");
		}
		// 任何两个日期标签之间至少有一个空格，且每个标签只出现一次
		assertEquals(1, countOccurrences(axis, "12-19"));
		assertEquals(1, countOccurrences(axis, "12-26"));
		assertEquals(' ', axis.charAt(14), "首尾标签之间必须有分隔空格");
		assertFalse(axis.contains("12-1912-"), "日期不能粘连");
		assertFalse(axis.contains("12-2612-"), "日期不能粘连");
		// 所有行数字母日期标签之外无别的文字；最后一行是轴，不含蜡烛
		assertFalse(axis.contains("█") || axis.contains("│"));
	}

	private static int countOccurrences(String text, String needle) {
		int count = 0;
		int from = 0;
		while (true) {
			int idx = text.indexOf(needle, from);
			if (idx < 0) break;
			count++;
			from = idx + 1;
		}
		return count;
	}

	@Test
	void twoBarsNeverDuplicateOrOverlapDateLabels() {
		List<KlineBar> bars = List.of(
			bar("2026-12-25", "10", "10.2", "9.8", "10.1"),
			bar("2026-12-26", "10.1", "10.3", "9.9", "10.2")
		);
		List<String> lines = KlineChart.render(TITLE, bars, 8);
		String axis = strip(lines.get(lines.size() - 1));
		assertFalse(axis.contains("null"));
		assertEquals(1, countOccurrences(axis, "12-25"), "首日期只出现一次");
		assertEquals(1, countOccurrences(axis, "12-26"), "尾日期只出现一次");
		// 首标签 index 9；尾标签右对齐到 9+width = 13 → 从 index 9 开始会重叠时顺延（至少不重叠）
		assertEquals("12-25", axis.substring(9, 14));
		int lastStart = axis.lastIndexOf("12-26");
		assertTrue(lastStart >= 15, "两根 bar 时尾标签顺延避免重叠: [" + axis + "]");
		assertEquals(lastStart + 5, axis.length(), "轴行在尾标签结束处结束，无多余尾空格");
	}

	@Test
	void barsWithLongDatesRemainAligned() {
		// 128 根 bar：首尾日期相隔很久，宽度充足
		List<KlineBar> bars = new ArrayList<>();
		for (int i = 0; i < 128; i++) {
			bars.add(bar(java.time.LocalDate.of(2026, 1, 1).plusDays(i).toString(), "10", "10.2", "9.8", i % 2 == 0 ? "10.1" : "9.9"));
		}
		List<String> lines = KlineChart.render(TITLE, bars, 16);
		assertEquals(18, lines.size());
		assertNoNull(lines);
		String axis = strip(lines.get(lines.size() - 1));
		int total = 9 + bars.size() * 2;
		assertEquals(total, axis.length(), "轴行到整体右边界结束");
		assertTrue(axis.startsWith("         01-01"), "首标签 index 9");
		assertEquals("05-08", axis.substring(total - 5, total), "尾标签右对齐");
		int lastStart = total - 5;
		int firstEnd = 9 + 5;
		for (String line : graphLines(lines, 16)) {
			assertEquals(total, strip(line).length());
		}
		// 轴上的日期片段彼此不重叠
		boolean midFound = false;
		int midIndex = bars.size() / 2;
		String mid = java.time.LocalDate.of(2026, 1, 1).plusDays(midIndex).format(java.time.format.DateTimeFormatter.ofPattern("MM-dd"));
		int midStart = 9 + midIndex * 2 - mid.length() / 2;
		if (midStart >= firstEnd && midStart + mid.length() <= lastStart) {
			assertEquals(mid, axis.substring(midStart, midStart + mid.length()));
			midFound = true;
		}
		assertTrue(midFound, "宽度充足时应放中间标签");
	}

	// ------------------------------------------------------------------ 刻度

	private static List<BigDecimal> levels(List<String> lines, int rows) {
		List<BigDecimal> result = new ArrayList<>();
		for (String line : graphLines(lines, rows)) {
			String label = labelOf(line).trim();
			result.add(new BigDecimal(label));
		}
		return result;
	}

	private static void assertMonotonicLabelsAndCoverage(List<String> lines, int rows, List<KlineBar> bars) {
		List<BigDecimal> lv = levels(lines, rows);
		assertEquals(rows, lv.size());
		for (int i = 0; i < rows; i++) {
			String label = labelOf(graphLines(lines, rows).get(i));
			assertEquals(8, label.length(), "标签 8 字符右对齐");
			assertTrue(label.matches("\\s*\\d+\\.\\d{2,4}"), "标签格式: [" + label + "]");
			if (i > 0) {
				assertTrue(lv.get(i).compareTo(lv.get(i - 1)) < 0, "档位价格应随行严格递减: " + lv);
			}
		}
		BigDecimal maxHigh = null;
		BigDecimal minLow = null;
		for (KlineBar b : bars) {
			if (maxHigh == null || b.high.compareTo(maxHigh) > 0) maxHigh = b.high;
			if (minLow == null || b.low.compareTo(minLow) < 0) minLow = b.low;
		}
		assertTrue(lv.get(0).compareTo(maxHigh) >= 0, "最高标签应 >= 所有 high");
		assertTrue(lv.get(rows - 1).compareTo(minLow) <= 0, "最低标签应 <= 所有 low");
		// 所有标签行都以 §7 开头、标签后 §r
		for (String line : graphLines(lines, rows)) {
			assertTrue(line.startsWith("§7"), line);
			String plain = strip(line);
			assertEquals(' ', plain.charAt(8), "标签后应为 1 个空格");
			assertTrue(plain.substring(0, 8).matches(" *\\d+\\.\\d{2,4}"), "标签前缀 §7 后为右对齐价格: [" + plain.substring(0, 9) + "]");
		}
	}

	@Test
	void labelsAreNiceTicksMonotonicAndCoverAllHighLow() {
		List<KlineBar> bars = eightBars();
		for (int rows = 4; rows <= 16; rows++) {
			List<String> lines = KlineChart.render(TITLE, bars, rows);
			assertMonotonicLabelsAndCoverage(lines, rows, bars);
			// 步长应属于 nice 集合 {1,2,2.5,5,10}×10^n
			List<BigDecimal> lv = levels(lines, rows);
			BigDecimal step = lv.get(0).subtract(lv.get(1));
			BigDecimal norm = step.stripTrailingZeros();
			BigDecimal mantissa = norm.movePointLeft(norm.precision() - norm.scale() - 1).stripTrailingZeros();
			assertTrue(List.of(new BigDecimal("1"), new BigDecimal("2"), new BigDecimal("2.5"), new BigDecimal("5"))
				.contains(mantissa) || mantissa.compareTo(BigDecimal.ONE) == 0 && norm.scale() <= 0,
				"步长应为 1/2/2.5/5/10 × 10^n，实际 " + step + " (mantissa=" + mantissa + ", scale=" + norm.scale() + ")");
			// 最高刻度是步长的整数倍
			assertEquals(0, lv.get(0).remainder(step).signum(), "最高刻度应为步长整数倍");
			// 每根 bar 都有图形
			for (int i = 0; i < bars.size(); i++) {
				assertTrue(bodyRows(lines, rows, i) >= 1, "rows=" + rows + " 第 " + i + " 根缺实体");
			}
		}
	}

	@Test
	void rowsAreClampedBetween4And16() {
		List<KlineBar> bars = List.of(bar("2026-12-26", "10", "10.5", "9.5", "10.2"));
		assertEquals(1 + 4 + 1, KlineChart.render(TITLE, bars, 1).size());
		assertEquals(1 + 4 + 1, KlineChart.render(TITLE, bars, -5).size());
		assertEquals(1 + 16 + 1, KlineChart.render(TITLE, bars, 99).size());
		assertEquals(1 + 8 + 1, KlineChart.render(TITLE, bars, 8).size());
	}

	@Test
	void tinyRangeUsesSmallNiceStepWithUpTo4Decimals() {
		// 区间 0.0017：步长 0.00025，最高刻度 14.9475；标签最多 4 位小数
		List<KlineBar> bars = List.of(bar("2026-12-26", "14.94600", "14.94750", "14.94580", "14.94700"));
		List<String> lines = KlineChart.render(TITLE, bars, 8);
		List<BigDecimal> lv = levels(lines, 8);
		BigDecimal step = lv.get(0).subtract(lv.get(1));
		assertTrue(step.compareTo(new BigDecimal("0.1")) < 0, "小步长: " + step);
		assertEquals(new BigDecimal("14.9475"), lv.get(0).setScale(4));
		assertEquals(8, lv.size());
		for (int i = 0; i < 8; i++) {
			String label = labelOf(graphLines(lines, 8).get(i)).trim();
			int dot = label.indexOf('.');
			assertTrue(dot > 0, label);
			int decimals = label.length() - dot - 1;
			assertTrue(decimals >= 2 && decimals <= 4, "小步长标签 2~4 位小数: " + label);
		}
		assertMonotonicLabelsAndCoverage(lines, 8, bars);
	}

	@Test
	void tinyRangeWithStep0001ShowsTrimmedDecimalsAtLeastTwo() {
		// 区间 0.0005 → 步长 0.0001；14.9475 顶档应为 14.9475，14.9470 显示为 14.947
		List<KlineBar> bars = List.of(bar("2026-12-26", "14.9471", "14.9475", "14.9470", "14.9472"));
		List<String> lines = KlineChart.render(TITLE, bars, 8);
		List<String> data = graphLines(lines, 8);
		assertEquals("14.9475", labelOf(data.get(0)).trim());
		assertEquals("14.9468", labelOf(data.get(7)).trim());
		boolean sawTrimmed = false;
		for (String line : data) {
			String label = labelOf(line).trim();
			assertTrue(label.matches("\\d+\\.\\d{2,4}"), label);
			assertFalse(label.endsWith("00") && label.matches(".*\\.\\d{3,}"), "去掉多余尾零: " + label);
			if (label.equals("14.947")) sawTrimmed = true;
		}
		assertTrue(sawTrimmed, "14.9470 应显示为 14.947（至少 2 位、去掉多余尾零）");
	}

	@Test
	void normalRangeUsesTwoDecimals() {
		List<KlineBar> bars = List.of(bar("2026-12-26", "14.95", "15.25", "9.67", "10.0"));
		for (int rows = 4; rows <= 16; rows++) {
			List<String> lines = KlineChart.render(TITLE, bars, rows);
			List<BigDecimal> lv = levels(lines, rows);
			BigDecimal step = lv.get(0).subtract(lv.get(1));
			if (step.compareTo(new BigDecimal("0.1")) >= 0) {
				for (String line : graphLines(lines, rows)) {
					String label = labelOf(line).trim();
					assertTrue(label.matches("\\d+\\.\\d{2}"), "步长 >= 0.1 用 2 位小数: " + label);
				}
			}
		}
	}

	// ------------------------------------------------------------------ 数据修正

	@Test
	void invalidHighLowAreCorrectedToEncloseBody() {
		// high(12) 低于 max(open,close)=15，low(11) 高于 min(open,close)=10 → 修正为 high=15, low=10
		KlineBar bad = bar("2026-12-26", "10", "12", "11", "15");
		List<String> lines = KlineChart.render(TITLE, List.of(bad), 8);
		assertNoNull(lines);
		List<String> data = graphLines(lines, 8);
		List<Integer> wicks = wickRows(lines, 8, 0);
		assertTrue(wicks.isEmpty(), "修正后 high==实体顶、low==实体底，不应再有影线: " + wicks);
		assertTrue(bodyRows(lines, 8, 0) > 1);
		for (String line : data) {
			if (cellAt(line, 0) == '█') assertEquals(KlineChart.UP, colorAt(line, 0));
		}
		// 刻度覆盖修正后的 high/low
		List<BigDecimal> lv = levels(lines, 8);
		assertTrue(lv.get(0).compareTo(new BigDecimal("15")) >= 0);
		assertTrue(lv.get(7).compareTo(new BigDecimal("10")) <= 0);
	}

	@Test
	void highLowGapsAlwaysProduceWicksEvenWithCoarseTicks() {
		// 极小影线：high 只比实体顶高一点，low 只比实体底低一点
		KlineBar tiny = bar("2026-12-26", "10.00", "10.001", "9.999", "10.0005");
		List<String> lines = KlineChart.render(TITLE, List.of(tiny), 4);
		List<String> data = graphLines(lines, 4);
		int firstBody = -1;
		int lastBody = -1;
		for (int r = 0; r < data.size(); r++) {
			char c = cellAt(data.get(r), 0);
			if (c == '█') {
				if (firstBody < 0) firstBody = r;
				lastBody = r;
			}
		}
		assertTrue(firstBody > 0, "实体上方有影线行, firstBody=" + firstBody);
		assertEquals('│', cellAt(data.get(firstBody - 1), 0));
		assertEquals(KlineChart.WICK, colorAt(data.get(firstBody - 1), 0));
		assertTrue(lastBody < 3, "实体下方有影线行, lastBody=" + lastBody);
		assertEquals('│', cellAt(data.get(lastBody + 1), 0));
		assertEquals(KlineChart.WICK, colorAt(data.get(lastBody + 1), 0));
	}

	// ------------------------------------------------------------------ 空输入 / sparkline

	@Test
	void emptyAndNullBarsKeepOldPlaceholder() {
		List<String> nullBars = KlineChart.render(TITLE, null, 8);
		assertEquals(1, nullBars.size());
		assertEquals(TITLE + " §7暂无 K 线数据", nullBars.get(0));
		List<String> empty = KlineChart.render(TITLE, List.of(), 8);
		assertEquals(1, empty.size());
		assertEquals(TITLE + " §7暂无 K 线数据", empty.get(0));
		assertNoNull(empty);
	}

	@Test
	void barsWithoutPositivePriceKeepOldPlaceholder() {
		KlineBar zero = new KlineBar(2026, BigDecimal.ZERO);
		zero.high = BigDecimal.ZERO;
		zero.low = BigDecimal.ZERO;
		zero.close = BigDecimal.ZERO;
		KlineBar nulls = new KlineBar();
		nulls.epochDay = 2026;
		nulls.open = null;
		nulls.high = null;
		nulls.low = null;
		nulls.close = null;
		List<List<KlineBar>> cases = List.of(List.of(zero), List.of(nulls), Arrays.asList(null, zero));
		for (List<KlineBar> input : cases) {
			List<String> lines = KlineChart.render(TITLE, input, 8);
			assertEquals(1, lines.size());
			assertEquals(TITLE + " §7暂无有效价格", lines.get(0));
			assertNoNull(lines);
		}
	}

	@Test
	void sparklineUnchanged() {
		assertEquals("§8—", KlineChart.sparkline(null));
		assertEquals("§8—", KlineChart.sparkline(List.of()));
		assertEquals("§8—", KlineChart.sparkline(Arrays.asList((BigDecimal) null, null)));
		assertEquals("▁▅█", KlineChart.sparkline(List.of(new BigDecimal("10"), new BigDecimal("11"), new BigDecimal("12"))));
		assertEquals("▁█▅", KlineChart.sparkline(List.of(new BigDecimal("10"), new BigDecimal("12"), new BigDecimal("11"))));
		// 平盘沿用旧实现的中位块（blocks[4] = ▅），行为不回归
		assertEquals("▅▅▅", KlineChart.sparkline(List.of(new BigDecimal("10"), new BigDecimal("10"), new BigDecimal("10"))));
		assertEquals("▁█", KlineChart.sparkline(Arrays.asList(new BigDecimal("10"), null, new BigDecimal("12"))));
	}
}
