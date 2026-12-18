package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;

/** 市场级配置（纯 Java，无 Bukkit 依赖，方便单测与回放）。 */
public record MarketConfig(
	int decimals,
	BigDecimal halfSpread,
	BigDecimal tradeTaxRate,
	BigDecimal tradeRevenueRate,
	int maxOrderShares,
	BigDecimal maxHoldingRatio,
	BigDecimal perPlayerCycleCap,
	long settlementPeriodMillis,
	int klineMaxDays,
	int feedCapacity,
	int globalTrades,
	int perPlayerHistory
) {
	/** 每股价值的下限：经营成本再高也不会把公司估值扣到 1.00 以下。 */
	public static final BigDecimal MIN_VALUE = new BigDecimal("1.00");

	public MarketConfig {
		if (halfSpread == null || halfSpread.signum() < 0) {
			halfSpread = BigDecimal.ZERO;
		}
		if (tradeTaxRate == null || tradeTaxRate.signum() < 0) {
			tradeTaxRate = BigDecimal.ZERO;
		}
		if (tradeRevenueRate == null || tradeRevenueRate.signum() < 0) {
			tradeRevenueRate = BigDecimal.ZERO;
		}
		if (maxOrderShares <= 0) {
			maxOrderShares = 50;
		}
		if (maxHoldingRatio == null || maxHoldingRatio.signum() < 0) {
			maxHoldingRatio = BigDecimal.ZERO;
		}
		if (perPlayerCycleCap == null || perPlayerCycleCap.signum() < 0) {
			perPlayerCycleCap = BigDecimal.ZERO;
		}
		if (settlementPeriodMillis <= 0) {
			settlementPeriodMillis = 86_400_000L;
		}
		if (klineMaxDays <= 0) {
			klineMaxDays = 30;
		}
		if (feedCapacity <= 0) {
			feedCapacity = 60;
		}
		if (globalTrades <= 0) {
			globalTrades = 200;
		}
		if (perPlayerHistory <= 0) {
			perPlayerHistory = 100;
		}
	}

	public BigDecimal taxFor(BigDecimal goodsTotal) {
		if (goodsTotal == null || goodsTotal.signum() <= 0 || tradeTaxRate.signum() <= 0) {
			return Money.zero(decimals);
		}
		return Money.ceil(goodsTotal.multiply(tradeTaxRate), decimals);
	}
}
