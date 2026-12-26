package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 逐小时差分、平均与方差/变异系数告警纯 Java 测试。 */
class HourlyStatisticsTest {
	private static Map<String, Long> map(Object... kv) {
		Map<String, Long> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], ((Number) kv[i + 1]).longValue());
		return m;
	}

	@Test
	void deltaBetweenCumulativeHourlySnapshots() {
		Map<String, Long> d = HourlyStatistics.delta(map("diamond", 10, "iron_ingot", 2), map("diamond", 15, "quartz", 3));
		assertEquals(5L, d.get("diamond"));
		assertEquals(-2L, d.get("iron_ingot"));
		assertEquals(3L, d.get("quartz"));
	}

	@Test
	void threeStableHoursMeanIsExactAverageAndNotFlagged() {
		List<Map<String, Long>> samples = List.of(map("diamond", 10), map("diamond", 20), map("diamond", 30));
		HourlyStatistics.Analysis a = HourlyStatistics.analyze(Map.of(), samples, new BigDecimal("0.20"));
		assertEquals(0, new BigDecimal("10").compareTo(a.meanPerHour().get("diamond")));
		assertEquals(0, BigDecimal.ZERO.compareTo(a.variance().get("diamond")));
		assertFalse(a.flagged());
	}

	@Test
	void varyingHourlyDeltasAreAveragedAndFlaggedOnlyNotBlocked() {
		// 逐小时增量 5, 25, 0 => 平均 10，方差（/3）= (25+225+100)/3=116.666..., 变异系数=1.079...>0.35
		List<Map<String, Long>> samples = List.of(map("diamond", 5), map("diamond", 30), map("diamond", 30));
		HourlyStatistics.Analysis a = HourlyStatistics.analyze(Map.of(), samples, new BigDecimal("0.35"));
		assertEquals(0, new BigDecimal("10").compareTo(a.meanPerHour().get("diamond")));
		assertTrue(new BigDecimal("116.66").compareTo(a.variance().get("diamond")) <= 0);
		assertTrue(new BigDecimal("1.0").compareTo(a.coefficientOfVariation().get("diamond")) <= 0);
		assertTrue(a.flagged());
		assertTrue(a.reason().contains("diamond"));
	}

	@Test
	void oneSampleCannotJudgeVariance() {
		HourlyStatistics.Analysis a = HourlyStatistics.analyze(Map.of(), List.of(map("diamond", 50)), new BigDecimal("0.01"));
		assertFalse(a.flagged());
	}

	@Test
	void initialStockIsSubtractedFromFirstHour() {
		// 初始 100，三小时累计 110/120/130 => 每小时增量都 10，不能把初始 100 当产出或导致波动
		List<Map<String, Long>> samples = List.of(map("diamond", 110), map("diamond", 120), map("diamond", 130));
		HourlyStatistics.Analysis a = HourlyStatistics.analyze(map("diamond", 100), samples, new BigDecimal("0.10"));
		assertEquals(0, new BigDecimal("10").compareTo(a.meanPerHour().get("diamond")));
		assertFalse(a.flagged());
	}

	@Test
	void onlyItemsWithPositiveOutputParticipateInVarianceFlag() {
		// iron 纯消耗不作为产量波动告警
		List<Map<String, Long>> samples = List.of(map("diamond", 10, "iron_ingot", 0), map("diamond", 20, "iron_ingot", 0), map("diamond", 30, "iron_ingot", 0));
		HourlyStatistics.Analysis a = HourlyStatistics.analyze(map("iron_ingot", 30), samples, new BigDecimal("0.35"));
		assertTrue(a.meanPerHour().containsKey("diamond"));
		assertFalse(a.flagged());
	}
}
