package com.xiyuan.plugmc.cloudmachine.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 验证通过并结案的专利：只保存冻结档案和每小时速率，不再运行真实红石。 */
public final class Patent {
	public String id;
	public UUID owner;
	public String workshopId;
	public String name;
	public String environment = "PLAINS_FLAT";
	/** 每小时速率的精确字符串，如 "200" 或 "100/3"。 */
	public Map<String, String> inputsPerHour = new LinkedHashMap<>();
	public Map<String, String> outputsPerHour = new LinkedHashMap<>();
	public String archiveWorld;
	public long verifiedHours;
	public long createdAt;
	public int version = 1;
	public String fingerprint = "";
	public String sourceWorkshopId;
	/** 是否因逐小时波动过大被标记待人工审核；只提醒，不阻止上线/调用。 */
	public boolean manualReviewRequired;
	public String manualReviewReason = "";
	/** 审核状态：NONE 正常；PENDING 待人工审核；APPROVED 已人工确认；ADJUSTED 已人工调整产量；REVOKED 已撤销停产。 */
	public String reviewStatus = "NONE";
	public String reviewNote = "";
	public String reviewedBy = "";
	public long reviewedAtMs;
	/** 逐小时分析结果，用于管理员查看（物品 -> 平均值/方差/变异系数）。 */
	public Map<String, String> hourlyMean = new LinkedHashMap<>();
	public Map<String, String> hourlyVariance = new LinkedHashMap<>();
	public Map<String, String> hourlyCv = new LinkedHashMap<>();
	public int hourlySampleCount;
	/** 逐小时物品净变化快照（按小时顺序），方便人工审核还原每个小时产量。 */
	public java.util.List<java.util.Map<String, Long>> hourlyDeltas = new java.util.ArrayList<>();
}
