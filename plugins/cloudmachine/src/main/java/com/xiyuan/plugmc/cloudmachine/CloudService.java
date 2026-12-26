package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.MachineContract;
import com.xiyuan.plugmc.cloudmachine.core.ProductionEngine;
import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.model.*;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 云端机器的业务状态机：不直接处理 Bukkit 世界/物品操作（由插件主类与调用器完成）。 */
public final class CloudService {
	public static final int DEFAULT_INPUT_CAPACITY = 9216;
	public static final int DEFAULT_OUTPUT_CAPACITY = 9216;
	public static final int MAX_CALLS_PER_PLAYER = 4;

	private final CloudStore store;
	private final PluginState state;
	private boolean dirty;

	public CloudService(CloudStore store, PluginState state) {
		this.store = store;
		this.state = state;
	}

	public PluginState state() { return state; }
	public void markDirty() { this.dirty = true; }
	public boolean takeDirty() { boolean was = dirty; dirty = false; return was; }
	public void saveNow() { store.save(state); dirty = false; }

	public Workshop activeWorkshop(UUID owner) {
		for (Workshop w : state.workshops.values()) {
			if (w.owner != null && w.owner.equals(owner)
				&& (w.status == WorkshopStatus.DESIGNING || w.status == WorkshopStatus.VERIFYING)) return w;
		}
		return null;
	}

	public List<Workshop> workshopsOf(UUID owner) {
		List<Workshop> list = new ArrayList<>();
		for (Workshop w : state.workshops.values()) {
			if (w.owner != null && w.owner.equals(owner) && w.status != WorkshopStatus.DELETED) list.add(w);
		}
		return list;
	}

	public List<ProductionCall> callsOf(UUID owner) {
		List<ProductionCall> list = new ArrayList<>();
		for (ProductionCall c : state.calls.values()) {
			if (c.owner != null && c.owner.equals(owner)) list.add(c);
		}
		return list;
	}

	public ProductionCall call(String id) { return id == null ? null : state.calls.get(id); }
	public Workshop workshop(String id) { return id == null ? null : state.workshops.get(id); }
	public Patent patent(String id) { return id == null ? null : state.patents.get(id); }

	public String nextId(String prefix) {
		return prefix + (state.nextSequence++);
	}

	public boolean ownerHasRoomForNewCall(UUID owner) {
		return callsOf(owner).size() < MAX_CALLS_PER_PLAYER;
	}

	public ProductionCall createCall(UUID owner, Patent patent, long currentHour) {
		if (!ownerHasRoomForNewCall(owner)) return null;
		if (patent == null) return null;
		if ("REVOKED".equals(patent.reviewStatus)) return null;
		ProductionCall c = new ProductionCall();
		c.id = nextId("call_");
		c.owner = owner;
		c.patentId = patent.id;
		c.name = patent.name;
		c.createdAt = System.currentTimeMillis();
		c.running = true;
		c.lastSettledHour = currentHour;
		c.inputCapacity = DEFAULT_INPUT_CAPACITY;
		c.outputCapacity = DEFAULT_OUTPUT_CAPACITY;
		c.lastStatus = "NEW";
		state.calls.put(c.id, c);
		markDirty();
		return c;
	}

	public void stopCall(ProductionCall c) { if (c != null) { c.running = false; c.lastStatus = "STOPPED"; markDirty(); } }

	public static MachineContract contract(Patent p) {
		Map<String, Rate> in = new LinkedHashMap<>();
		Map<String, Rate> out = new LinkedHashMap<>();
		p.inputsPerHour.forEach((k, v) -> in.put(k, Rate.parse(v)));
		p.outputsPerHour.forEach((k, v) -> out.put(k, Rate.parse(v)));
		return new MachineContract(in, out);
	}

	/** 为调用器提供只读视口，结算成功时直接写回 ProductionCall 仓库。 */
	public ProductionEngine.CallState callView(ProductionCall c) {
		return new ProductionEngine.CallState() {
			@Override public boolean isRunning() { return c.running; }
			@Override public long lastSettledHour() { return c.lastSettledHour; }
			@Override public void setLastSettledHour(long hour) { c.lastSettledHour = hour; }
			@Override public Map<String, Long> inputStock() { return c.inputStock; }
			@Override public Map<String, Long> outputStock() { return c.outputStock; }
			@Override public long inputCapacity() { return c.inputCapacity; }
			@Override public long outputCapacity() { return c.outputCapacity; }
			@Override public Map<String, Long> remainders() { return c.remainders; }
		};
	}

	/** 对所有 RUNNING 调用按全局小时结算；缺料/满仓停留到下次小时检查。 */
	public int settleAllCalls(long hour) {
		int settled = 0;
		for (ProductionCall c : state.calls.values()) {
			if (!c.running) continue;
			if (c.lastSettledHour == Long.MIN_VALUE || c.lastSettledHour >= hour) continue;
			Patent p = state.patents.get(c.patentId);
			if (p == null) { c.running = false; c.lastStatus = "PATENT_MISSING"; markDirty(); continue; }
			if ("REVOKED".equals(p.reviewStatus)) { c.running = false; c.lastStatus = "PATENT_REVOKED"; markDirty(); continue; }
			ProductionEngine.Result r = ProductionEngine.settle(contract(p), callView(c), hour);
			c.lastStatus = r.outcome().name();
			c.lastMessage = r.detail();
			if (r.outcome() == ProductionEngine.Outcome.SETTLED) {
				settled++;
				c.lastSettledMs = System.currentTimeMillis();
				markDirty();
			} else if (r.outcome() != ProductionEngine.Outcome.ALREADY_DONE) {
				// 缺料/满仓时记录本小时检查结果但不推进 lastSettledHour：
				// 下一个全局小时再来时仍只结算一小时，不补发中间漏过的小时。
				c.lastSettledMs = System.currentTimeMillis();
			}
		}
		return settled;
	}

	/** 每小时产出量（仅用于展示），基于上次结算的净变化。 */
	public Map<String, Long> perHourOutput(Workshop w) {
		Map<String, Long> out = new LinkedHashMap<>();
		if (w.measuredMillis <= 0) return out;
		for (var e : w.measuredNet.entrySet()) {
			if (e.getValue() > 0) out.put(e.getKey(), e.getValue());
		}
		// 精确每小时 = max(1, round(ms/3600000))；normal 值为测量窗口累积量，调用侧保存的是 Rate 字符串，见 patent 生成。
		return out;
	}
}
