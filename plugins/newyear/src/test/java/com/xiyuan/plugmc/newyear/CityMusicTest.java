package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;

import static com.xiyuan.plugmc.newyear.CityMusic.Phase.*;
import static com.xiyuan.plugmc.newyear.FestivalClock.MIDNIGHT;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CityMusicTest {
	@Test
	void switchFromCityToBellsToFireworks() {
		assertEquals(OFF, CityMusic.phase(MIDNIGHT - 86_400_001));
		assertEquals(CITY, CityMusic.phase(MIDNIGHT - 86_400_000));
		assertEquals(CITY, CityMusic.phase(MIDNIGHT - 10_001));
		assertEquals(BELLS, CityMusic.phase(MIDNIGHT - 10_000));
		assertEquals(BELLS, CityMusic.phase(MIDNIGHT - 1));
		assertEquals(FIREWORKS, CityMusic.phase(MIDNIGHT));
		assertEquals(FIREWORKS, CityMusic.phase(MIDNIGHT + 60_000));
		assertEquals(OFF, CityMusic.phase(MIDNIGHT + FestivalClock.END));
	}
}
