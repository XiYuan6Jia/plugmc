package com.xiyuan.plugmc.stocks.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KlineDigest 纯 Java 测试：不依赖 Bukkit 服务，只用 core 类型 + JDK + JUnit 5。
 * 覆盖价格格式、逐日价格表、涨跌幅基准与颜色、null/空容错、以及不修改入参。
 */
class KlineDigestTest {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

	/** 去掉旧版 § 色码并去掉行首占位空格，便于断言可见文本。 */
	private static String strip(String text) {
		return text.replaceAll("§.", "").trim();
	}

	/** 构造一根完整的日 K 线，日期按 2026-12-{day}（epochDay 本身就是 Asia/Shanghai 自然日）。 */
	private static KlineBar bar(int day, String open, String high, String low, String close, long volume, String revenue) {
		KlineBar b = new KlineBar();
		b.epochDay = LocalDate.of(2026, 12, day).toEpochDay();
		b.open = open == null ? null : new BigDecimal(open);
		b.high = high == null ? null : new BigDecimal(high);
		b.low = low == null ? null : new BigDecimal(low);
		b.close = close == null ? null : new BigDecimal(close);
		b.volumeShares = volume;
		b.volumeValue = BigDecimal.ZERO;
		b.revenue = revenue == null ? null : new BigDecimal(revenue);
		return b;
	}

	/** 简单从 open 到 close 的一根 bar（high=max, low=min）。 */
	private static KlineBar simple(int day, String open, String close, long volume) {
		BigDecimal o = new BigDecimal(open);
		BigDecimal c = new BigDecimal(close);
		return bar(day, open, o.max(c).toPlainString(), o.min(c).toPlainString(), close, volume, "0");
	}

	/**
	 * 复刻截图场景的 8 天 FARM 数据：7 根微跌（10.00 缓慢跌到 9.97），
	 * 最后一天（2026-12-26）开 9.97、高/收 14.9475、低 9.965、量 100、营收 0。
	 */
	private static List<KlineBar> farmEightDays() {
		List<KlineBar> bars = new ArrayList<>();
		bars.add(simple(19, "10.00", "9.996", 10));
		bars.add(simple(20, "9.996", "9.992", 20));
		bars.add(simple(21, "9.992", "9.988", 30));
		bars.add(simple(22, "9.988", "9.984", 40));
		bars.add(simple(23, "9.984", "9.980", 50));
		bars.add(simple(24, "9.980", "9.976", 60));
		bars.add(simple(25, "9.976", "9.970", 70));
		bars.add(bar(26, "9.97", "14.9475", "9.965", "14.9475", 100, "0"));
		return bars;
	}

	@Test
	void priceKeepsUpToFourDecimalsAndAtLeastTwo() {
		assertEquals("10.00", KlineDigest.price(new BigDecimal("10.0")));
		assertEquals("9.995", KlineDigest.price(new BigDecimal("9.995")));
		assertEquals("14.9475", KlineDigest.price(new BigDecimal("14.9475")));
		assertEquals("9.97", KlineDigest.price(new BigDecimal("9.97")));
		assertEquals("9.965", KlineDigest.price(new BigDecimal("9.965")));
		assertEquals("10.00", KlineDigest.price(new BigDecimal("10")));
		assertEquals("14.90", KlineDigest.price(new BigDecimal("14.9")));
	}

	@Test
	void priceHandlesZeroNullAndHalfUpRounding() {
		assertEquals("0.00", KlineDigest.price(BigDecimal.ZERO));
		assertEquals("0.00", KlineDigest.price(null));
		assertEquals("0.00", KlineDigest.price(new BigDecimal("0.0000")));
		// 第 5 位小数按 HALF_UP 进位
		assertEquals("9.995", KlineDigest.price(new BigDecimal("9.99495")));
		assertEquals("9.996", KlineDigest.price(new BigDecimal("9.996")));
		assertEquals("1.00", KlineDigest.price(new BigDecimal("0.99999")));
		assertEquals("0.00", KlineDigest.price(new BigDecimal("0.00004")));
	}

