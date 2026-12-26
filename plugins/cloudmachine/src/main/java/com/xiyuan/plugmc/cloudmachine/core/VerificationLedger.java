package com.xiyuan.plugmc.cloudmachine.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 封闭系统净产出核算：产出 - 外部输入 - 初始库存变化 = 机器本阶段净变化。
 * 输入输出是外部端口计量；初始库存与剩余库存是机器内部所有容器/实体物品。
 * 对每个物品：净新增 = 最终内部 + 输出 - 初始内部 - 输入。只有正的净新增才有产出。
 */
public final class VerificationLedger {
	private final Map<String, Long> initial = new LinkedHashMap<>();
	private final Map<String, Long> input = new LinkedHashMap<>();
	private final Map<String, Long> output = new LinkedHashMap<>();

	public void recordInitial(String item, long amount) { initial.merge(item, amount, Long::sum); }
	public void recordInput(String item, long amount) { input.merge(item, amount, Long::sum); }
	public void recordOutput(String item, long amount) { output.merge(item, amount, Long::sum); }

	/** 计算净新增（正数为机器净产出，负数为净消耗）。 */
	public Map<String, Long> netChange(Map<String, Long> finalInventory) {
		Map<String, Long> result = new LinkedHashMap<>();
		Set<String> keys = new LinkedHashSet<>();
		keys.addAll(initial.keySet()); keys.addAll(input.keySet()); keys.addAll(output.keySet()); keys.addAll(finalInventory.keySet());
		for (String key : keys) {
			long net = finalInventory.getOrDefault(key, 0L) + output.getOrDefault(key, 0L) - initial.getOrDefault(key, 0L) - input.getOrDefault(key, 0L);
			result.put(key, net);
		}
		return result;
	}

	/** 净产出（只保留正值）。 */
	public Map<String, Long> netProduction(Map<String, Long> finalInventory) {
		Map<String, Long> out = new LinkedHashMap<>();
		netChange(finalInventory).forEach((k, v) -> { if (v > 0) out.put(k, v); });
		return out;
	}

	/**
	 * 验证测得的每物品每小时输入/产出速率（精确有理数，不做四舍五入）。
	 * {@code inputs} 只含净消耗物品，{@code outputs} 只含净产出物品；净变化为 0 的物品不会出现。
	 */
	public record HourlyRates(Map<String, Rate> inputs, Map<String, Rate> outputs) {
		public HourlyRates {
			inputs = Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
			outputs = Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
		}

		/** 转为可直接交给 {@link ProductionEngine#settle(MachineContract, CallState, long)} 的机器合约。 */
		public MachineContract toContract() { return new MachineContract(inputs, outputs); }
	}

	/**
	 * 将一段测量区间的净变化（正数=产出，负数=输入）与测量小时数换算为精确的每小时速率。
	 * 例如 3 小时净产出 100 -> {@code Rate(100, 3)}，净消耗 50 -> {@code Rate(50, 3)}。
	 *
	 * @throws IllegalArgumentException measuredHours 不为正，或 netChange 为 null / 含 null 值
	 */
	public static HourlyRates perHour(Map<String, Long> netChange, long measuredHours) {
		if (measuredHours <= 0) throw new IllegalArgumentException("测量小时数必须为正");
		if (netChange == null) throw new IllegalArgumentException("净变化不能为空");
		Map<String, Rate> inputs = new LinkedHashMap<>();
		Map<String, Rate> outputs = new LinkedHashMap<>();
		for (Map.Entry<String, Long> entry : netChange.entrySet()) {
			Long value = entry.getValue();
			if (value == null) throw new IllegalArgumentException("净变化不能为空: " + entry.getKey());
			long net = value;
			if (net > 0) outputs.put(entry.getKey(), new Rate(net, measuredHours));
			else if (net < 0) inputs.put(entry.getKey(), new Rate(Math.negateExact(net), measuredHours));
		}
		return new HourlyRates(inputs, outputs);
	}
	/**
	 * 将一段任意长度测量窗口（分钟）内的净变化换算为精确的每小时速率。
	 * 例如 60 分钟净产出 90 -> 90/小时；20 分钟净产出 30 -> 90/小时。
	 */
	public static HourlyRates perHourFromMinutes(Map<String, Long> netChange, long measuredMinutes) {
		if (measuredMinutes <= 0) throw new IllegalArgumentException("测量分钟数必须为正");
		if (netChange == null) throw new IllegalArgumentException("净变化不能为空");
		Map<String, Rate> inputs = new LinkedHashMap<>();
		Map<String, Rate> outputs = new LinkedHashMap<>();
		for (Map.Entry<String, Long> entry : netChange.entrySet()) {
			Long value = entry.getValue();
			if (value == null) throw new IllegalArgumentException("净变化不能为空: " + entry.getKey());
			long net = value;
			if (net == 0) continue;
			long amount = net > 0 ? net : Math.negateExact(net);
			Rate rate = ratePerHourFromMinutes(amount, measuredMinutes);
			if (net > 0) outputs.put(entry.getKey(), rate);
			else inputs.put(entry.getKey(), rate);
		}
		return new HourlyRates(inputs, outputs);
	}
	private static Rate ratePerHourFromMinutes(long amount, long minutes) {
		if (amount <= 0) throw new IllegalArgumentException("数量必须为正");
		// amount/minutes 每小时 -> amount*60/minutes；先约分避免不必要的大数溢出。
		long g = java.math.BigInteger.valueOf(minutes).gcd(java.math.BigInteger.valueOf(60)).longValue();
		return new Rate(Math.multiplyExact(amount, 60L / g), minutes / g);
	}

	/** 用本账本的最终库存完成净变化计算，再换算为精确的每小时输入/产出速率。 */
	public HourlyRates hourlyRates(Map<String, Long> finalInventory, long measuredHours) {
		return perHour(netChange(finalInventory), measuredHours);
	}
}
