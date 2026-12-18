package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;

/** 一笔玩家与做市商之间的成交记录（用于我的成交历史和公司最近成交）。 */
public final class TradeRecord {
	public long sequence;
	public long ts;
	public String code = "";
	public String playerId = "";
	public String playerName = "";
	/** BUY 或 SELL。 */
	public String side = "";
	public int shares;
	/** 逐股成交的均价（4 位小数）。 */
	public BigDecimal avgPrice = BigDecimal.ZERO;
	/** 货款合计（不含税）。 */
	public BigDecimal goodsTotal = BigDecimal.ZERO;
	/** 交易税（默认 0）。 */
	public BigDecimal tax = BigDecimal.ZERO;
	/** 对玩家的现金影响：买入为负（货款+税），卖出为正（货款−税）。 */
	public BigDecimal cashDelta = BigDecimal.ZERO;

	public TradeRecord() {
	}
}
