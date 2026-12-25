package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.xiyuan.plugmc.cloudmachine.core.ProductionEngine.Outcome.ALREADY_DONE;
import static com.xiyuan.plugmc.cloudmachine.core.ProductionEngine.Outcome.MISSING_INPUT;
import static com.xiyuan.plugmc.cloudmachine.core.ProductionEngine.Outcome.NOT_RUNNING;
import static com.xiyuan.plugmc.cloudmachine.core.ProductionEngine.Outcome.OUTPUT_FULL;
import static com.xiyuan.plugmc.cloudmachine.core.ProductionEngine.Outcome.SETTLED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionEngineTest {
	private static Map<String, Rate> rates(String item, String rate) {
		Map<String, Rate> map = new LinkedHashMap<>();
		map.put(item, Rate.parse(rate));
		return map;
	}

	private static Map<String, Rate> rates(String item1, String rate1, String item2, String rate2) {
		Map<String, Rate> map = rates(item1, rate1);
		map.put(item2, Rate.parse(rate2));
		return map;
	}

	private static ProductionEngine.Result settle(MachineContract contract, FakeCall call, long hour) {
		return ProductionEngine.settle(contract, call, hour);
	}

	private static void assertRejectedWithoutMutation(ProductionEngine.Outcome expected, ProductionEngine.Result result,
			FakeCall call, FakeCall.Snapshot before) {
		assertEquals(expected, result.outcome());
		assertTrue(result.consumed().isEmpty(), "被拒绝时 consumed 应为空");
		assertTrue(result.produced().isEmpty(), "被拒绝时 produced 应为空");
		assertEquals(before, call.snapshot(), "失败路径不得改动库存、余数、时钟或容量配置");
	}

	@Test
	void oneHundredThirdsPerHourAccumulatesToExactlyOneHundredInThreeHours() {
		MachineContract contract = new MachineContract(rates("ore", "100/3"), rates("ingot", "100/3"));
		FakeCall call = new FakeCall().input("ore", 100).capacities(100, 100).at(0);
		long[] amounts = {33, 33, 34};
		long cumulative = 0;
		for (int i = 0; i < amounts.length; i++) {
			long hour = i + 1;
			ProductionEngine.Result result = settle(contract, call, hour);
			assertEquals(SETTLED, result.outcome());
			assertEquals(Map.of("ore", amounts[i]), result.consumed());
			assertEquals(Map.of("ingot", amounts[i]), result.produced());
			cumulative += amounts[i];
			assertEquals(hour, call.lastSettledHour());
			assertEquals(100 - cumulative, call.inputStock().get("ore"));
			assertEquals(cumulative, call.outputStock().get("ingot"));
			long expectedRemainder = i == 0 ? 1 : (i == 1 ? 2 : 0);
			assertEquals(expectedRemainder, call.remainders().get("ore"));
			assertEquals(expectedRemainder, call.remainders().get("ingot"));
		}
		assertEquals(100, cumulative);
		assertEquals(0L, call.inputStock().get("ore"));
		assertEquals(100L, call.outputStock().get("ingot"));
		assertEquals(100L, call.outputStock().get("ingot"));
	}

	@Test
	void fractionalRemaindersAccumulateEvenWhenAnHourDemandsNothingYet() {
		MachineContract contract = new MachineContract(rates("ore", "1/2"), rates("ingot", "1/2"));
		FakeCall call = new FakeCall().input("ore", 5).capacities(5, 5).at(0);

		ProductionEngine.Result first = settle(contract, call, 1);
		assertEquals(SETTLED, first.outcome());
		assertTrue(first.consumed().isEmpty(), "不足 1 个的输入本小时不扣，也不返回 0 项");
		assertTrue(first.produced().isEmpty(), "不足 1 个的产出本小时不发，也不返回 0 项");
		assertEquals(5L, call.inputStock().get("ore"));
		assertTrue(call.outputStock().isEmpty());
		assertEquals(1L, call.remainders().get("ore"));
		assertEquals(1L, call.remainders().get("ingot"));
		assertEquals(1L, call.lastSettledHour());

		ProductionEngine.Result second = settle(contract, call, 2);
		assertEquals(SETTLED, second.outcome());
		assertEquals(Map.of("ore", 1L), second.consumed());
		assertEquals(Map.of("ingot", 1L), second.produced());
		assertEquals(4L, call.inputStock().get("ore"));
		assertEquals(1L, call.outputStock().get("ingot"));
		assertEquals(0L, call.remainders().get("ore"));
		assertEquals(0L, call.remainders().get("ingot"));
		assertEquals(2L, call.lastSettledHour());
	}

	@Test
	void missingInputRollsBackWholeBatchAndRefillNeverPaysForTheStoppedHour() {
		MachineContract contract = new MachineContract(rates("ore", "5/2"), rates("ingot", "5/2"));
		FakeCall call = new FakeCall().input("ore", 4).capacities(4, 100).at(0);

		ProductionEngine.Result first = settle(contract, call, 1);
		assertEquals(SETTLED, first.outcome());
		assertEquals(Map.of("ore", 2L), first.consumed());
		assertEquals(Map.of("ingot", 2L), first.produced());
		assertEquals(2L, call.inputStock().get("ore"));
		assertEquals(2L, call.outputStock().get("ingot"));

		FakeCall.Snapshot beforeFailure = call.snapshot();
		ProductionEngine.Result missing = settle(contract, call, 2);
		assertRejectedWithoutMutation(MISSING_INPUT, missing, call, beforeFailure);
		assertEquals("ore", missing.detail());
		assertEquals(2L, call.inputStock().get("ore"));
		assertEquals(1L, call.remainders().get("ore"));
		assertEquals(1L, call.remainders().get("ingot"));
		assertEquals(1L, call.lastSettledHour());

		call.input("ore", 3);
		ProductionEngine.Result afterRefill = settle(contract, call, 3);
		assertEquals(SETTLED, afterRefill.outcome());
		assertEquals(Map.of("ore", 3L), afterRefill.consumed(), "只付当前小时 3 个，不补第 2 小时的缺口");
		assertEquals(Map.of("ingot", 3L), afterRefill.produced(), "只发当前一小时 3 个，不欠账、不补发");
		assertEquals(2L, call.inputStock().get("ore"));
		assertEquals(5L, call.outputStock().get("ingot"));
		assertEquals(0L, call.remainders().get("ore"));
		assertEquals(0L, call.remainders().get("ingot"));
		assertEquals(3L, call.lastSettledHour());

		ProductionEngine.Result nextHour = settle(contract, call, 4);
		assertEquals(SETTLED, nextHour.outcome());
		assertEquals(Map.of("ore", 2L), nextHour.consumed());
		assertEquals(Map.of("ingot", 2L), nextHour.produced());
		assertEquals(0L, call.inputStock().get("ore"));
		assertEquals(7L, call.outputStock().get("ingot"));
		assertEquals(1L, call.remainders().get("ore"));
		assertEquals(1L, call.remainders().get("ingot"));
		assertEquals(4L, call.lastSettledHour());
	}

	@Test
	void outputCapacityBlocksWholeBatchLeavesInputUntouchedAndOnlySettlesCurrentHourLater() {
		MachineContract contract = new MachineContract(rates("ore", "2"), rates("ingot", "3"));
		// inputStock 100 已高过 inputCapacity 50：这是外部数据异常，不能反过来阻止扣料。
		FakeCall call = new FakeCall().input("ore", 100).output("ingot", 6).capacities(50, 8).at(0);

		FakeCall.Snapshot initial = call.snapshot();
		ProductionEngine.Result full = settle(contract, call, 1);
		assertRejectedWithoutMutation(OUTPUT_FULL, full, call, initial);
		assertEquals(0L, call.lastSettledHour());
		assertEquals(100L, call.inputStock().get("ore"));

		call.output("ingot", -4); // 腾空间到 2，只够放当前第 1 小时的 3 个
		ProductionEngine.Result settled = settle(contract, call, 1);
		assertEquals(SETTLED, settled.outcome());
		assertEquals(Map.of("ore", 2L), settled.consumed());
		assertEquals(Map.of("ingot", 3L), settled.produced());
		assertEquals(98L, call.inputStock().get("ore"), "超 inputCapacity 的数据异常不阻止扣料");
		assertEquals(5L, call.outputStock().get("ingot"));
		assertEquals(1L, call.lastSettledHour());

		ProductionEngine.Result second = settle(contract, call, 2);
		assertEquals(SETTLED, second.outcome());
		assertEquals(96L, call.inputStock().get("ore"));
		assertEquals(8L, call.outputStock().get("ingot"));
		assertEquals(2L, call.lastSettledHour());

		FakeCall.Snapshot beforeThird = call.snapshot();
		ProductionEngine.Result third = settle(contract, call, 3);
		assertRejectedWithoutMutation(OUTPUT_FULL, third, call, beforeThird);
		assertEquals(2L, call.lastSettledHour());

		call.outputStock().clear(); // 停机期间腾空仓库，接着全局时钟已到 6
		ProductionEngine.Result afterGap = settle(contract, call, 6);
		assertEquals(SETTLED, afterGap.outcome());
		assertEquals(Map.of("ore", 2L), afterGap.consumed());
		assertEquals(Map.of("ingot", 3L), afterGap.produced(), "只发当前一小时，绝不补第 3/4/5 小时");
		assertEquals(94L, call.inputStock().get("ore"));
		assertEquals(3L, call.outputStock().get("ingot"));
		assertEquals(6L, call.lastSettledHour());

		FakeCall.Snapshot afterGapSnapshot = call.snapshot();
		ProductionEngine.Result repeated = settle(contract, call, 6);
		assertEquals(ALREADY_DONE, repeated.outcome());
		assertEquals(afterGapSnapshot, call.snapshot());
	}

	@Test
	void multipleInputsAndOutputsSettleAllOrNothing() {
		MachineContract contract = new MachineContract(
				rates("ore", "3/2", "coal", "5/4"),
				rates("ingot", "5/2", "slag", "7/4"));
		FakeCall call = new FakeCall().input("ore", 10).output("slag", 3).capacities(100, 4).at(0);

		FakeCall.Snapshot beforeMissing = call.snapshot();
		ProductionEngine.Result missing = settle(contract, call, 1);
		assertRejectedWithoutMutation(MISSING_INPUT, missing, call, beforeMissing);
		assertEquals("coal", missing.detail());

		call.input("coal", 3);
		FakeCall.Snapshot beforeFull = call.snapshot();
		ProductionEngine.Result full = settle(contract, call, 1);
		assertRejectedWithoutMutation(OUTPUT_FULL, full, call, beforeFull);
		assertEquals(10L, call.inputStock().get("ore"), "任一产出放不下时，其他输入也不能先被扣");
		assertEquals(3L, call.inputStock().get("coal"));

		call.outputCapacity = 20;
		ProductionEngine.Result first = settle(contract, call, 1);
		assertEquals(SETTLED, first.outcome());
		assertEquals(Map.of("ore", 1L, "coal", 1L), first.consumed());
		assertEquals(Map.of("ingot", 2L, "slag", 1L), first.produced());
		assertEquals(9L, call.inputStock().get("ore"));
		assertEquals(2L, call.inputStock().get("coal"));
		assertEquals(2L, call.outputStock().get("ingot"));
		assertEquals(4L, call.outputStock().get("slag"));
		assertEquals(1L, call.remainders().get("ore"));
		assertEquals(1L, call.remainders().get("coal"));
		assertEquals(1L, call.remainders().get("ingot"));
		assertEquals(3L, call.remainders().get("slag"));
		assertEquals(1L, call.lastSettledHour());

		ProductionEngine.Result second = settle(contract, call, 2);
		assertEquals(SETTLED, second.outcome());
		assertEquals(Map.of("ore", 2L, "coal", 1L), second.consumed());
		assertEquals(Map.of("ingot", 3L, "slag", 2L), second.produced());
		assertEquals(7L, call.inputStock().get("ore"));
		assertEquals(1L, call.inputStock().get("coal"));
		assertEquals(5L, call.outputStock().get("ingot"));
		assertEquals(6L, call.outputStock().get("slag"));
		assertEquals(0L, call.remainders().get("ore"));
		assertEquals(2L, call.remainders().get("coal"));
		assertEquals(0L, call.remainders().get("ingot"));
		assertEquals(2L, call.remainders().get("slag"));
		assertEquals(2L, call.lastSettledHour());
	}

	@Test
	void callsHaveIndependentStocksCapacityAndRemainders() {
		MachineContract contract = new MachineContract(rates("ore", "3/2"), rates("ingot", "3/2"));
		FakeCall a = new FakeCall().input("ore", 10).capacities(10, 3).at(0);
		FakeCall b = new FakeCall().input("ore", 10).capacities(10, 2).at(0);

		ProductionEngine.Result a1 = settle(contract, a, 1);
		ProductionEngine.Result b1 = settle(contract, b, 1);
		assertEquals(SETTLED, a1.outcome());
		assertEquals(SETTLED, b1.outcome());
		assertEquals(9L, a.inputStock().get("ore"));
		assertEquals(9L, b.inputStock().get("ore"));
		assertEquals(1L, a.outputStock().get("ingot"));
		assertEquals(1L, b.outputStock().get("ingot"));
		assertEquals(1L, a.remainders().get("ore"));
		assertEquals(1L, b.remainders().get("ore"));

		ProductionEngine.Result a2 = settle(contract, a, 2);
		assertEquals(SETTLED, a2.outcome(), "a 的输出容量 3 足够装下 1 + 2");
		assertEquals(7L, a.inputStock().get("ore"));
		assertEquals(3L, a.outputStock().get("ingot"));
		assertEquals(0L, a.remainders().get("ore"));
		assertEquals(0L, a.remainders().get("ingot"));
		assertEquals(2L, a.lastSettledHour());

		FakeCall.Snapshot bBefore = b.snapshot();
		ProductionEngine.Result bFull = settle(contract, b, 2);
		assertRejectedWithoutMutation(OUTPUT_FULL, bFull, b, bBefore);
		assertEquals(9L, b.inputStock().get("ore"), "a 仓库再多也不能替 b 扣料");
		assertEquals(1L, b.outputStock().get("ingot"));
		assertEquals(1L, b.remainders().get("ore"));
		assertEquals(1L, b.lastSettledHour());

		b.outputCapacity = 3;
		ProductionEngine.Result b2 = settle(contract, b, 2);
		assertEquals(SETTLED, b2.outcome());
		assertEquals(7L, b.inputStock().get("ore"));
		assertEquals(3L, b.outputStock().get("ingot"));
		assertEquals(0L, b.remainders().get("ore"));
		assertEquals(2L, b.lastSettledHour());
		assertEquals(Map.of("ore", 7L), a.inputStock());
		assertEquals(Map.of("ingot", 3L), a.outputStock());
	}

	@Test
	void sameGlobalHourDrivesEveryCallButEachCallTracksItsOwnLastSettledHour() {
		MachineContract contract = new MachineContract(rates("ore", "2"), rates("ingot", "2"));
		FakeCall alreadyAtFour = new FakeCall().input("ore", 100).at(4);
		FakeCall neverSettled = new FakeCall().input("ore", 100).at(0);

		long globalHour = 5;
		ProductionEngine.Result a = settle(contract, alreadyAtFour, globalHour);
		ProductionEngine.Result b = settle(contract, neverSettled, globalHour);
		assertEquals(SETTLED, a.outcome());
		assertEquals(SETTLED, b.outcome());
		assertEquals(Map.of("ore", 2L), a.consumed());
		assertEquals(Map.of("ore", 2L), b.consumed(), "从 0 直接到 5 也只结算这一个全局小时");
		assertEquals(Map.of("ingot", 2L), a.produced());
		assertEquals(Map.of("ingot", 2L), b.produced());
		assertEquals(98L, alreadyAtFour.inputStock().get("ore"));
		assertEquals(98L, neverSettled.inputStock().get("ore"));
		assertEquals(5L, alreadyAtFour.lastSettledHour());
		assertEquals(5L, neverSettled.lastSettledHour());

		FakeCall.Snapshot aAfterFive = alreadyAtFour.snapshot();
		ProductionEngine.Result again = settle(contract, alreadyAtFour, globalHour);
		assertEquals(ALREADY_DONE, again.outcome(), "全局小时未推进，a 不能再结算一次");
		assertEquals(aAfterFive, alreadyAtFour.snapshot());

		ProductionEngine.Result early = settle(contract, neverSettled, 4);
		assertEquals(ALREADY_DONE, early.outcome());

		ProductionEngine.Result aNext = settle(contract, alreadyAtFour, 6);
		assertEquals(SETTLED, aNext.outcome());
		assertEquals(4L, alreadyAtFour.outputStock().get("ingot"));
		assertEquals(6L, alreadyAtFour.lastSettledHour());
		assertEquals(98L, neverSettled.inputStock().get("ore"), "a 在全局第 6 小时的结算不影响 b");
		assertEquals(2L, neverSettled.outputStock().get("ingot"));
		assertEquals(5L, neverSettled.lastSettledHour());

		ProductionEngine.Result bNext = settle(contract, neverSettled, 6);
		assertEquals(SETTLED, bNext.outcome());
		assertEquals(96L, neverSettled.inputStock().get("ore"));
		assertEquals(4L, neverSettled.outputStock().get("ingot"));
		assertEquals(6L, neverSettled.lastSettledHour());
		assertEquals(96L, alreadyAtFour.inputStock().get("ore"));
	}

	@Test
	void largeHourGapSettlesOnlyOneHourAndOldHoursAreAlreadyDone() {
		MachineContract contract = new MachineContract(rates("ore", "3/2"), rates("ingot", "3/2"));
		FakeCall call = new FakeCall().input("ore", 100).capacities(100, 100).at(0);

		ProductionEngine.Result atTen = settle(contract, call, 10);
		assertEquals(SETTLED, atTen.outcome());
		assertEquals(Map.of("ore", 1L), atTen.consumed(), "只算第 10 小时：1 个，其余 9 小时不补");
		assertEquals(Map.of("ingot", 1L), atTen.produced());
		assertEquals(99L, call.inputStock().get("ore"));
		assertEquals(1L, call.outputStock().get("ingot"));
		assertEquals(1L, call.remainders().get("ore"));
		assertEquals(1L, call.remainders().get("ingot"));
		assertEquals(10L, call.lastSettledHour());

		ProductionEngine.Result atEleven = settle(contract, call, 11);
		assertEquals(SETTLED, atEleven.outcome());
		assertEquals(Map.of("ore", 2L), atEleven.consumed());
		assertEquals(Map.of("ingot", 2L), atEleven.produced());
		assertEquals(97L, call.inputStock().get("ore"));
		assertEquals(3L, call.outputStock().get("ingot"));
		assertEquals(0L, call.remainders().get("ore"));
		assertEquals(0L, call.remainders().get("ingot"));

		ProductionEngine.Result atTwenty = settle(contract, call, 20);
		assertEquals(SETTLED, atTwenty.outcome());
		assertEquals(Map.of("ore", 1L), atTwenty.consumed());
		assertEquals(Map.of("ingot", 1L), atTwenty.produced());
		assertEquals(96L, call.inputStock().get("ore"));
		assertEquals(4L, call.outputStock().get("ingot"));
		assertEquals(20L, call.lastSettledHour());

		FakeCall.Snapshot beforeOld = call.snapshot();
		ProductionEngine.Result atNineteen = settle(contract, call, 19);
		assertEquals(ALREADY_DONE, atNineteen.outcome());
		assertEquals(beforeOld, call.snapshot());
	}

	@Test
	void stoppedCallAndNonFutureHoursNeverTouchState() {
		MachineContract contract = new MachineContract(rates("ore", "2"), rates("ingot", "2"));
		// 没料、容量为 0：若没有先检查 NOT_RUNNING/ALREADY_DONE，就会进入缺料或满仓分支。
		FakeCall call = new FakeCall().capacities(0, 0).at(5).remainder("ore", 1);
		call.stopped();
		FakeCall.Snapshot stopped = call.snapshot();
		ProductionEngine.Result notRunning = settle(contract, call, 6);
		assertRejectedWithoutMutation(NOT_RUNNING, notRunning, call, stopped);

		call.running = true;
		FakeCall.Snapshot runningAtFive = call.snapshot();
		ProductionEngine.Result sameHour = settle(contract, call, 5);
		assertRejectedWithoutMutation(ALREADY_DONE, sameHour, call, runningAtFive);

		ProductionEngine.Result olderHour = settle(contract, call, 4);
		assertRejectedWithoutMutation(ALREADY_DONE, olderHour, call, runningAtFive);

		ProductionEngine.Result future = settle(contract, call, 6);
		assertEquals(MISSING_INPUT, future.outcome());
		assertEquals(runningAtFive, call.snapshot());
	}
}
