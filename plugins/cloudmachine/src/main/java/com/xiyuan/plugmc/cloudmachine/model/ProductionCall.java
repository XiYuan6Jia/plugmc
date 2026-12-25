package com.xiyuan.plugmc.cloudmachine.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 一个独立的专利调用实例：独立消耗仓库、产出仓库、结算位置和余数。 */
public final class ProductionCall {
	public String id;
	public UUID owner;
	public String patentId;
	public String name = "";
	/** true=允许按全局小时结算；false=玩家暂停调用。 */
	public boolean running = true;
	public long lastSettledHour;
	public long createdAt;
	public long inputCapacity = 9216;
	public long outputCapacity = 9216;
	public Map<String, Long> inputStock = new LinkedHashMap<>();
	public Map<String, Long> outputStock = new LinkedHashMap<>();
	public Map<String, Long> remainders = new LinkedHashMap<>();
	public String lastStatus = "NEW";
	public String lastMessage = "";
	public long lastSettledMs;
}
