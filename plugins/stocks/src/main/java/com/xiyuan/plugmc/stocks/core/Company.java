package com.xiyuan.plugmc.stocks.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** 一家公司的完整动态状态。 */
public final class Company {
	public String code = "";
	public int inventory;
	/** 每股价值（内部估值，金币，保留高精度）。 */
	public String value = "0";
	/** 上期参考价（上一结算时刻的中间价；初始为发行价），用于计算涨跌幅。 */
	public String referencePrice = "0";
	/** 本周期经营收入累计（内部估值）。 */
	public String cycleRevenue = "0";
	public String cycleCost = "0";
	/** 本周期进入分红池的估值累计。 */
	public String cycleDividendPool = "0";
	public String lastCycleDividendPool = "0";
	public String lastCycleRevenue = "0";
	/** 最近一次结算实际派发的实物：物品名 -> 件数（没有派发时为空；供财经新闻/展示用）。 */
	public Map<String, Integer> lastCycleDistributed = new LinkedHashMap<>();
	/** 累计经营收入（内部估值，展示用）。 */
	public String totalRevenue = "0";
	/** 当前是否停牌。 */
	public boolean halted;
	/** 停牌原因（展示）。 */
	public String haltReason = "";
	/** 按自然日聚合的 K 线。 */
	public Map<Long, KlineBar> klines = new LinkedHashMap<>();
	/** 最近成交（新→旧）。 */
	public java.util.List<TradeRecord> recentTrades = new java.util.ArrayList<>();
	/** 最近一次经营事件对收盘/最新价的更新记录时间。 */
	public long lastEventAt;
	/** 最近一次经营事件文本（详情页展示）。 */
	public String lastEventText = "";
	/** 最近一次结算时间（epoch millis）。 */
	public long lastSettledAt;

	public Company() {
	}
}
