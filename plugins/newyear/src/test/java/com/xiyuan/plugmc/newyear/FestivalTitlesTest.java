package com.xiyuan.plugmc.newyear;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalTitles.Badge.*;

class FestivalTitlesTest {
	private final UUID id = UUID.randomUUID();
	private final long end = FestivalClock.MIDNIGHT;

	private Entry entry(Action action, String source, long time, String key) {
		return new Entry(1, time, id, "", action, source, "", 2, 2, "suihua_newyear/2027/riddle/" + EventJournal.day(time) + "/" + key);
	}

	@Test void realEvidenceOnly() {
		var list = new ArrayList<Entry>();
		for (var act : List.of(SAMPLE, ISSUE, EXPERIENCE, PURCHASE))
			list.add(entry(act, "all", end, "first"));
		list.add(entry(REWARD, "midnight", end, "envelope"));
		assertTrue(FestivalTitles.evidence(list, false).isEmpty());
		list.add(entry(TOUR, "all", end, "first"));
		for (int i = 0; i < 9; i++) list.add(entry(REWARD, "riddle", end-1, Riddles.BANK.get(i).id()));
		list.add(entry(REWARD, "riddle", end-1, "door"));
		list.add(entry(REWARD, "riddle", end, "red"));
		assertEquals(Set.of(MARKET), FestivalTitles.evidence(list, false).keySet());
		list.add(entry(REWARD, "riddle", end-1, "red"));
		assertEquals(Set.of(MARKET, SCHOLAR), FestivalTitles.evidence(list, false).keySet());
		list.addAll(List.copyOf(list));
		assertEquals(Set.of(MARKET, SCHOLAR, WATCH), FestivalTitles.evidence(list, true).keySet());
	}
}
