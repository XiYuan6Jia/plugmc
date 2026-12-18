package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 一家公司的做市报价。给定公司状态（每股价值 V、做市库存 S、初始库存 S0、总股本 Q、冲击系数 k、半价差），
 * 买/卖报价逐股成台阶：
 *   s(n) = (S0 - S + 已成交股数) / Q
 *   mid(n) = V * (1 + k * s(n))
 *   ask(n) = ceil(mid(n) * (1 + halfSpread), 2)    // 玩家买入
 *   bid(n) = floor(mid(n) * (1 - halfSpread), 2)   // 玩家卖出
 * 做市商库存有限、现金有限；这里只算价，库存与现金校验由引擎负责。
 */
public final class Pricing {
	private Pricing() {
	}

	private static BigDecimal factor(CompanySpec spec, BigDecimal value, int soldToPlayers) {
		// soldToPlayers = S0 - S：玩家从柜台净买走的股数；为负表示玩家净卖回、库存高于初始
		BigDecimal s = BigDecimal.valueOf(soldToPlayers).divide(BigDecimal.valueOf(spec.totalShares()), 12, RoundingMode.HALF_UP);
		return value.multiply(BigDecimal.ONE.add(spec.priceImpact().multiply(s)));
	}

	/** 当前中间价：由当前柜台库存决定。s=(S0-S)/Q，s>0 表示玩家买走了股、价格在 V 之上；s<0 表示卖回、在 V 之下。 */
	public static BigDecimal mid(CompanySpec spec, PricingState state, int offset) {
		// 兼容旧调用：offset 视为买入方向逐股递增（每成交一股库存 -1）
		return factor(spec, state.value(), spec.initialInventory() - (state.inventory() - offset));
	}

	/** 玩家买入第 offset 股时的中间价：每买一股柜台库存 -1，价格台阶上移。 */
	public static BigDecimal buyMid(CompanySpec spec, PricingState state, int offset) {
		return factor(spec, state.value(), spec.initialInventory() - state.inventory() + offset);
	}

	/** 玩家卖出第 offset 股时的中间价：每卖一股柜台库存 +1，价格台阶下移。 */
	public static BigDecimal sellMid(CompanySpec spec, PricingState state, int offset) {
		return factor(spec, state.value(), spec.initialInventory() - state.inventory() - offset);
	}

	/** 玩家买入时第 offset 股的卖价（在买入中间价上加上半价差，向上取整到分）。 */
	public static BigDecimal ask(CompanySpec spec, PricingState state, int offset, BigDecimal halfSpread) {
		BigDecimal m = buyMid(spec, state, offset);
		return Money.ceil(m.multiply(BigDecimal.ONE.add(halfSpread)), 2);
	}

	/** 玩家卖出时第 offset 股的买价（在卖出中间价上减去半价差，向下取整到分）。 */
	public static BigDecimal bid(CompanySpec spec, PricingState state, int offset, BigDecimal halfSpread) {
		BigDecimal m = sellMid(spec, state, offset);
		return Money.floor(m.multiply(BigDecimal.ONE.subtract(halfSpread)), 2);
	}

	/** 当前最优卖价（玩家买入价）；（库存为 0 时仍返回理论价，引擎会拒绝买入）。 */
	public static BigDecimal currentAsk(CompanySpec spec, PricingState state, BigDecimal halfSpread) {
		return ask(spec, state, 0, halfSpread);
	}

	/** 当前最优买价（玩家卖出价）。 */
	public static BigDecimal currentBid(CompanySpec spec, PricingState state, BigDecimal halfSpread) {
		return bid(spec, state, 0, halfSpread);
	}

	/** 当前中间价（展示/估值用，保留高分位）。 */
	public static BigDecimal currentMid(CompanySpec spec, PricingState state) {
		return mid(spec, state, 0);
	}

	/**
	 * 算一笔买入 n 股的逐股成交明细。
	 * @return 成交价列表（长度 n）；调用方保证 n &gt;= 0
	 */
	public static List<BigDecimal> buyPrices(CompanySpec spec, PricingState state, int shares, BigDecimal halfSpread) {
		List<BigDecimal> prices = new ArrayList<>(Math.max(0, shares));
		for (int i = 0; i < shares; i++) {
			prices.add(ask(spec, state, i, halfSpread));
		}
		return List.copyOf(prices);
	}

	/** 算一笔卖出 n 股的逐股成交明细。 */
	public static List<BigDecimal> sellPrices(CompanySpec spec, PricingState state, int shares, BigDecimal halfSpread) {
		List<BigDecimal> prices = new ArrayList<>(Math.max(0, shares));
		for (int i = 0; i < shares; i++) {
			prices.add(bid(spec, state, i, halfSpread));
		}
		return List.copyOf(prices);
	}

	public static BigDecimal sum(List<BigDecimal> values) {
		BigDecimal total = BigDecimal.ZERO;
		for (BigDecimal value : values) {
			total = total.add(value);
		}
		return total;
	}

	/** 报价用的最小状态视图。 */
	public record PricingState(BigDecimal value, int inventory) {
	}
}
