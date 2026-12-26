package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.HourlyStatistics;
import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.core.VerificationLedger;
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
 * 验证阶段：每个服务器整点结束取一次完整物品总量快照，相邻小时差分得到逐小时净变化，
 * 最后对逐小时净变化取平均得到每小时速率；方差大（变异系数超阈值）只标记人工审核，不阻断上线。
 */
public final class VerificationManager {
	public record Report(boolean ready, Map<String, Rate> inputs, Map<String, Rate> outputs, String reason,
		boolean manualReviewRequired, String reviewReason, Map<String, BigDecimal> meanPerHour,
		Map<String, BigDecimal> variance, Map<String, BigDecimal> cv) {
		public Report(boolean ready, Map<String, Rate> inputs, Map<String, Rate> outputs, String reason) {
			this(ready, inputs, outputs, reason, false, "", Map.of(), Map.of(), Map.of());
		}
	}

	private VerificationManager() {}

	/** 只读扫描该小时结束时工坊内部物品总量。 */
	public static Map<String, Long> takeHourlySnapshot(World world, WorkshopGeometry geometry) {
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, geometry);
		return new LinkedHashMap<>(scan.items());
	}

	/**
	 * 在满最短小时后结算：只使用逐小时快照（每个整点结束时采集）相邻差值。
	 * 旧版数据若没有逐小时快照（hourlySnapshots 为空），退回旧版总窗口差分，兼容在线已有设计。
	 */
	public static Report compute(Workshop w, World world, WorkshopGeometry geometry, long nowServerClockMillis, int minHours) {
		return compute(w, world, geometry, nowServerClockMillis, minHours, new BigDecimal("0.35"), false);
	}

	public static Report compute(Workshop w, World world, WorkshopGeometry geometry, long nowServerClockMillis, int minHours,
		BigDecimal maxCv, boolean allowLegacyFallback) {
		if (geometry == null) return new Report(false, Map.of(), Map.of(), "工坊几何未配置");
		long elapsedMs = nowServerClockMillis - w.verificationStartClockMillis;
		if (elapsedMs < minHours * 3_600_000L) {
			return new Report(false, Map.of(), Map.of(), "采样未满 " + minHours + " 小时");
		}
		if (w.hourlySnapshots == null) w.hourlySnapshots = new ArrayList<>();
		if (!w.hourlySnapshots.isEmpty()) {
			if (w.hourlySnapshots.size() < minHours) return new Report(false, Map.of(), Map.of(), "逐小时样本不足 " + minHours + " 个");
			// 逐小时样本路径：首次是第 1 小时结束、最后是最后小时结束；初始基线为确认时快照。
			List<Map<String, Long>> samples = new ArrayList<>(w.hourlySnapshots);
			List<Map<String, Long>> deltas = new ArrayList<>();
			Map<String, Long> previous = w.initialItems == null ? Map.of() : w.initialItems;
			for (Map<String, Long> sample : samples) {
				deltas.add(HourlyStatistics.delta(previous, sample));
				previous = sample;
			}
			w.hourlyDeltas = new ArrayList<>(deltas);
			// 逐小时相加 = 最终累计 - 初始累计；平均每小时 = 总和/小时数（保留精确分数）。
			Map<String, Long> total = new LinkedHashMap<>();
			for (Map<String, Long> d : deltas) for (var e : d.entrySet()) total.merge(e.getKey(), e.getValue(), Long::sum);
			HourlyStatistics.Analysis stat = HourlyStatistics.analyze(w.initialItems == null ? Map.of() : w.initialItems, samples, maxCv);
			long n = deltas.size();
			VerificationLedger.HourlyRates rates = VerificationLedger.perHour(total, n);
			w.measuredNet = new LinkedHashMap<>(total);
			w.measuredMillis = n * 3_600_000L;
			w.verifiedAtMs = System.currentTimeMillis();
			if (rates.outputs().isEmpty()) return new Report(false, rates.inputs(), rates.outputs(), "未测得任何净产出");
			return new Report(true, rates.inputs(), rates.outputs(), "", stat.flagged(), stat.reason(),
				stat.meanPerHour(), stat.variance(), stat.coefficientOfVariation());
		}
		if (!allowLegacyFallback) return new Report(false, Map.of(), Map.of(), "缺少逐小时快照（旧验证需重新确认）");
		// 旧设计兼容：没有逐小时样本，旧行为是最终快照总差 - 初始快照。
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, geometry);
		if (scan.entitiesScanned() > 2000 || scan.containers() > 2000) {
			return new Report(false, Map.of(), Map.of(), "实体或容器数量超过上限");
		}
		VerificationLedger ledger = new VerificationLedger();
		w.initialItems.forEach(ledger::recordInitial);
		w.externalInput.forEach(ledger::recordInput);
		w.externalOutput.forEach(ledger::recordOutput);
		Map<String, Long> net = ledger.netChange(scan.items());
		long measuredHours = Math.max(1L, elapsedMs / 3_600_000L);
		VerificationLedger.HourlyRates rates = VerificationLedger.perHour(net, measuredHours);
		w.measuredNet = new LinkedHashMap<>(net);
		w.measuredMillis = elapsedMs;
		w.verifiedAtMs = System.currentTimeMillis();
		if (rates.outputs().isEmpty()) return new Report(false, rates.inputs(), rates.outputs(), "未测得任何净产出");
		return new Report(true, rates.inputs(), rates.outputs(), "");
	}
}
