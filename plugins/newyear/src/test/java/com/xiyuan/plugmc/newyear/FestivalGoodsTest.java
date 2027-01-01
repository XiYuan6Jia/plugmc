package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.*;
import static org.junit.jupiter.api.Assertions.*;

class FestivalGoodsTest {
	@Test
	void fourStoresAndSoloBudget() throws Exception {
		var config = FestivalSettings.read(new java.io.File("src/main/resources/festival.yml"));
		long midnight = FestivalClock.MIDNIGHT;
		assertFalse(config.open(midnight - 86_400_001));
		assertTrue(config.open(midnight - 86_400_000));
		assertTrue(config.open(midnight + 86_399_999));
		assertTrue(config.open(midnight + 86_400_000));
		assertTrue(config.open(midnight + 5*86_400_000L-1));
		assertFalse(config.open(midnight + 5*86_400_000L));
		assertEquals(midnight+86_400_000,config.midnightEnd());
		assertTrue(Midnight.state(null,config,config.midnightEnd()-1).contains("可领"));
		assertEquals("领取已结束",Midnight.state(null,config,config.midnightEnd()));
		int coins = config.rewards().get("join").min() + 4 * config.rewards().get("visit").min();
		var snow = config.goods().get("snow");
		assertEquals(16, snow.quantity());
		assertEquals(Period.UNLIMITED, snow.period());
		for (String shop : SHOPS) {
			var list = config.store(shop);
			assertTrue(list.contains(snow));
			assertTrue(list.stream().filter(FestivalGoods::collectible).count() >= 3);
			coins -= list.stream().filter(FestivalGoods::collectible).mapToInt(FestivalGoods::price).min().orElseThrow();
		}
		assertTrue(coins >= snow.price());
	}

	@Test
	void limitsReplayByPlayerDayAndEdition(@TempDir Path base) throws Exception {
		UUID player = UUID.randomUUID();
		long t = FestivalClock.MIDNIGHT;
		var journal = new EventJournal(base, COINS);
		journal.record(new EventTokenService.Entry(1, t - 1, player, "test", PURCHASE, "cup", "tea", -5, 5, "1"));
		journal.record(new EventTokenService.Entry(2, t, player, "test", PURCHASE, "bite", "cake", -1, 4, "2"));
		journal = new EventJournal(base, COINS);
		assertEquals(1, journal.count(player, PURCHASE, "cup", Period.EVENT, t));
		assertEquals(0, journal.count(player, PURCHASE, "cup", Period.DAILY, t));
		assertEquals(0, journal.count(UUID.randomUUID(), PURCHASE, "cup", Period.EVENT, t));
		assertEquals(1, journal.count(player, PURCHASE, "bite", Period.DAILY, t));
		journal.record(new EventTokenService.Entry(3, t, player, "test", RESET, "cup", "", 0, 4, "test"));
		assertEquals(0, journal.count(player, PURCHASE, "cup", Period.EVENT, t));
		assertEquals(1, journal.sold("cup"));
		assertEquals(1, journal.count(player, PURCHASE, "bite", Period.EVENT, t));
		assertTrue(journal.check(COINS).contains("自检通过"));
		var other = new EventCurrency(COINS.eventId(), 2028, COINS.currencyId(), "来年", "通宝", "gold_nugget");
		assertTrue(new EventJournal(base, other).all().isEmpty());
		journal.prepare(new EventTokenService.Entry(4, t, player, "test", PURCHASE, "cup", "tea", -5, 0, "3"));
		var restarted = new EventJournal(base, COINS);
		assertEquals(1, restarted.unsettled());
		assertEquals(2, restarted.sold("cup"));
		assertEquals(3, restarted.all().size());
	}
}
