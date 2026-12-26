package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 20 分钟等间隔采样统计：每间隔平均、折合每小时、方差/变异系数和告警只提醒不阻止。 */
class IntervalStatisticsTest {
	private static Map<String, Long> map(Object... kv) {
		Map<String, Long> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], ((Number) kv[i + 1]).longValue());
		return m;
	}

	@Test
	void threeTwentyMinuteSamplesGiveIntervalAndHourlyMeans() {
		// 初始 100；第 20/40/60 分钟累计 110/120/130 -> 每间隔 +10，折合每小时 +30
		List<Map<String, Long>> samples = List.of(map("diamond", 110), map("diamond", 120), map("diamond", 130));
		IntervalStatistics.Analysis a = IntervalStatistics.analyze(map("diamond", 100), samples, new BigDecimal("0.35"), 20);
		assertEquals(0, new BigDecimal("10").compareTo(a.intervalMean().get("diamond")));
		assertEquals(0, new BigDecimal("30").compareTo(a.meanPerHour().get("diamond")));
		assertEquals(0, BigDecimal.ZERO.compareTo(a.variance().get("diamond")));
		assertEquals(List.of(10L, 10L, 10L), a.series().get("diamond"));
		assertFalse(a.flagged());
	}

	@Test
	void fluctuatingTwentyMinuteDeltasAreAveragedPerHourAndFlaggedAdvisoryOnly() {
		// 每间隔净增量 10、50、0 => 每间隔平均 20，折合每小时 60；总体方差 = ((10-20)^2+(50-20)^2+(0-20)^2)/3 = 466.67，CV≈1.08 > 0.35
		List<Map<String, Long>> samples = List.of(map("diamond", 10), map("diamond", 60), map("diamond", 60));
		IntervalStatistics.Analysis a = IntervalStatistics.analyze(Map.of(), samples, new BigDecimal("0.35"), 20);
		assertEquals(0, new BigDecimal("20").compareTo(a.intervalMean().get("diamond")));
		assertEquals(0, new BigDecimal("60").compareTo(a.meanPerHour().get("diamond")));
		assertTrue(new BigDecimal("466.66").compareTo(a.variance().get("diamond")) <= 0);
		assertTrue(new BigDecimal("1.0").compareTo(a.coefficientOfVariation().get("diamond")) <= 0);
		assertEquals(List.of(10L, 50L, 0L), a.series().get("diamond"));
		assertTrue(a.flagged());
		assertTrue(a.reason().contains("diamond"));
		assertTrue(a.reason().contains("20"));
	}

	@Test
	void oneOrTwoSamplesBehaveConsistentlyAndOnlyFlaggedWithAtLeastTwo() {
		IntervalStatistics.Analysis one = IntervalStatistics.analyze(Map.of(), List.of(map("diamond", 50)), new BigDecimal("0.01"), 20);
		assertFalse(one.flagged(), "一个样本不能判断方差");
		assertEquals(0, new BigDecimal("150").compareTo(one.meanPerHour().get("diamond")));
		IntervalStatistics.Analysis two = IntervalStatistics.analyze(Map.of(), List.of(map("diamond", 0), map("diamond", 100)), new BigDecimal("0.01"), 20);
		assertEquals(0, new BigDecimal("50").compareTo(two.intervalMean().get("diamond")));
		assertEquals(0, new BigDecimal("150").compareTo(two.meanPerHour().get("diamond")));
		assertTrue(two.flagged());
	}

	@Test
	void inputOnlyItemsDoNotTriggerOutputFluctuationFlag() {
		List<Map<String, Long>> samples = List.of(map("diamond", 10, "iron_ingot", 0), map("diamond", 20, "iron_ingot", 0), map("diamond", 30, "iron_ingot", 0));
		IntervalStatistics.Analysis a = IntervalStatistics.analyze(map("iron_ingot", 30), samples, new BigDecimal("0.35"), 20);
		assertTrue(a.intervalMean().containsKey("diamond"));
		assertFalse(a.intervalMean().containsKey("iron_ingot"), "纯消耗物品不参与产出方差");
		assertFalse(a.flagged());
		assertEquals(List.of(-30L, 0L, 0L), a.series().get("iron_ingot"));
	}

	@Test
	void twentyMinuteNetRatesConvertExactlyToPerHourWithoutRounding() {
		// 每 20 分钟净产出 1 个 -> 精确 3 个/小时；输入 2 个/20 分钟 -> 6 个/小时
		VerificationLedger.HourlyRates rates = VerificationLedger.perHourFromMinutes(map("diamond", 1, "coal", -2), 20);
		assertEquals(new Rate(3, 1), rates.outputs().get("diamond"));
		assertEquals(new Rate(6, 1), rates.inputs().get("coal"));
		// 每 20 分钟净产出 1 个的分数情形：3 个/60 分钟 = 1 个/20 分钟，同样 3 个/小时
		assertEquals(new Rate(3, 1), VerificationLedger.perHourFromMinutes(map("diamond", 3), 60).outputs().get("diamond"));
		assertTrue(VerificationLedger.perHourFromMinutes(map("x", 1), 20).outputs().get("x").equals(new Rate(3, 1)));
		// 非 60 整除：30 分钟净产出 5 -> 10 个/小时
		assertEquals(new Rate(10, 1), VerificationLedger.perHourFromMinutes(map("x", 5), 30).outputs().get("x"));
		assertEquals(new Rate(1, 2), VerificationLedger.perHourFromMinutes(map("x", 1), 120).outputs().get("x"));
		assertThrows(IllegalArgumentException.class, () -> VerificationLedger.perHourFromMinutes(map("x", 1), 0));
	}
}
