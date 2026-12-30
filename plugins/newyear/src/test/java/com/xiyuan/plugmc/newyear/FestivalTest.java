package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class FestivalTest {
	@Test void shanghaiMidnightAndRestart() {
		long t = Instant.parse("2026-12-31T16:00:00Z").toEpochMilli();
		assertEquals(t, FestivalClock.MIDNIGHT);
		assertFalse(FestivalClock.live(t - 600001));
		assertTrue(FestivalClock.live(t - 600000));
		assertFalse(FestivalClock.canRehearse(t - 610000));
		assertEquals(-1, FestivalClock.beat(-1));
		assertEquals(0, FestivalClock.beat(249));
		assertEquals(124, FestivalClock.beat(31000));
		assertTrue(FestivalClock.live(t + 59999));
		assertFalse(FestivalClock.live(t + 65000));
		assertTrue(FestivalClock.canRehearse(t + 65000));
	}

	@Test void safeLaunchAreaAndFinale() {
		int total = 0;
		for (int beat = 0; beat < 260; beat++) {
			var shots = FireworkScore.shots(beat);
			assertTrue(shots.size() <= 5);
			for (var shot : shots) {
				assertTrue(Math.abs(shot.x()) <= 20 && shot.y() > 15 && shot.z() >= -25 && shot.z() <= 2);
				total++;
			}
		}
		assertEquals(174, total);
		assertEquals(5, FireworkScore.shots(236).size());
	}

	@Test void fourExitsAndFountainAreClear() {
		var plan = new LanternMarket();
		for (var p : plan.blocks.keySet()) {
			int a = Math.max(Math.abs(p.x()), Math.abs(p.z()));
			int b = Math.min(Math.abs(p.x()), Math.abs(p.z()));
			assertTrue(a < 24);
			assertFalse(p.h() >= 1 && p.h() <= 2 && b <= 3);
			assertFalse(a * a + b * b <= 36 && p.h() < 10);
		}
		assertEquals(24, plan.plaques.size());
	}
}
