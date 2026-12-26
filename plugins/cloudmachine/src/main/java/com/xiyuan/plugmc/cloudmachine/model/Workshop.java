package com.xiyuan.plugmc.cloudmachine.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 一次注册机器尝试（一次设计）：独立维度从分配到删除/转档案的生命周期。 */
public final class Workshop {
	public String id;
	public UUID owner;
	public String name = "未命名机器";
	public String worldName;
	public WorkshopStatus status = WorkshopStatus.DESIGNING;
	public long createdAt;
	public long sealedAt;
	public String environment = "PLAINS_FLAT";
	public String archiveWorld;
	/** 设计确认时生成的结构指纹（仅展示/留痕，不修复篡改）。 */
	public String fingerprint = "";
	public long verificationStartMs;
	public long verificationStartClockMillis;
	public long lastVerifiedHour = -1;
	public long verificationStartHour;
	public boolean verificationActive;
	/** 本工坊最近一次自动提交时采用的验证排程（总分钟/采样间隔分钟）；旧数据为 0，升级后按当前配置自动重新提交一次。 */
	public int verifyTotalMinutes;
	public int verifyIntervalMinutes;
	/** 最近一次采样时的服务器时钟毫秒（仅用于展示进度，样本本身按计划时间点保存）。 */
	public long lastSampleClockMillis;
	/** 初始快照：机器内部物品、实体计数等。 */
	public Map<String, Long> initialItems = new LinkedHashMap<>();
	public Map<String, Long> initialEntities = new LinkedHashMap<>();
	public Map<String, Long> externalInput = new LinkedHashMap<>();
	public Map<String, Long> externalOutput = new LinkedHashMap<>();
	public int baselineContainers;
	public int baselineEntityCount;
	public Map<String, Long> remainders = new LinkedHashMap<>();
	/** 最近一次实测结果：净产出/净消耗（仅正值与负值）。 */
	public Map<String, Long> measuredNet = new LinkedHashMap<>();
	public long measuredMillis;
	public long verifiedAtMs;
	public String failReason = "";
	public boolean approved;
	/** 该工坊最近一次规则/快照使用的每边区块数；旧数据缺失为 0，由加载路径迁移为当前默认。 */
	public int chunkSide;
	/** 定期累计物品快照：每个采样点到点时的完整物品总量（默认第 20/40/60 分钟共 3 次）。字段名保留以兼容旧数据。 */
	public java.util.List<java.util.Map<String, Long>> hourlySnapshots = new java.util.ArrayList<>();
	/** 最近一次统计：各采样间隔的净变化（仅用于审核/展示）。 */
	public java.util.List<java.util.Map<String, Long>> hourlyDeltas = new java.util.ArrayList<>();
}