	@Test
	void priceNeverUsesScientificNotation() {
		assertEquals("12345678.90", KlineDigest.price(new BigDecimal("12345678.9000")));
		assertEquals("10000000000.00", KlineDigest.price(new BigDecimal("1E+10")));
		assertEquals("123456789012345678901234567890.00", KlineDigest.price(new BigDecimal("123456789012345678901234567890")));
		assertEquals("123456.7891", KlineDigest.price(new BigDecimal("123456.78905")));
		assertEquals("0.00", KlineDigest.price(new BigDecimal("1E-9")));
		for (String v : List.of("12345678.90", "10000000000.00", "123456789012345678901234567890.00", "0.0001")) {
			String s = KlineDigest.price(new BigDecimal(v));
			assertFalse(s.contains("E") || s.contains("e"), s);
		}
		assertEquals("0.0001", KlineDigest.price(new BigDecimal("0.0001")));
	}

	@Test
	void tableFormatsEightFarmDaysOldToNewWithExactLastRow() {
		List<KlineBar> bars = farmEightDays();
		List<String> lines = KlineDigest.table(bars);
		assertEquals(8, lines.size());

		// 最后一根：14.9475 相对前收 9.97：(14.9475-9.97)*100/9.97 = 49.924774... -> HALF_UP -> +49.92%
		String expectedLast = "§7 12-26 §f开§e9.97 §f高§e14.9475 §f低§e9.965 §f收§e14.9475 §c+49.92% §8量100 §7营0.00";
		assertEquals(expectedLast, lines.get(7));
		assertTrue(strip(lines.get(7)).contains("12-26 开9.97 高14.9475 低9.965 收14.9475 +49.92% 量100 营0.00"), strip(lines.get(7)));

		// 首行（旧→新）与日期：2026-12-19 .. 2026-12-26
		assertEquals("§7 12-19 §f开§e10.00 §f高§e10.00 §f低§e9.996 §f收§e9.996 §a-0.04% §8量10 §7营0.00", lines.get(0));
		assertTrue(strip(lines.get(0)).startsWith("12-19 开10.00 高10.00 低9.996 收9.996 -0.04% 量10 营0.00"));
		for (int i = 0; i < 8; i++) {
			String line = lines.get(i);
			int day = 19 + i;
			assertTrue(strip(line).startsWith(String.format("%02d-%02d ", 12, day)), line + " 应以日期开头");
			assertTrue(line.startsWith("§7 "), line + " 行首应为 §7 + 空格");
			assertFalse(line.contains("&"), "统一用 § 而不是 &: " + line);
			assertFalse(strip(line).contains("null"), line);
			assertFalse(strip(line).contains("E"), "不应出现科学计数法: " + line);
		}

		// 7 根微跌均为绿 §a，且带 - 号；最后一天为正涨红 §c
		for (int i = 0; i < 7; i++) {
			String line = lines.get(i);
			assertTrue(line.contains(" §a-0."), line);
			assertFalse(line.contains("§c"), line);
		}
		assertTrue(lines.get(7).contains(" §c+49.92% "), lines.get(7));
		// 独立按公式核算：(14.9475-9.97)*100/9.97 = 49.924774... -> HALF_UP 2 位 -> 49.92
		BigDecimal expectedPct = new BigDecimal("14.9475").subtract(new BigDecimal("9.97"))
			.multiply(BigDecimal.valueOf(100)).divide(new BigDecimal("9.97"), 2, RoundingMode.HALF_UP);
		assertEquals(new BigDecimal("49.92"), expectedPct);
	}

