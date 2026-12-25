package com.xiyuan.plugmc.cloudmachine.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** 测试用内存调用状态；仓库与余数都可变，snapshot 用于核对失败路径没有任何修改。 */
final class FakeCall implements ProductionEngine.CallState {
	boolean running = true;
	long lastSettledHour;
	long inputCapacity = Long.MAX_VALUE;
	long outputCapacity = Long.MAX_VALUE;
	final Map<String, Long> inputStock = new LinkedHashMap<>();
	final Map<String, Long> outputStock = new LinkedHashMap<>();
	final Map<String, Long> remainders = new LinkedHashMap<>();

	FakeCall input(String item, long amount) {
		inputStock.merge(item, amount, Long::sum);
		return this;
	}

	FakeCall output(String item, long amount) {
		outputStock.merge(item, amount, Long::sum);
		return this;
	}

	FakeCall remainder(String item, long value) {
		remainders.put(item, value);
		return this;
	}

	FakeCall capacities(long input, long output) {
		inputCapacity = input;
		outputCapacity = output;
		return this;
	}

	FakeCall at(long hour) {
		lastSettledHour = hour;
		return this;
	}

	FakeCall stopped() {
		running = false;
		return this;
	}

	record Snapshot(boolean running, long lastSettledHour, long inputCapacity, long outputCapacity,
			Map<String, Long> inputStock, Map<String, Long> outputStock, Map<String, Long> remainders) {}

	Snapshot snapshot() {
		return new Snapshot(running, lastSettledHour, inputCapacity, outputCapacity,
				new LinkedHashMap<>(inputStock), new LinkedHashMap<>(outputStock), new LinkedHashMap<>(remainders));
	}

	@Override public boolean isRunning() { return running; }
	@Override public long lastSettledHour() { return lastSettledHour; }
	@Override public void setLastSettledHour(long hour) { lastSettledHour = hour; }
	@Override public Map<String, Long> inputStock() { return inputStock; }
	@Override public Map<String, Long> outputStock() { return outputStock; }
	@Override public long inputCapacity() { return inputCapacity; }
	@Override public long outputCapacity() { return outputCapacity; }
	@Override public Map<String, Long> remainders() { return remainders; }
}
