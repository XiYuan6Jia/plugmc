package com.xiyuan.plugmc.arcade;

import org.junit.jupiter.api.Test;
import static com.xiyuan.plugmc.arcade.PumpkinCore.Upgrade.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinCoreTest {
	@Test void incomeKeepsElapsedTimeAndPaysOnce() {
		var core = new PumpkinCore();
		assertEquals(0, core.pay(198));
		assertEquals(2, core.pay(200));
		assertEquals(0, core.pay(200));
		assertEquals(0, core.pay(360));
		assertTrue(core.upgrade(SPEED, 0, cost -> cost == 60));
		assertTrue(core.upgrade(YIELD, 0, cost -> cost == 45));
		assertEquals(4, core.pay(362));
		assertEquals(0, core.pay(364));
		assertEquals(4, core.pay(522));
	}

	@Test void staleClicksAndMaxLevelCannotChargeTeam() {
		var core = new PumpkinCore();
		for (var key : PumpkinCore.Upgrade.values()) {
			assertFalse(core.upgrade(key, 0, cost -> false));
			for (int i = 0; i < 3; i++) {
				int expected = key.price * (i + 1);
				assertTrue(core.upgrade(key, i, cost -> cost == expected));
				assertFalse(core.upgrade(key, i, cost -> fail("stale purchase")));
			}
			assertFalse(core.upgrade(key, 3, cost -> fail("over cap")));
		}
		assertEquals(8, core.amount());
		assertEquals(5, core.seconds());
		assertEquals(2, new PumpkinCore().amount());
	}

	@Test void everyAttackTowerScalesAtEveryTier() {
		for (var tower : Defence.Tower.values()) {
			if (tower == Defence.Tower.AURA) continue;
			for (int tier = 1; tier <= 3; tier++) {
				var core = new PumpkinCore();
				int ticks = tower.ticks(tier);
				for (int level = 0; level <= 3; level++) {
					assertEquals(1 + .2 * level, ticks / core.interval(ticks), 1e-6);
					if (level < 3) assertTrue(core.upgrade(HASTE, level, cost -> true));
				}
			}
		}
	}
}
