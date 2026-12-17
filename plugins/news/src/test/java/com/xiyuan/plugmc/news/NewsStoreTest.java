package com.xiyuan.plugmc.news;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NewsStoreTest {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

	private NewsStore store(Path directory) {
		java.util.logging.Logger logger = java.util.logging.Logger.getLogger("news-store-test-" + System.nanoTime());
		logger.setUseParentHandlers(false);
		return new NewsStore(directory.resolve("state.yml"), logger);
	}

	@Test
	void roundTripKeepsCurrentAndPublishedCounts(@TempDir Path dir) {
		NewsStore store = store(dir);
		long now = 1_797_000_000_000L;
		NewsLedger ledger = NewsLedger.create(now, ZONE);
		ledger.addMineral("DIAMOND_ORE", 13);
		ledger.addCrop("WHEAT", 64);
		ledger.addCrop("MELON_SLICE", 9);
		store.save(ledger);
		NewsLedger loaded = store.load(ZONE);
		assertEquals(now, loaded.trackedSince());
		assertEquals(ledger.currentWeek().key(), loaded.currentWeek().key());
		assertEquals(13, loaded.currentMinerals().get("DIAMOND_ORE"));
		assertEquals(64, loaded.currentCrops().get("WHEAT"));
		assertEquals(9, loaded.currentCrops().get("MELON_SLICE"));
		assertTrue(loaded.publishedIssues().isEmpty());
		assertTrue(Files.isRegularFile(dir.resolve("state.yml")));
		assertFalse(Files.exists(dir.resolve("state.yml.tmp")));
	}

	@Test
	void roundTripKeepsPublishedSnapshotsIndependently(@TempDir Path dir) {
		NewsStore store = store(dir);
		long monday = java.time.LocalDate.of(2026, 12, 14).atStartOfDay(ZONE).toInstant().toEpochMilli();
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("IRON_ORE", 30);
		ledger.addCrop("CARROT", 12);
		assertTrue(ledger.rollIfDue(monday + 7L * 86_400_000L, ZONE));
		ledger.addMineral("COAL_ORE", 4);
		store.save(ledger);
		NewsLedger loaded = store.load(ZONE);
		assertEquals("2026-W52", loaded.currentWeek().key());
		assertEquals(4, loaded.currentMinerals().get("COAL_ORE"));
		var issue = loaded.publishedFor("2026-W51");
		assertEquals(30, issue.total(NewsLedger.MINERALS));
		assertEquals(12, issue.total(NewsLedger.CROPS));
		assertEquals("铁矿石", issue.section(NewsLedger.MINERALS).orElseThrow().stats().get(0).label());
		assertEquals(monday, issue.coveredFrom());
		assertEquals(monday + 7L * 86_400_000L, issue.publishedAt());
		assertTrue(issue.complete());
		assertEquals(1, loaded.publishedIssues().size());
	}

	@Test
	void reloadThenRolloverHandlesOfflineWeeks(@TempDir Path dir) {
		NewsStore store = store(dir);
		long monday = java.time.LocalDate.of(2026, 12, 14).atStartOfDay(ZONE).toInstant().toEpochMilli();
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("GOLD_ORE", 7);
		store.save(ledger);
		NewsLedger loaded = store.load(ZONE);
		long reopened = java.time.LocalDate.of(2027, 1, 6).atTime(10, 0).atZone(ZONE).toInstant().toEpochMilli();
		assertTrue(loaded.rollIfDue(reopened, ZONE));
		store.save(loaded);
		NewsLedger again = store.load(ZONE);
		assertEquals("2027-W01", again.currentWeek().key());
		assertEquals(7, again.publishedFor("2026-W51").total(NewsLedger.MINERALS));
		assertTrue(again.publishedFor("2026-W52") == null);
		assertFalse(again.preview(ZONE).complete());
	}

	@Test
	void corruptStateIsNotOverwritten(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("state.yml"), "schema: 99\ncurrent-week: garbage\n");
		NewsStore store = store(dir);
		try {
			store.load(ZONE);
			throw new AssertionError("expected failure");
		} catch (IllegalStateException expected) {
			assertTrue(expected.getMessage().contains("state.yml"));
		}
		assertEquals("schema: 99\ncurrent-week: garbage\n", Files.readString(dir.resolve("state.yml")));
	}

	@Test
	void unknownCountsAreDroppedWithoutCrashing(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("state.yml"), String.join("\n",
			"schema: 1",
			"tracked-since: 1000",
			"current-week: 2026-W51",
			"counts:",
			"  minerals:",
			"    DIAMOND_ORE: 3",
			"    REMOVED_BLOCK: 9",
			"  crops:",
			"    WHEAT: 6",
			"published: []"));
		NewsLedger loaded = store(dir).load(ZONE);
		assertEquals(3, loaded.currentMinerals().get("DIAMOND_ORE"));
		assertEquals(6, loaded.currentCrops().get("WHEAT"));
		var preview = loaded.preview(ZONE);
		assertEquals(3, preview.total(NewsLedger.MINERALS));
		assertEquals(6, preview.total(NewsLedger.CROPS));
	}
}
