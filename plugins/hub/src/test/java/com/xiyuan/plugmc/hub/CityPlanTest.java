package com.xiyuan.plugmc.hub;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class CityPlanTest {
	private static final CityPlan CITY = new CityPlan();

	@Test
	void keepRoutesClear() {
		for (var stop : GrandCity.Stop.values()) {
			int h = stop.height();
			assertNotNull(CITY.at(stop.x, h, stop.z), stop.title);
			assertNull(CITY.at(stop.x, h + 1, stop.z), stop.title);
			assertNull(CITY.at(stop.x, h + 2, stop.z), stop.title);
		}
		for (int h = 1; h <= CityPlan.HEIGHT; h++) assertNull(CITY.at(0, h, 0));
		for (int i = 0; i < 24; i++)
			for (int dx = 0; dx < 5; dx++)
				for (int dz = 0; dz < 3; dz++)
					for (int h = 1; h <= 4; h++)
						assertNull(CITY.at(-104 + i % 6 * 10 + dx, h, i / 6 * 10 + dz));
	}

	@Test
	void southernApproach() {
		for (int z = 127; z >= 73; z--) {
			assertNotNull(CITY.at(0, 0, z));
			assertNull(CITY.at(0, 1, z));
			assertNull(CITY.at(0, 2, z));
		}
		for (var sign : java.util.List.of(CityPlan.BELL_NORTH, CityPlan.BELL_SOUTH)) {
			assertEquals(1, CITY.signs.stream().filter(sign::equals).count());
			sign.backing((x, y, z, m) -> assertEquals(m, CITY.at(x, y, z)));
		}
		assertEquals(2, CITY.signs.stream().filter(s -> s.words().equals("鸣 钟 阁")).count());
	}

	@Test
	void crowdFitsTheMarket() {
		var spots = new HashSet<String>();
		var paths = new HashSet<String>();
		for (var guest : FestivalCrowd.layout()) {
			assertTrue(spots.add(guest.x() + "," + guest.z()));
			int span = guest.range();
			for (int dz = -span; dz <= span; dz++) {
				int z = guest.z() + dz;
				assertTrue(paths.add(guest.x() + "," + guest.height() + "," + z), guest.toString());
				assertEquals(guest.z() >> 4, z >> 4);
				assertNotNull(CITY.at(guest.x(), guest.height(), z), guest.toString());
				assertNull(CITY.at(guest.x(), guest.height() + 1, z), guest.toString());
				assertNull(CITY.at(guest.x(), guest.height() + 2, z), guest.toString());
			}
		}
		assertEquals(72, spots.size());
		assertEquals(112, paths.size());
		assertEquals(6, FestivalCrowd.layout().stream().filter(g -> g.height() == 4).count());
		for (var motion : FestivalMotion.values())
			assertTrue(FestivalCrowd.layout().stream().anyMatch(g -> g.motion() == motion));
		var day = LocalDate.of(2026, 12, 31);
		assertFalse(FestivalCrowd.active(day.minusDays(1)));
		assertTrue(FestivalCrowd.active(day));
		assertTrue(FestivalCrowd.active(day.plusDays(1)));
		assertFalse(FestivalCrowd.active(day.plusDays(2)));
	}

	@Test
	void walkTurnsAtRest() {
		for (int t = 0; t < 320; t++) {
			var step = FestivalMotion.stride(t);
			assertTrue(Math.abs(step.offset()) <= 2);
			if (t % 80 >= 60) assertEquals(0, step.swing(), 1e-6);
			assertTrue(Math.abs(step.offset() - FestivalMotion.stride(t + 1).offset()) < .07);
		}
	}
}
