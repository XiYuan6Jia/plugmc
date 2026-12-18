package com.xiyuan.plugmc.stocks.core;

import java.util.ArrayList;
import java.util.List;

/** 玩家在某家公司的持仓与分红记录。 */
public final class Stake {
	public String code = "";
	public int shares;
	/** 买入总成本（货款+税，金币，2 位小数）与总股数，用于算加权平均成本。 */
	public String costBasis = "0.00";
	/** 已累计但未满 1 件的实物分红份数（高精度字符串，避免浮点）。 */
	public String dividendCarry = "0";
	/** 待领取的实物分红：物品 -> 件数。 */
	public java.util.Map<String, Integer> pendingItems = new java.util.LinkedHashMap<>();
	/** 已领取/已发放的实物合计：物品 -> 件数（展示用）。 */
	public java.util.Map<String, Integer> receivedItems = new java.util.LinkedHashMap<>();
	/** 累计收到的分红份数（含已领+待领+零头，展示用高精度）。 */
	public String totalDividendUnits = "0";
	/** 本周期该玩家对公司的收入贡献（用于 per-player-cycle-cap；结算后清零）。 */
	public String cycleContribution = "0";

	public Stake() {
	}

	public Stake(String code) {
		this.code = code;
	}

	public int pendingCount() {
		int n = 0;
		for (int value : pendingItems.values()) {
			n += value;
		}
		return n;
	}
}
