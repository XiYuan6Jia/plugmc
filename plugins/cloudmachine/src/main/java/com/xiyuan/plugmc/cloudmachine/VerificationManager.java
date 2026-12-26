package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.IntervalStatistics;
import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.core.VerificationLedger;
import com.xiyuan.plugmc.cloudmachine.core.VerificationSchedule;
import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
import com.xiyuan.plugmc.cloudmachine.model.Workshop;
import com.xiyuan.plugmc.cloudmachine.verify.WorkshopScanner;
import org.bukkit.World;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 验证阶段：按 {@link VerificationSchedule}（默认总时长 60 分钟、每 20 分钟一次）
 * 到点采集完整物品总量快照；相邻间隔差分得到每个采样间隔的净变化，
 * 按验证窗口折算每小时平均速率；每间隔方差过大（变异系数超阈值）只标记人工审核，不阻断上线。
 */
public final class VerificationManager {
	public record Report(boolean ready, Map<String, Rate> inputs, Map<String, Rate> outputs, String reason,
		boolean manualReviewRequired, String reviewReason, Map<String, BigDecimal> meanPerHour,
		Map<String, BigDecimal> variance, Map<String, BigDecimal> cv,
		Map<String, BigDecimal> intervalMean, Map<String, java.util.List<Long>> series) {
		public Report(boolean ready, Map<String, Rate> inputs, Map<String, Rate> outputs, String reason) {
			this(ready, inputs, outputs, reason, false, "", Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
		}
	}

	private VerificationManager() {}

	/** 只读扫描该采样点的工坊内部物品总量。 */
	public static Map<String, Long> takeHourlySnapshot(World world, WorkshopGeometry geometry) {
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, geometry);
		return new LinkedHashMap<>(scan.items());
	}

	/** 旧签名入口：默认排程（60 分钟 / 20 分钟）与默认阈值。 */
	public static Report compute(Workshop w, World world, WorkshopGeometry geometry, long nowServerClockMillis, int ignoredLegacyHours) {
		return compute(w, world, geometry, nowServerClockMillis, VerificationSchedule.defaults(), new BigDecimal("0.35"));
	}

	/**
	 * 在完整验证窗口结束后结算：只使用按排程采集的累计快照相邻差值。
	 * 最少样本数 = 总时长 / 采样间隔（默认 3 个），不用样本个数反推测量时长。
	 */
	public static Report compute(Workshop w, World world, WorkshopGeometry geometry, long nowServerClockMillis,
		VerificationSchedule schedule, BigDecimal maxCv) {
		if (geometry == null) return new Report(false, Map.of(), Map.of(), "工坊几何未配置");
		if (schedule == null) schedule = VerificationSchedule.defaults();
		if (w == null) return new Report(false, Map.of(), Map.of(), "工坊不存在");
		long elapsedMs = Math.max(0L, nowServerClockMillis - w.verificationStartClockMillis);
		if (elapsedMs < schedule.totalMillis()) {
			return new Report(false, Map.of(), Map.of(), "验证窗口未满 " + schedule.totalMinutes() + " 分钟");
		}
		if (w.hourlySnapshots == null) w.hourlySnapshots = new ArrayList<>();
		if (w.hourlySnapshots.size() < schedule.sampleCount()) {
			return new Report(false, Map.of(), Map.of(), "采样点样本不足：已有 " + w.hourlySnapshots.size() + " / " + schedule.sampleCount());
		}
		List<Map<String, Long>> samples = new ArrayList<>(w.hourlySnapshots.subList(0, schedule.sampleCount()));
		List<Map<String, Long>> deltas = new ArrayList<>();
		Map<String, Long> previous = w.initialItems == null ? Map.of() : w.initialItems;
		for (Map<String, Long> sample : samples) {
			deltas.add(com.xiyuan.plugmc.cloudmachine.core.HourlyStatistics.delta(previous, sample));
			previous = sample;
		}
		w.hourlyDeltas = new ArrayList<>(deltas);
		Map<String, Long> total = new LinkedHashMap<>();
		for (Map<String, Long> d : deltas) for (var e : d.entrySet()) total.merge(e.getKey(), e.getValue(), Long::sum);
		IntervalStatistics.Analysis stat = IntervalStatistics.analyze(w.initialItems == null ? Map.of() : w.initialItems,
			samples, maxCv, schedule.intervalMinutes());
		// 总净变化 ÷ 验证总小时数。总时长整除 60 分钟、间隔整除总时长；仍统一用分钟口径换算，允许未来配置 30/90 分钟。
		VerificationLedger.HourlyRates rates = VerificationLedger.perHourFromMinutes(total, schedule.totalMinutes());
		w.measuredNet = new LinkedHashMap<>(total);
		w.measuredMillis = schedule.totalMillis();
		w.verifiedAtMs = System.currentTimeMillis();
		if (rates.outputs().isEmpty()) return new Report(false, rates.inputs(), rates.outputs(), "未测得任何净产出");
		return new Report(true, rates.inputs(), rates.outputs(), "", stat.flagged(), stat.reason(),
			stat.meanPerHour(), stat.variance(), stat.coefficientOfVariation(), stat.intervalMean(), stat.series());
	}
}
