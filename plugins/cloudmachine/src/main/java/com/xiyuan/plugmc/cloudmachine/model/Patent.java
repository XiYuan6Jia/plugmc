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
}