	@Test
	void percentUsesPreviousCloseAndFirstBarUsesOpen() {
		List<KlineBar> bars = farmEightDays();
		// 第一根用 close/open-1：(9.996-10.00)/10.00*100 = -0.04
		assertEquals(new BigDecimal("-0.04"), KlineDigest.changePercent(bars, 0));
		// 第二根相对第一根收盘：(9.992-9.996)/9.996*100 = -0.040016... -> -0.04
		assertEquals(new BigDecimal("-0.04"), KlineDigest.changePercent(bars, 1));
		// 第七根相对第六根收盘：(9.970-9.976)/9.976*100 = -0.060144... -> -0.06
		assertEquals(new BigDecimal("-0.06"), KlineDigest.changePercent(bars, 6));
		// 最后一根相对前收 9.97：(14.9475-9.97)/9.97*100 = 49.924774... -> +49.92
		assertEquals(new BigDecimal("49.92"), KlineDigest.changePercent(bars, 7));
		// 越界与 null 列表安全
		assertEquals(new BigDecimal("0.00"), KlineDigest.changePercent(bars, -1));
		assertEquals(new BigDecimal("0.00"), KlineDigest.changePercent(bars, 8));
		assertEquals(new BigDecimal("0.00"), KlineDigest.changePercent(null, 0));
	}

	@Test
	void firstBarUsesOpenAndPlainRiseIsRed() {
		// 开 4.00 收 5.00：+25.00%，首根用 open 作基准，正红
		KlineBar only = bar(26, "4.00", "5.20", "3.90", "5.00", 8, "12.345");
		List<String> lines = KlineDigest.table(List.of(only));
		assertEquals(List.of("§7 12-26 §f开§e4.00 §f高§e5.20 §f低§e3.90 §f收§e5.00 §c+25.00% §8量8 §7营12.35"), lines);
		assertTrue(lines.get(0).contains("§c+25.00%"));
	}

	@Test
	void negativeAndPositiveUseRightColorsAndSigns() {
		// 10.00 -> 9.00：-10.00% 绿 §a；随后 9.00 -> 9.90：+10.00% 红 §c
		List<KlineBar> bars = List.of(
			simple(24, "10.00", "9.00", 5),
			simple(25, "9.00", "9.90", 6));
		List<String> lines = KlineDigest.table(bars);
		assertTrue(lines.get(0).contains(" §a-10.00% "), lines.get(0));
		assertTrue(lines.get(0).contains(" §8量5 §7营0.00"), lines.get(0));
		assertTrue(lines.get(1).contains(" §c+10.00% "), lines.get(1));
		assertTrue(strip(lines.get(0)).startsWith("12-24 开10.00 高10.00 低9.00 收9.00 -10.00% "), strip(lines.get(0)));
		assertTrue(strip(lines.get(1)).startsWith("12-25 开9.00 高9.90 低9.00 收9.90 +10.00% "), strip(lines.get(1)));
	}

	@Test
	void zeroChangeIsYellowWithUnsignedZero() {
		// 第二根相对前收持平：黄色 §e + "0.00%"（无 + / -）
		List<KlineBar> bars = List.of(
			bar(25, "10.00", "10.50", "9.80", "10.00", 5, "0"),
			bar(26, "10.00", "10.20", "9.90", "10.00", 7, "0"));
		List<String> lines = KlineDigest.table(bars);
		assertEquals("§7 12-25 §f开§e10.00 §f高§e10.50 §f低§e9.80 §f收§e10.00 §e0.00% §8量5 §7营0.00", lines.get(0));
		assertEquals("§7 12-26 §f开§e10.00 §f高§e10.20 §f低§e9.90 §f收§e10.00 §e0.00% §8量7 §7营0.00", lines.get(1));
		assertFalse(lines.get(1).contains("§c") || lines.get(1).contains("§a"), lines.get(1));
		assertFalse(lines.get(1).contains("+0.00%"), lines.get(1));
		assertFalse(lines.get(1).contains("-0.00%"), lines.get(1));
		assertTrue(strip(lines.get(1)).contains("收10.00 0.00% 量7 营0.00"), strip(lines.get(1)));
	}

