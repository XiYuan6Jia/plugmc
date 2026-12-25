package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerificationLedgerTest {
	@Test
	void keepsExistingNetChangeAndNetProductionBehaviour() {
		VerificationLedger ledger = new VerificationLedger();
		ledger.recordInitial("ore", 100);
		ledger.recordInput("ore", 30);
		ledger.recordOutput("ingot", 200);
		ledger.recordOutput("slag", 5);

		Map<String, Long> finalInventory = Map.of("ore", 40L, "dust", 3L);
		Map<String, Long> net = ledger.netChange(finalInventory);
		assertEquals(-90L, net.get("ore"));
		assertEquals(200L, net.get("ingot"));
		assertEquals(5L, net.get("slag"));
		assertEquals(3L, net.get("dust"));
		assertEquals(Map.of("ingot", 200L, "slag", 5L, "dust", 3L), ledger.netProduction(finalInventory));

		VerificationLedger balanced = new VerificationLedger();
		balanced.recordInitial("stone", 10);
		assertEquals(0L, balanced.netChange(Map.of("stone", 10L)).get("stone"));
		assertTrue(balanced.netProduction(Map.of("stone", 10L)).isEmpty());
	}

	@Test
	void perHourMapsSignedNetChangeToExactInputAndOutputRates() {
		Map<String, Long> net = new LinkedHashMap<>();
		net.put("ore", -100L);
		net.put("ingot", 100L);
		net.put("unused", 20L);
		net.put("catalyst", 0L);

		VerificationLedger.HourlyRates rates = VerificationLedger.perHour(net, 3);
		assertEquals(Map.of("ore", new Rate(100, 3)), rates.inputs());
		assertEquals(Map.of("ingot", new Rate(100, 3), "unused", new Rate(20, 3)), rates.outputs());
		assertEquals("100/3", rates.inputs().get("ore").toString());
		assertEquals("20/3", rates.outputs().get("unused").toString());
		assertFalse(rates.inputs().containsKey("catalyst"), "净变化 0 不产生输入速率");
		assertFalse(rates.outputs().containsKey("catalyst"), "净变化 0 不产生产出速率");
		assertFalse(rates.outputs().containsKey("ore"));
		assertFalse(rates.inputs().containsKey("ingot"));
	}

	@Test
	void perHourReducesFractionalRatesWithoutRounding() {
		VerificationLedger.HourlyRates rates = VerificationLedger.perHour(
				Map.of("water", -90L, "steam", 120L, "heat", -7L), 12);
		assertEquals(new Rate(15, 2), rates.inputs().get("water"));
		assertEquals("15/2", rates.inputs().get("water").toString());
		assertEquals(new Rate(7, 12), rates.inputs().get("heat"));
		assertEquals(Rate.of(10), rates.outputs().get("steam"));
		assertEquals("10", rates.outputs().get("steam").toString());
	}

	@Test
	void hourlyRatesUsesLedgerNetChangeAndConvertsDirectlyToContract() {
		VerificationLedger ledger = new VerificationLedger();
		ledger.recordInitial("ore", 100);
		ledger.recordOutput("ingot", 100);
		ledger.recordInput("water", 30);
		ledger.recordInitial("coal", 25);
		ledger.recordInput("coal", 5);

		// 最终库存全空：ore 0+0-100-0=-100；ingot 0+100-0-0=100；water 0+0-0-30=-30；coal 0+0-25-5=-30。
		VerificationLedger.HourlyRates rates = ledger.hourlyRates(Map.of(), 3);
		assertEquals(new Rate(100, 3), rates.inputs().get("ore"));
		assertEquals(new Rate(10, 1), rates.inputs().get("water"));
		assertEquals(new Rate(10, 1), rates.inputs().get("coal"));
		assertEquals(new Rate(100, 3), rates.outputs().get("ingot"));
		assertEquals(3, rates.inputs().size());
		assertEquals(1, rates.outputs().size());

		MachineContract contract = rates.toContract();
		assertEquals(rates.inputs(), contract.inputs());
		assertEquals(rates.outputs(), contract.outputs());
		assertEquals("100/3", contract.outputs().get("ingot").toString());
		assertFalse(contract.producesNothing());
	}

	@Test
	void verifiedFractionsDriveThreeHourlySettlementsToExactlyOneHundred() {
		VerificationLedger ledger = new VerificationLedger();
		ledger.recordInitial("ore", 100);
		ledger.recordOutput("ingot", 100);
		VerificationLedger.HourlyRates rates = ledger.hourlyRates(Map.of(), 3);
		MachineContract contract = rates.toContract();
		FakeCall call = new FakeCall().input("ore", 100).capacities(100, 100).at(0);

		long totalConsumed = 0;
		long totalProduced = 0;
		for (long hour = 1; hour <= 3; hour++) {
			ProductionEngine.Result result = ProductionEngine.settle(contract, call, hour);
			assertEquals(ProductionEngine.Outcome.SETTLED, result.outcome());
			totalConsumed += result.consumed().get("ore");
			totalProduced += result.produced().get("ingot");
			assertEquals(totalConsumed, totalProduced);
		}
		assertEquals(100L, totalConsumed);
		assertEquals(100L, totalProduced);
		assertEquals(0L, call.inputStock().get("ore"));
		assertEquals(100L, call.outputStock().get("ingot"));
		assertEquals(3L, call.lastSettledHour());
		assertEquals(0L, call.remainders().get("ore"));
		assertEquals(0L, call.remainders().get("ingot"));
	}

	@Test
	void perHourRejectsNonPositiveHoursAndNullValues() {
		assertThrows(IllegalArgumentException.class, () -> VerificationLedger.perHour(Map.of("x", 1L), 0));
		assertThrows(IllegalArgumentException.class, () -> VerificationLedger.perHour(Map.of("x", 1L), -3));
		assertThrows(IllegalArgumentException.class, () -> VerificationLedger.perHour(null, 1));
		Map<String, Long> withNull = new HashMap<>();
		withNull.put("x", null);
		assertThrows(IllegalArgumentException.class, () -> VerificationLedger.perHour(withNull, 1));
		assertThrows(IllegalArgumentException.class, () -> new VerificationLedger().hourlyRates(Map.of(), 0));

		VerificationLedger.HourlyRates empty = VerificationLedger.perHour(Map.of(), 1);
		assertTrue(empty.inputs().isEmpty());
		assertTrue(empty.outputs().isEmpty());
		assertTrue(empty.toContract().producesNothing());
	}
}
