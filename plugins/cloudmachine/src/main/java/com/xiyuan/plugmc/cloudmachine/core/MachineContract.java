package com.xiyuan.plugmc.cloudmachine.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 专利的每小时输入输出合约；可带每物品结算余数（结算器持有余数，不写在合约里）。 */
public final class MachineContract {
	private final Map<String, Rate> inputs;
	private final Map<String, Rate> outputs;

	public MachineContract(Map<String, Rate> inputs, Map<String, Rate> outputs) {
		this.inputs = Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
		this.outputs = Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
	}

	public static MachineContract of(Map<String, Long> inputsPerHour, Map<String, Long> outputsPerHour) {
		Map<String, Rate> in = new LinkedHashMap<>();
		Map<String, Rate> out = new LinkedHashMap<>();
		inputsPerHour.forEach((k, v) -> in.put(k, Rate.of(v)));
		outputsPerHour.forEach((k, v) -> out.put(k, Rate.of(v)));
		return new MachineContract(in, out);
	}

	public Map<String, Rate> inputs() { return inputs; }
	public Map<String, Rate> outputs() { return outputs; }
	public boolean producesNothing() { return outputs.values().stream().allMatch(Rate::isZero); }
}