	@Test
	void zeroOrInvalidBaseYieldsZeroNotInfinityOrNaN() {
		// 第一根 open=0：不能除零 -> 黄色 0.00%
		KlineBar zeroOpen = bar(25, "0", "0", "0", "0", 0, null);
		List<String> lines = KlineDigest.table(List.of(zeroOpen));
		assertEquals(1, lines.size());
		assertTrue(lines.get(0).contains(" §e0.00% "), lines.get(0));
		assertFalse(lines.get(0).contains("Infinity") || lines.get(0).contains("NaN"), lines.get(0));
		assertEquals("0.00", KlineDigest.price(zeroOpen.open));

		// 前收为 0：第二根也不能除零 -> 黄色 0.00%
		KlineBar zeroPrevClose = bar(24, "0", "0", "0", "0", 0, "0");
		KlineBar next = bar(25, "5.00", "6.00", "4.00", "5.50", 3, "0");
		List<String> lines2 = KlineDigest.table(List.of(zeroPrevClose, next));
		assertTrue(lines2.get(0).contains(" §e0.00% "), lines2.get(0));
		assertTrue(lines2.get(1).contains(" §e0.00% "), lines2.get(1));
	}

	@Test
	void zeroChangeFirstBarWithNonZeroOpenAndClose() {
		// 首根 open == close：对 open 的涨跌为 0.00%，黄 §e
		KlineBar flat = bar(26, "8.00", "8.40", "7.90", "8.00", 9, "0");
		String line = KlineDigest.table(List.of(flat)).get(0);
		assertTrue(line.contains(" §e0.00% "), line);
		assertFalse(line.contains("§c") || line.contains("§a"), line);
	}

	@Test
	void nullAndEmptyInputsReturnEmptyList() {
		assertNotNull(KlineDigest.table(null));
		assertTrue(KlineDigest.table(null).isEmpty());
		assertTrue(KlineDigest.table(List.of()).isEmpty());
		assertTrue(KlineDigest.table(new ArrayList<>()).isEmpty());
		// 全 null 元素的列表：全部跳过，不抛异常，返回空
		assertTrue(KlineDigest.table(Arrays.asList(null, null)).isEmpty());
	}

	@Test
	void nullBarsAreSkippedAndDoNotPollutePreviousClose() {
		List<KlineBar> bars = new ArrayList<>();
		bars.add(null);
		bars.add(simple(24, "10.00", "10.00", 1));
		bars.add(null);
		bars.add(simple(25, "10.00", "9.50", 2));
		bars.add(null);
		bars.add(bar(26, "9.50", "9.50", "9.50", "9.50", 3, null));
		List<String> lines = KlineDigest.table(bars);
		assertEquals(3, lines.size());
		assertTrue(strip(lines.get(0)).startsWith("12-24 "), strip(lines.get(0)));
		assertTrue(strip(lines.get(1)).startsWith("12-25 "), strip(lines.get(1)));
		assertTrue(strip(lines.get(2)).startsWith("12-26 "), strip(lines.get(2)));
		// 第一根有效 bar 相对 open 持平：黄
		assertTrue(lines.get(0).contains(" §e0.00% "), lines.get(0));
		// 12-25 相对 12-24 收盘：-5.00% 绿
		assertTrue(lines.get(1).contains(" §a-5.00% "), lines.get(1));
		// 12-26 相对 12-25 收盘（中间的 null 被跳过）：持平黄
		assertTrue(lines.get(2).contains(" §e0.00% "), lines.get(2));
		assertTrue(lines.get(2).contains("§8量3 §7营0.00"), lines.get(2));
	}

	@Test
	void nullFieldsAndNullRevenueAreTolerated() {
		KlineBar empty = new KlineBar();
		empty.epochDay = 0; // 1970-01-01
		empty.open = null;
		empty.high = null;
		empty.low = null;
		empty.close = null;
		empty.revenue = null;
		List<String> lines = KlineDigest.table(List.of(empty));
		assertEquals(List.of("§7 01-01 §f开§e0.00 §f高§e0.00 §f低§e0.00 §f收§e0.00 §e0.00% §8量0 §7营0.00"), lines);
	}

