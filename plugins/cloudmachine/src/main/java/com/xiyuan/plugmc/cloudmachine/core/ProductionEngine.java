package com.xiyuan.plugmc.cloudmachine.core;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 纯 Java 生产结算：只认调用方传入的全局小时与输入/输出仓库。
 * 每次 settle 最多只结算一个当前小时：输入不足 -> 整批不作，不欠账；输出放不下 -> 不扣输入、不改余数且不补发；
 * 成功才扣输入、加输出、更新余数并推进 lastSettledHour。余数按物品分别存储，向下取整发放。
 * <p>同一物品同时出现在输入与输出时，两路小数余数各自独立，分别保存在 {@code "@input:" + item}
 * 与 {@code "@output:" + item} 键下；其余物品的余数仍直接以物品 ID 为键。</p>
 */
public final class ProductionEngine {
	public enum Outcome { SETTLED, MISSING_INPUT, OUTPUT_FULL, ALREADY_DONE, NOT_RUNNING }
	public record Result(Outcome outcome, Map<String, Long> consumed, Map<String, Long> produced, String detail) {}

	public interface CallState {
		boolean isRunning();
		long lastSettledHour();
		void setLastSettledHour(long hour);
		Map<String, Long> inputStock();
		Map<String, Long> outputStock();
		long inputCapacity();
		long outputCapacity();
		Map<String, Long> remainders();
	}

	private static final String SHARED_INPUT_PREFIX = "@input:";
	private static final String SHARED_OUTPUT_PREFIX = "@output:";

	private record HourSlice(long amount, long remainder) {}

	private ProductionEngine() {}

	/**
	 * 结算全局时钟的 {@code hour} 这一小时。即使 {@code hour > lastSettledHour + 1}，也只结算这一小时并把
	 * lastSettledHour 直接设为 {@code hour}，漏掉的中间小时永不补发。
	 * 所有库存、余数、时钟修改都只在 SETTLED 路径发生。
	 */
	public static Result settle(MachineContract contract, CallState call, long hour) {
		Objects.requireNonNull(contract, "contract");
		Objects.requireNonNull(call, "call");
		if (!call.isRunning()) return new Result(Outcome.NOT_RUNNING, Map.of(), Map.of(), "调用已停止");
		long lastSettledHour = call.lastSettledHour();
		if (hour <= lastSettledHour) return new Result(Outcome.ALREADY_DONE, Map.of(), Map.of(), "该小时已结算");

		Map<String, Long> remainders = call.remainders();
		Map<String, Long> newRemainders = new LinkedHashMap<>(remainders);
		Map<String, Long> requiredInputs = new LinkedHashMap<>();
		Map<String, Long> producedOutputs = new LinkedHashMap<>();

		for (Map.Entry<String, Rate> entry : contract.inputs().entrySet()) {
			String item = entry.getKey();
			String remainderKey = contract.outputs().containsKey(item) ? SHARED_INPUT_PREFIX + item : item;
			HourSlice slice = hourSlice(entry.getValue(), remainders.getOrDefault(remainderKey, 0L));
			newRemainders.put(remainderKey, slice.remainder());
			if (slice.amount() > 0) requiredInputs.put(item, slice.amount());
		}
		for (Map.Entry<String, Rate> entry : contract.outputs().entrySet()) {
			String item = entry.getKey();
			String remainderKey = contract.inputs().containsKey(item) ? SHARED_OUTPUT_PREFIX + item : item;
			HourSlice slice = hourSlice(entry.getValue(), remainders.getOrDefault(remainderKey, 0L));
			newRemainders.put(remainderKey, slice.remainder());
			if (slice.amount() > 0) producedOutputs.put(item, slice.amount());
		}

		Map<String, Long> inputStock = call.inputStock();
		for (Map.Entry<String, Long> need : requiredInputs.entrySet()) {
			long have = inputStock.getOrDefault(need.getKey(), 0L);
			if (have < need.getValue()) {
				return new Result(Outcome.MISSING_INPUT, Map.of(), Map.of(), need.getKey());
			}
		}

		// inputStock 正常不超过 inputCapacity；超出属于外部数据异常，不能反过来阻止扣料。
		// 容量只检查输出总量：现有全部产出 + 本小时全部产出，放不下就整批不结算。
		Map<String, Long> outputStock = call.outputStock();
		BigInteger outputTotal = positiveTotal(outputStock);
		for (long amount : producedOutputs.values()) outputTotal = outputTotal.add(BigInteger.valueOf(amount));
		if (outputTotal.compareTo(BigInteger.valueOf(call.outputCapacity())) > 0) {
			return new Result(Outcome.OUTPUT_FULL, Map.of(), Map.of(), "仓库容量不足");
		}

		for (Map.Entry<String, Long> need : requiredInputs.entrySet()) {
			long have = inputStock.getOrDefault(need.getKey(), 0L);
			inputStock.put(need.getKey(), Math.subtractExact(have, need.getValue()));
		}
		for (Map.Entry<String, Long> give : producedOutputs.entrySet()) {
			long have = outputStock.getOrDefault(give.getKey(), 0L);
			outputStock.put(give.getKey(), Math.addExact(have, give.getValue()));
		}
		remainders.clear();
		remainders.putAll(newRemainders);
		call.setLastSettledHour(hour);
		return new Result(Outcome.SETTLED, java.util.Collections.unmodifiableMap(requiredInputs), java.util.Collections.unmodifiableMap(producedOutputs), "");
	}

	/** 取 rate 的整数部分，再连同该物品的历史余数向下取整；新余数也在此归约。 */
	private static HourSlice hourSlice(Rate rate, long previousRemainder) {
		if (previousRemainder < 0) throw new IllegalArgumentException("余数不能为负");
		BigInteger sum = BigInteger.valueOf(previousRemainder).add(BigInteger.valueOf(rate.numerator % rate.denominator));
		BigInteger[] divided = sum.divideAndRemainder(BigInteger.valueOf(rate.denominator));
		long amount = BigInteger.valueOf(rate.integerPart()).add(divided[0]).longValueExact();
		return new HourSlice(amount, divided[1].longValueExact());
	}

	private static BigInteger positiveTotal(Map<String, Long> stock) {
		BigInteger total = BigInteger.ZERO;
		for (long amount : stock.values()) {
			if (amount > 0) total = total.add(BigInteger.valueOf(amount));
		}
		return total;
	}
}
