package com.xiyuan.plugmc.cloudmachine.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 等间隔采样统计（默认每 10 分钟一次，总 30 分钟共 3 个间隔）：
 * <ul>
 *   <li>每个间隔的净变化 = 本次累计快照 - 上次累计快照；</li>
 *   <li>间隔均值与总体方差、变异系数使用“每个间隔”的实际数量，单位清晰；</li>
 *   <li>另给出折合每小时的均值 = 间隔均值 × 60 / 间隔分钟数；</li>
 *   <li>只有窗口内出现过正向产出的物品参与波动告警，告警不阻止上线。</li>
 * </ul>
 * 全部使用 BigDecimal，避免 double 在阈值边界上漂移。
 */
public final class IntervalStatistics {
	public record Analysis(Map<String, BigDecimal> intervalMean, Map<String, BigDecimal> meanPerHour,
		Map<String, BigDecimal> variance, Map<String, BigDecimal> coefficientOfVariation,
		Map<String, List<Long>> series, boolean flagged, String reason) {}

	private IntervalStatistics() {}

	/**
	 * @param initial 确认提交时的初始累计快照
	 * @param samples 各采样点到点时采集的累计快照，按时间顺序
	 * @param maxCoefficientOfVariation 变异系数阈值（标准差 / 平均绝对值）
	 * @param intervalMinutes 相邻采样点的间隔分钟数，必须为正
	 */
	public static Analysis analyze(Map<String, Long> initial, List<Map<String, Long>> samples,
		BigDecimal maxCoefficientOfVariation, int intervalMinutes) {
		if (intervalMinutes <= 0) throw new IllegalArgumentException("采样间隔分钟数必须为正：" + intervalMinutes);
		if (initial == null || samples == null || samples.isEmpty()) {
			return new Analysis(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), false, "无采样样本");
		}
		List<Map<String, Long>> deltas = new ArrayList<>();
		Map<String, Long> previous = initial;
		for (Map<String, Long> sample : samples) {
			deltas.add(HourlyStatistics.delta(previous, sample));
			previous = sample;
		}
		Set<String> keys = new LinkedHashSet<>();
		for (Map<String, Long> d : deltas) keys.addAll(d.keySet());
		Map<String, BigDecimal> intervalMeans = new LinkedHashMap<>();
		Map<String, BigDecimal> hourlyMeans = new LinkedHashMap<>();
		Map<String, BigDecimal> variances = new LinkedHashMap<>();
		Map<String, BigDecimal> cvs = new LinkedHashMap<>();
		Map<String, List<Long>> series = new LinkedHashMap<>();
		int n = deltas.size();
		BigDecimal divisor = BigDecimal.valueOf(n);
		BigDecimal hourFactor = BigDecimal.valueOf(60).divide(BigDecimal.valueOf(intervalMinutes), 16, RoundingMode.HALF_UP);
		String flaggedItem = null;
		BigDecimal flaggedCv = null;
		BigDecimal threshold = maxCoefficientOfVariation == null ? BigDecimal.ZERO : maxCoefficientOfVariation;
		for (String key : keys) {
			BigDecimal sum = BigDecimal.ZERO;
			long sumPositive = 0;
			List<Long> itemSeries = new ArrayList<>(n);
			for (Map<String, Long> d : deltas) {
				long v = d.getOrDefault(key, 0L);
				itemSeries.add(v);
				sum = sum.add(BigDecimal.valueOf(v));
				if (v > 0) sumPositive = Math.addExact(sumPositive, v);
			}
			series.put(key, Collections.unmodifiableList(itemSeries));
			if (sumPositive == 0) continue; // 整个窗口没有正向产出的物品不参与波动告警
			BigDecimal mean = sum.divide(divisor, 10, RoundingMode.HALF_UP);
			BigDecimal squares = BigDecimal.ZERO;
			for (long v : itemSeries) {
				BigDecimal dev = BigDecimal.valueOf(v).subtract(mean);
				squares = squares.add(dev.multiply(dev));
			}
			// 总体方差（除以 N）：这里的 N 是完整的等间隔采样次数。
			BigDecimal variance = squares.divide(divisor, 10, RoundingMode.HALF_UP);
			BigDecimal absMean = mean.abs();
			BigDecimal cv = absMean.signum() == 0 ? BigDecimal.ZERO : variance.sqrt(MathContext.DECIMAL64).divide(absMean, 10, RoundingMode.HALF_UP);
			intervalMeans.put(key, mean);
			hourlyMeans.put(key, mean.multiply(hourFactor).setScale(10, RoundingMode.HALF_UP));
			variances.put(key, variance);
			cvs.put(key, cv);
			if (n >= 2 && cv.compareTo(threshold) > 0 && (flaggedCv == null || cv.compareTo(flaggedCv) > 0)) {
				flaggedCv = cv; flaggedItem = key;
			}
		}
		boolean flagged = flaggedItem != null;
		String reason = flagged ? "每 " + intervalMinutes + " 分钟采样产量波动过大：" + flaggedItem + " 变异系数 " + flaggedCv + " > " + threshold : "";
		return new Analysis(Collections.unmodifiableMap(intervalMeans), Collections.unmodifiableMap(hourlyMeans),
			Collections.unmodifiableMap(variances), Collections.unmodifiableMap(cvs), Collections.unmodifiableMap(series), flagged, reason);
	}
}
