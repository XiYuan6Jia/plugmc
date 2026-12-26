package com.xiyuan.plugmc.cloudmachine.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 每小时验证采样统计：累计值快照 -> 逐小时净变化 -> 平均速率 + 波动（变异系数）。
 * 只用整数物品数量与 BigDecimal，避免 double 误差导致边界判定漂移。
 */
public final class HourlyStatistics {
	public record Analysis(Map<String, BigDecimal> meanPerHour, Map<String, BigDecimal> variance,
		Map<String, BigDecimal> coefficientOfVariation, boolean flagged, String reason) {}

	private HourlyStatistics() {}

	/** 第 hourIndex 小时结束时的累计物品总量与前一小时总量之差；缺项按 0。 */
	public static Map<String, Long> delta(Map<String, Long> previous, Map<String, Long> current) {
		Set<String> keys = new LinkedHashSet<>();
		if (previous != null) keys.addAll(previous.keySet());
		if (current != null) keys.addAll(current.keySet());
		Map<String, Long> out = new LinkedHashMap<>();
		for (String key : keys) {
			long a = previous == null ? 0 : previous.getOrDefault(key, 0L);
			long b = current == null ? 0 : current.getOrDefault(key, 0L);
			out.put(key, b - a);
		}
		return out;
	}

	/**
	 * @param hourlySamples 每小时结束时的累计快照（第一项是第 1 小时结束；确认时的初始快照单独传入）
	 * @param initial 确认时的初始物品总量；为 null 则没有可比较基线，返回空分析
	 * @param maxCoefficientOfVariation 变异系数阈值（标准差/平均绝对值）。样本少于 2 个不判波动。
	 */
	public static Analysis analyze(Map<String, Long> initial, List<Map<String, Long>> hourlySamples, BigDecimal maxCoefficientOfVariation) {
		if (initial == null || hourlySamples == null || hourlySamples.isEmpty()) {
			return new Analysis(Map.of(), Map.of(), Map.of(), false, "无逐小时样本");
		}
		List<Map<String, Long>> deltas = new ArrayList<>();
		Map<String, Long> previous = initial;
		for (Map<String, Long> sample : hourlySamples) {
			deltas.add(delta(previous, sample));
			previous = sample;
		}
		Set<String> keys = new LinkedHashSet<>();
		for (Map<String, Long> d : deltas) keys.addAll(d.keySet());
		Map<String, BigDecimal> means = new LinkedHashMap<>();
		Map<String, BigDecimal> variances = new LinkedHashMap<>();
		Map<String, BigDecimal> cvs = new LinkedHashMap<>();
		int n = deltas.size();
		BigDecimal divisor = BigDecimal.valueOf(n);
		String flaggedItem = null;
		BigDecimal flaggedCv = null;
		BigDecimal threshold = maxCoefficientOfVariation == null ? BigDecimal.ZERO : maxCoefficientOfVariation;
		for (String key : keys) {
			BigDecimal sum = BigDecimal.ZERO;
			long sumPositive = 0;
			for (Map<String, Long> d : deltas) {
				long v = d.getOrDefault(key, 0L);
				sum = sum.add(BigDecimal.valueOf(v));
				if (v > 0) sumPositive = Math.addExact(sumPositive, v);
			}
			if (sumPositive == 0) continue; // 整个验证窗口没有正向产出的物品不参与判定
			BigDecimal mean = sum.divide(divisor, 10, RoundingMode.HALF_UP);
			BigDecimal squares = BigDecimal.ZERO;
			for (Map<String, Long> d : deltas) {
				BigDecimal dev = BigDecimal.valueOf(d.getOrDefault(key, 0L)).subtract(mean);
				squares = squares.add(dev.multiply(dev));
			}
			// 总体方差（除以 N），不是样本方差；每小时样本就是完整观测窗口。
			BigDecimal variance = squares.divide(divisor, 10, RoundingMode.HALF_UP);
			BigDecimal absMean = mean.abs();
			BigDecimal cv = absMean.signum() == 0 ? BigDecimal.ZERO : variance.sqrt(new java.math.MathContext(16)).divide(absMean, 10, RoundingMode.HALF_UP);
			means.put(key, mean);
			variances.put(key, variance);
			cvs.put(key, cv);
			if (n >= 2 && cv.compareTo(threshold) > 0 && (flaggedCv == null || cv.compareTo(flaggedCv) > 0)) {
				flaggedCv = cv; flaggedItem = key;
			}
		}
		boolean flagged = flaggedItem != null;
		String reason = flagged ? "逐小时产量波动过大：" + flaggedItem + " 变异系数 " + flaggedCv + " > " + threshold : "";
		return new Analysis(Collections.unmodifiableMap(means), Collections.unmodifiableMap(variances), Collections.unmodifiableMap(cvs), flagged, reason);
	}
}
