package com.xiyuan.plugmc.stocks.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** 持久化的交易所根状态（Gson 序列化为 state.json）。 */
public final class MarketState {
	/** 当前 schema 版本：不兼容时拒绝加载，避免覆盖旧数据。 */
	public static final int SCHEMA = 1;

	public int schema = SCHEMA;
	public long createdAt;
	public long lastSavedAt;
	/** 下一次自动结算的 epoch 毫秒。 */
	public long nextSettlementAt;
	/** 全局成交序号。 */
	public long sequence;
	/** news 增量驱动基线：上次看到的周标识与各统计量。 */
	public String newsWeek = "";
	public Map<String, Long> newsMinerals = new LinkedHashMap<>();
	public Map<String, Long> newsCrops = new LinkedHashMap<>();
	/** code -> 公司动态状态。 */
	public Map<String, Company> companies = new LinkedHashMap<>();
	/** playerId -> 玩家账户。 */
	public Map<String, PlayerAccount> players = new LinkedHashMap<>();
	/** 经营快报（新→旧）。 */
	public java.util.List<FeedEntry> feed = new java.util.ArrayList<>();

	public MarketState() {
	}
}
