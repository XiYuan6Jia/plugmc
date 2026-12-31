package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.*;

class FortunesTest {
	@Test void fullCycleAndSavedReceipt() {
		var id = UUID.randomUUID();
		var seen = new HashSet<String>();
		long day = EventJournal.day(FestivalClock.MIDNIGHT);
		for (int i = 0; i < 8; i++) {
			var slip = Fortunes.choose(id, day + i);
			assertTrue(seen.add(slip.id()));
			assertEquals(slip, Fortunes.choose(id, day + i));
		}
		var slip = Fortunes.choose(id, day);
		var entry = new Entry(1, FestivalClock.MIDNIGHT, id, "", Action.REWARD, "fortune", "", 3, 5, "fortune/" + day + "/" + slip.id());
		assertEquals(slip, Fortunes.saved(entry));
		assertSame(entry, Fortunes.received(List.of(entry), day));
		assertNull(Fortunes.received(List.of(entry), day + 1));
		assertTrue(Fortunes.progress(entry).contains("3 枚"));
	}
}
