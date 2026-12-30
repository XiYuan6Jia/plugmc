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
	void crowdFitsTheMarket() {
		var spots = new HashSet<String>();
		for (var guest : FestivalCrowd.layout()) {
			assertTrue(spots.add(guest.x() + "," + guest.z()));
			assertNotNull(CITY.at(guest.x(), 0, guest.z()));
			assertNull(CITY.at(guest.x(), 1, guest.z()));
			assertNull(CITY.at(guest.x(), 2, guest.z()));
		}
		assertEquals(46, spots.size());
		var day = LocalDate.of(2026, 12, 31);
		assertFalse(FestivalCrowd.active(day.minusDays(1)));
		assertTrue(FestivalCrowd.active(day));
		assertTrue(FestivalCrowd.active(day.plusDays(1)));
		assertFalse(FestivalCrowd.active(day.plusDays(2)));
	}
}
