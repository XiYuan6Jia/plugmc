package com.xiyuan.plugmc.hub;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SightseeingJumpTest {
	@Test void groundedTapHasOneShortWindow() {
		assertFalse(SightseeingJump.doubleTap(null, 11));
		assertTrue(SightseeingJump.doubleTap(3, 11));
		assertFalse(SightseeingJump.doubleTap(3, 12));
		assertTrue(SightseeingJump.inside(150, -150, 150));
		assertFalse(SightseeingJump.inside(288, 0, 150));
	}

	@Test void pitchAndBounds() {
		var at = new Location(null, .5, 66, 0, 0, 0);
		var forward = SightseeingJump.impulse(at, 150);
		assertTrue(forward.getZ() > 1);
		at.setPitch(-90);
		var high = SightseeingJump.impulse(at, 150);
		assertTrue(high.getY() > forward.getY());
		assertEquals(0, high.getZ());
		at.setPitch(0);
		at.setZ(149);
		assertEquals(0, SightseeingJump.impulse(at,150).getZ());
	}
}
