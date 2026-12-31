package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PhotoTest {
	@Test void framesAndCameraOnly() {
		for (int i = 0; i < 4; i++) assertTrue(FestivalPhoto.inside(3.75 + 1.25 * i, 65, 27.5));
		assertTrue(FestivalPhoto.inside(5.5, 65, 33.5));
		assertTrue(FestivalPhoto.inside(9.5, 65, 30.5));
		assertFalse(FestivalPhoto.inside(.5, 65, 8.5));
		assertFalse(FestivalPhoto.inside(5.5, 71, 33.5));
		assertFalse(FestivalPhoto.inside(5.5, 65, 35));
	}
}