	@Test
	void revenueUsesMoneyFixed2HalfUp() {
		List<KlineBar> bars = List.of(
			bar(25, "10.00", "10.00", "10.00", "10.00", 1, "1.005"),
			bar(26, "10.00", "10.00", "10.00", "10.00", 2, null),
			bar(27, "10.00", "10.00", "10.00", "10.00", 3, "1234.5"));
		List<String> lines = KlineDigest.table(bars);
		assertTrue(lines.get(0).endsWith(" §8量1 §7营1.01"), lines.get(0));
		assertTrue(lines.get(1).endsWith(" §8量2 §7营0.00"), lines.get(1));
		assertTrue(lines.get(2).endsWith(" §8量3 §7营1234.50"), lines.get(2));
	}

	@Test
	void tableDoesNotMutateInputBarsOrListOrder() {
		List<KlineBar> bars = farmEightDays();
		int sizeBefore = bars.size();
		List<KlineBar> orderBefore = new ArrayList<>(bars);
		KlineBar[] identityBefore = bars.toArray(new KlineBar[0]);
		String[] openBefore = new String[sizeBefore];
		String[] highBefore = new String[sizeBefore];
		String[] lowBefore = new String[sizeBefore];
		String[] closeBefore = new String[sizeBefore];
		String[] revenueBefore = new String[sizeBefore];
		long[] volumeBefore = new long[sizeBefore];
		long[] epochBefore = new long[sizeBefore];
		for (int i = 0; i < sizeBefore; i++) {
			KlineBar b = bars.get(i);
			epochBefore[i] = b.epochDay;
			openBefore[i] = b.open.toPlainString();
			highBefore[i] = b.high.toPlainString();
			lowBefore[i] = b.low.toPlainString();
			closeBefore[i] = b.close.toPlainString();
			volumeBefore[i] = b.volumeShares;
			revenueBefore[i] = b.revenue.toPlainString();
		}

		KlineDigest.table(bars);

		assertEquals(sizeBefore, bars.size());
		for (int i = 0; i < sizeBefore; i++) {
			KlineBar b = bars.get(i);
			assertSame(orderBefore.get(i), b);
			assertSame(identityBefore[i], b);
			assertEquals(epochBefore[i], b.epochDay);
			assertEquals(openBefore[i], b.open.toPlainString());
			assertEquals(highBefore[i], b.high.toPlainString());
			assertEquals(lowBefore[i], b.low.toPlainString());
			assertEquals(closeBefore[i], b.close.toPlainString());
			assertEquals(volumeBefore[i], b.volumeShares);
			assertEquals(revenueBefore[i], b.revenue.toPlainString());
		}
		// 重复调用结果稳定
		assertEquals(KlineDigest.table(bars), KlineDigest.table(bars));
		// 不可变列表也可用
		assertEquals(8, KlineDigest.table(List.copyOf(bars)).size());
	}

	@Test
	void epochDayFromShanghaiNoonRendersDecember26() {
		long noon = ZonedDateTime.of(2026, 12, 26, 12, 0, 0, 0, ZONE).toInstant().toEpochMilli();
		long epochDay = MarketEngine.epochDay(noon);
		assertEquals(LocalDate.of(2026, 12, 26).toEpochDay(), epochDay);
		KlineBar b = new KlineBar(epochDay, new BigDecimal("9.97"));
		b.high = new BigDecimal("14.9475");
		b.low = new BigDecimal("9.965");
		b.close = new BigDecimal("14.9475");
		b.volumeShares = 100;
		b.revenue = BigDecimal.ZERO;
		List<String> lines = KlineDigest.table(List.of(b));
		assertEquals(1, lines.size());
		assertTrue(strip(lines.get(0)).startsWith("12-26 开9.97 高14.9475 低9.965 收14.9475 "), strip(lines.get(0)));
	}
}
