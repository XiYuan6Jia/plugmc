package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 30 分钟总窗口 / 每 10 分钟采样：3 个间隔 × 3 个样本；速率按整个窗口折合每小时，不能把 10 分钟增量当每小时产量。 */
class ThirtyTenVerificationTest {
	private static Map<String, Long> map(Object... kv) {
		Map<String, Long> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], ((Number) kv[i + 1]).longValue());
		return m;
	}

	@Test
	void thirtyMinuteWindowTotalNetChangeConvertsToHourlyRate() {
		// 初始 100；+10/20/30 分钟累计 130/160/190 → 每 10 分钟 +30，3 个间隔合计 +90 / 30 分钟 = 180 个/小时。
		List<Map<String, Long>> samples = List.of(map("white_carpet", 130), map("white_carpet", 160), map("white_carpet", 190));
		Map<String, Long> initial = map("white_carpet", 100);
		VerificationSchedule schedule = VerificationSchedule.defaults();
		Map<String, Long> total = new LinkedHashMap<>();
		Map<String, Long> previous = initial;
		for (Map<String, Long> sample : samples) {
			Map<String, Long> delta = HourlyStatistics.delta(previous, sample);
			total.merge("white_carpet", delta.getOrDefault("white_carpet", 0L), Long::sum);
			previous = sample;
		}
		assertEquals(90L, total.get("white_carpet"));
		VerificationLedger.HourlyRates rates = VerificationLedger.perHourFromMinutes(total, schedule.totalMinutes());
		assertEquals(new Rate(180, 1), rates.outputs().get("white_carpet"), "总净增 90 / 30 分钟 = 180 每小时");
		assertTrue(rates.inputs().isEmpty());
		IntervalStatistics.Analysis stat = IntervalStatistics.analyze(initial, samples, new BigDecimal("0.35"), schedule.intervalMinutes());
		assertEquals(List.of(30L, 30L, 30L), stat.series().get("white_carpet"), "3 个 10 分钟间隔净增量");
		assertEquals(0, new BigDecimal("30").compareTo(stat.intervalMean().get("white_carpet")), "间隔均值单位是每 10 分钟");
		assertEquals(0, new BigDecimal("180").compareTo(stat.meanPerHour().get("white_carpet")), "折合每小时 = 30 × 60 / 10");
		assertFalse(stat.flagged());
	}

	@Test
	void tenMinuteDeltaThreeHundredDoesNotBecomeThreeHundredPerHour() {
		// 每 10 分钟净增 30 → 不是 30/小时，而是 180/小时；每 10 分钟净增 1 → 6/小时。
		assertEquals(new Rate(180, 1), VerificationLedger.perHourFromMinutes(map("x", 30), 10).outputs().get("x"));
		assertEquals(new Rate(6, 1), VerificationLedger.perHourFromMinutes(map("x", 1), 10).outputs().get("x"));
		assertEquals(new Rate(180, 1), VerificationLedger.perHourFromMinutes(map("x", 90), 30).outputs().get("x"));
		assertEquals(new Rate(60, 1), VerificationLedger.perHourFromMinutes(map("x", 30), 30).outputs().get("x"));
		assertEquals(new Rate(90, 1), VerificationLedger.perHourFromMinutes(map("x", 45), 30).outputs().get("x"));
	}

	@Test
	void inputsAndOutputsBothUseWholeWindowAndFractionalRatesStayExact() {
		// 30 分钟：铁锭净耗 45（-45），金锭净产 15 → 输入 90/小时，产出 30/小时。
		VerificationLedger.HourlyRates rates = VerificationLedger.perHourFromMinutes(map("iron", -45, "gold", 15), 30);
		assertEquals(new Rate(90, 1), rates.inputs().get("iron"));
		assertEquals(new Rate(30, 1), rates.outputs().get("gold"));
		// 30 分钟净产 5 → 10/小时；30 分钟净产 1 → 2/小时；30 分钟净耗 1 → 2/小时输入。
		assertEquals(new Rate(10, 1), VerificationLedger.perHourFromMinutes(map("a", 5), 30).outputs().get("a"));
		assertEquals(new Rate(2, 1), VerificationLedger.perHourFromMinutes(map("a", 1), 30).outputs().get("a"));
		assertEquals(new Rate(2, 1), VerificationLedger.perHourFromMinutes(map("a", -1), 30).inputs().get("a"));
		// 30 分钟净产 7 → 14/小时；不是 7 → 7/小时。
		assertEquals(new Rate(14, 1), VerificationLedger.perHourFromMinutes(map("a", 7), 30).outputs().get("a"));
	}

	@Test
	void intervalStatisticsAtTenMinutesScaleMeanPerHourBySix() {
		// 初始 0；+10/20/30 分钟累计 5/15/30 → 间隔增量 5/10/15：均值 10/间隔，折合每小时 60。
		List<Map<String, Long>> samples = List.of(map("coal", 5), map("coal", 15), map("coal", 30));
		IntervalStatistics.Analysis a = IntervalStatistics.analyze(Map.of(), samples, new BigDecimal("0.35"), 10);
		assertEquals(List.of(5L, 10L, 15L), a.series().get("coal"));
		assertEquals(0, new BigDecimal("10").compareTo(a.intervalMean().get("coal")));
		assertEquals(0, new BigDecimal("60").compareTo(a.meanPerHour().get("coal")));
		// 总体方差 = ((5-10)^2+(10-10)^2+(15-10)^2)/3 = 50/3 ≈ 16.666...
		assertTrue(new BigDecimal("16.666").compareTo(a.variance().get("coal")) <= 0, "方差应约等于 50/3: " + a.variance().get("coal"));
		assertTrue(new BigDecimal("16.667").compareTo(a.variance().get("coal")) >= 0, "方差应约等于 50/3: " + a.variance().get("coal"));
		// 标准差 ≈ 4.0825；CV ≈ 0.40825 > 0.35 → 告警，但只是建议人工审核。
		assertTrue(a.flagged());
		assertTrue(a.reason().contains("10"), "告警文案应写明 10 分钟间隔：" + a.reason());
	}

	@Test
	void threeSamplesAreRequiredForThirtyTenWindow() {
		VerificationSchedule s = VerificationSchedule.defaults();
		assertEquals(3, s.sampleCount(), "30 / 10 = 3 个间隔和 3 个样本");
		assertEquals(1_800_000L, s.totalMillis());
		assertEquals(600_000L, s.intervalMillis());
		VerificationSchedule.Progress beforeLast = s.progress(0, 1_799_999L, 3);
		assertFalse(beforeLast.complete(), "不到 30 分钟不结案");
		assertEquals(1L, beforeLast.remainingMillis(), "差一毫秒仍剩余 1 毫秒");
		assertEquals(0L, s.progress(0, 1_800_000L, 2).remainingMillis());
		assertTrue(s.progress(0, 1_800_000L, 3).complete());
		assertFalse(s.progress(0, 1_800_000L, 2).complete(), "只有 2 个样本不结案");
	}
}