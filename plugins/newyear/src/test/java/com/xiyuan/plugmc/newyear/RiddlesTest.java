package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static org.junit.jupiter.api.Assertions.*;

class RiddlesTest {
	@Test void bankIsStableAndUnambiguous() {
		assertEquals(62, Riddles.BANK.size());
		assertEquals(62, Riddles.BANK.stream().map(Riddles.Question::prompt).distinct().count());
		var ids = new HashSet<String>();
		for (var q : Riddles.BANK) {
			assertTrue(ids.add(q.id()));
			assertEquals(4, Set.copyOf(q.choices()).size());
			assertTrue(q.answer() >= 0 && q.answer() < 4);
			assertFalse(q.hint().isBlank() || q.why().isBlank());
		}
	}

	@Test void sixDaysWithoutRepeatingRewardedQuestions() {
		var id = UUID.randomUUID();
		var history = new ArrayList<Entry>();
		var seen = new HashSet<String>();
		for (int offset = -1; offset < 5; offset++) {
			long time = FestivalClock.MIDNIGHT + offset * 86_400_000L;
			long day = EventJournal.day(time);
			var deck = Riddles.deck(id,day,history);
			for (var q : deck.subList(0,10)) {
				assertTrue(seen.add(q.id()));
				history.add(new Entry(history.size()+1,time,id,"",Action.REWARD,"riddle","",2,0,"event/"+day+"/"+q.id()));
				assertEquals(deck,Riddles.deck(id,day,history));
			}
			assertEquals(10,Riddles.solved(history,day).size());
		}
	}

	@Test void onlySuccessfulDistinctRewardsOfThisBeijingDayCount() {
		long now = FestivalClock.MIDNIGHT - 1, day = EventJournal.day(now);
		var player = UUID.randomUUID();
		String ref = "suihua_newyear/2027/riddle/" + day + "/";
		var answer = new Entry(1, now, player, "", Action.REWARD, "riddle", "", 2, 2, ref + "door");
		var test = new Entry(2, now, player, "", Action.ISSUE, "riddle", "", 2, 4, ref + "paw");
		var list = List.of(answer, answer, test);
		assertEquals(Set.of("door"), Riddles.solved(list, day));
		assertTrue(Riddles.solved(list, EventJournal.day(now + 1)).isEmpty());
	}
}
