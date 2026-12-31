package com.xiyuan.plugmc.arcade;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupplyClockTest {
	@Test void noOpeningLootOrOffCycleDrops() {
		for (int seconds : new int[]{3, 5, 8}) {
			var clock = new SupplyClock(seconds * 20);
			assertEquals(seconds, clock.seconds(0));
			int center = 0;
			for (int tick = 0; tick <= 2400; tick++) {
				assertEquals(tick > 0 && tick % (seconds * 20) == 0, clock.due(tick));
				if (clock.central(tick)) {
					assertTrue(clock.due(tick));
					center++;
				}
			}
			assertEquals(12, center);
		}
	}
}
