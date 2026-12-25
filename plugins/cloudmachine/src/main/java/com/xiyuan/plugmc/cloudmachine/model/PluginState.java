package com.xiyuan.plugmc.cloudmachine.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** state.json 根。所有集合均为有序 Map 便于稳定读写。 */
public final class PluginState {
	/** 全服唯一服务器时钟：累计的服务器运行毫秒；停服期间由 tick 不增加，不补账。 */
	public long serverClockMillis;
	/** 已完成的全局小时数，单调递增。 */
	public long serverHour;
	public Map<String, Workshop> workshops = new LinkedHashMap<>();
	public Map<String, Patent> patents = new LinkedHashMap<>();
	public Map<String, ProductionCall> calls = new LinkedHashMap<>();
	public List<PendingDelete> pendingDeletes = new ArrayList<>();
	public long nextSequence = 1;
}
