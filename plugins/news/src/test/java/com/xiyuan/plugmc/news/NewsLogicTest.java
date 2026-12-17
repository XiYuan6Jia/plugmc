package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsStat;
import com.xiyuan.plugmc.news.api.NewsWeek;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NewsLogicTest {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

	private static long millis(int year, int month, int day, int hour) {
		return ZonedDateTime.of(year, month, day, hour, 0, 0, 0, ZONE).toInstant().toEpochMilli();
	}

	@Test
	void weeksAndParsing() {
		NewsWeek week = NewsWeek.current(java.time.Instant.parse("2026-12-18T01:47:49Z"), ZONE);
		assertEquals("2026-W51", week.key());
		assertEquals(LocalDate.of(2026, 12, 14), week.startDate());
		assertEquals(LocalDate.of(2026, 12, 20), week.endDate());
		assertEquals(week, NewsWeek.parse("2026-W51").orElseThrow());
		assertEquals(week, NewsWeek.parse("2026-12-14").orElseThrow());
		assertEquals("2026-W53", NewsWeek.parse("2026-W53").orElseThrow().key());
		assertEquals("2027-W01", NewsWeek.parse("2027-W01").orElseThrow().key());
		assertTrue(NewsWeek.parse("2026-W54").isEmpty());
		assertTrue(NewsWeek.parse("2026-12-15").isEmpty(), "周二不是一周的开始日期");
		assertTrue(NewsWeek.parse("2026-W01").isPresent());
		assertTrue(NewsWeek.parse("2025-W01").orElseThrow().startDate().getDayOfWeek() == java.time.DayOfWeek.MONDAY);
		assertTrue(NewsWeek.fromKey("2026-W01").startDate().getDayOfWeek() == java.time.DayOfWeek.MONDAY);
		assertThrows(IllegalArgumentException.class, () -> NewsWeek.fromKey("2026-W60"));
		assertThrows(IllegalArgumentException.class, () -> NewsWeek.fromKey("2026-W54"));
		assertTrue(NewsWeek.parse("bad").isEmpty());
		assertTrue(NewsWeek.parse(null).isEmpty());
	}

	@Test
	void previewCountsAndCoverage() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("DIAMOND_ORE", 12);
		ledger.addMineral("IRON_ORE", 3);
		ledger.addMineral("IRON_ORE", 4);
		ledger.addMineral("IRON_ORE", 0);
		ledger.addCrop("WHEAT", 64);
		ledger.addCrop("SUGAR_CANE", 10);
		NewsIssue preview = ledger.preview(ZONE);
		assertFalse(preview.published());
		assertEquals("2026-W51", preview.week().key());
		assertTrue(preview.complete());
		assertEquals(monday, preview.coveredFrom());
		NewsSection minerals = preview.section(NewsLedger.MINERALS).orElseThrow();
		assertEquals(19, minerals.total());
		assertEquals("钻石矿石", minerals.stats().get(0).label());
		assertEquals(12, minerals.stats().get(0).amount());
		assertEquals("铁矿石", minerals.stats().get(1).label());
		assertEquals(7, minerals.stats().get(1).amount());
		assertEquals(74, preview.total(NewsLedger.CROPS));
	}

	@Test
	void incompleteFirstWeekStartsAtTrackingTime() {
		long thursday = millis(2026, 12, 17, 9);
		NewsLedger ledger = NewsLedger.create(thursday, ZONE);
		ledger.addMineral("COAL_ORE", 2);
		NewsIssue preview = ledger.preview(ZONE);
		assertFalse(preview.complete());
		assertEquals(thursday, preview.coveredFrom());
		assertFalse(ledger.rollIfDue(millis(2026, 12, 18, 1), ZONE));
	}

	@Test
	void rolloverPublishesSnapshotAndResets() {
		long monday = millis(2026, 12, 14, 0);
		long nextMonday = millis(2026, 12, 21, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("DIAMOND_ORE", 5);
		ledger.addCrop("WHEAT", 20);
		assertFalse(ledger.rollIfDue(millis(2026, 12, 20, 23), ZONE));
		assertTrue(ledger.rollIfDue(nextMonday, ZONE));
		assertEquals("2026-W52", ledger.currentWeek().key());
		assertTrue(ledger.currentMinerals().isEmpty());
		assertTrue(ledger.currentCrops().isEmpty());
		NewsIssue published = ledger.publishedFor("2026-W51");
		assertTrue(published.published());
		assertEquals(nextMonday, published.publishedAt());
		assertEquals(5, published.total(NewsLedger.MINERALS));
		assertEquals(20, published.total(NewsLedger.CROPS));
		assertEquals(5, ledger.publishedFor("2026-W51").total(NewsLedger.MINERALS));
		assertFalse(ledger.rollIfDue(millis(2026, 12, 23, 12), ZONE));
		ledger.addCrop("WHEAT", 2);
		assertEquals(5, ledger.publishedFor("2026-W51").total(NewsLedger.MINERALS));
		assertEquals(20, ledger.publishedFor("2026-W51").total(NewsLedger.CROPS));
	}

	@Test
	void downtimeDoesNotFabricateWholeWeeks() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("COAL_ORE", 8);
		long reopened = millis(2027, 1, 6, 10);
		assertTrue(ledger.rollIfDue(reopened, ZONE));
		assertEquals("2027-W01", ledger.currentWeek().key());
		assertEquals(List.of("2026-W51"), ledger.publishedIssues().stream().map(i -> i.week().key()).toList());
		assertTrue(ledger.publishedFor("2026-W52") == null);
		assertEquals(8, ledger.publishedFor("2026-W51").total(NewsLedger.MINERALS));
		NewsIssue preview = ledger.preview(ZONE);
		assertFalse(preview.complete());
		assertEquals(reopened, preview.coveredFrom());
		assertEquals(reopened, ledger.trackedSince());
		assertTrue(ledger.currentMinerals().isEmpty());
		assertTrue(ledger.publishedIssues().get(0).complete());
	}

	@Test
	void gapAfterCompletedWeekMarksNewWeekIncomplete() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		long reopened = millis(2026, 12, 28, 10);
		assertTrue(ledger.rollIfDue(reopened, ZONE));
		assertTrue(ledger.publishedFor("2026-W51").complete());
		assertTrue(ledger.publishedFor("2026-W52") == null);
		assertEquals("2026-W53", ledger.currentWeek().key());
		assertFalse(ledger.preview(ZONE).complete());
		assertEquals(reopened, ledger.preview(ZONE).coveredFrom());
	}

	@Test
	void snapshotIsImmutable() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("COPPER_ORE", 90);
		ledger.rollIfDue(millis(2026, 12, 21, 0), ZONE);
		NewsIssue first = ledger.publishedFor("2026-W51");
		assertThrows(UnsupportedOperationException.class, () -> first.sections().add(first.sections().get(0)));
		assertThrows(UnsupportedOperationException.class, () -> first.sections().get(0).stats().add(new NewsStat("X", "X", 1)));
		assertEquals(90, first.total(NewsLedger.MINERALS));
		ledger.addMineral("COPPER_ORE", 999);
		assertEquals(90, first.total(NewsLedger.MINERALS));
		assertTrue(ledger.recent(1).get(0).week().key().equals("2026-W51"));
		assertTrue(ledger.recent(0).isEmpty());
		assertEquals("2026-W51", ledger.publishedIssues().get(0).week().key());
	}

	@Test
	void restoreDeduplicatesAndIgnoresImpossibleState() {
		NewsWeek week = NewsWeek.fromKey("2026-W51");
		NewsIssue older = new NewsIssue(NewsWeek.fromKey("2026-W50"), millis(2026, 12, 14, 0),
			millis(2026, 12, 7, 0), true, List.of());
		NewsIssue current = new NewsIssue(week, 1, millis(2026, 12, 14, 0), true, List.of());
		NewsLedger ledger = NewsLedger.restore(millis(2026, 12, 15, 0), week.key(),
			Map.of("DIAMOND_ORE", 2L, "ZERO", 0L, "BAD", -1L), Map.of(), List.of(older, current));
		assertEquals(Map.of("DIAMOND_ORE", 2L), ledger.currentMinerals());
		assertEquals(1, ledger.publishedIssues().size());
		assertEquals("2026-W50", ledger.publishedIssues().get(0).week().key());
		assertTrue(ledger.publishedFor("2026-W51") == null);
		assertTrue(NewsWeek.parse("2026-W51").isPresent());
		assertEquals(Optional.empty(), Optional.ofNullable(ledger.publishedFor("2026-W51")));
	}

	@Test
	void reportTextContainsBothSectionsAndWarning() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday + 86_400_000L, ZONE);
		ledger.addMineral("DIAMOND_ORE", 1);
		NewsIssue issue = ledger.preview(ZONE);
		String text = NewsFormat.chatReport(issue, ZONE, true);
		assertTrue(text.contains("2026-W51"));
		assertTrue(text.contains("矿物开采"));
		assertTrue(text.contains("钻石矿石"));
		assertTrue(text.contains("农作物产量"));
		assertTrue(text.contains("本周实时"));
		assertTrue(text.contains("不是整周数据"));
		assertTrue(text.contains("100.0%"));
	}

	@Test
	void catalogLabelsAndSorting() {
		assertTrue(NewsCatalog.isMineral(org.bukkit.Material.DIAMOND_ORE));
		assertTrue(NewsCatalog.isMineral(org.bukkit.Material.ANCIENT_DEBRIS));
		assertTrue(NewsCatalog.isMineral(org.bukkit.Material.SULFUR));
		assertFalse(NewsCatalog.isMineral(org.bukkit.Material.DIAMOND));
		assertTrue(NewsCatalog.isCropProduce(org.bukkit.Material.WHEAT));
		assertTrue(NewsCatalog.isCropBlock(org.bukkit.Material.WHEAT));
		assertFalse(NewsCatalog.isCropProduce(org.bukkit.Material.WHEAT_SEEDS));
		assertNull(NewsCatalog.cropLabel(org.bukkit.Material.STONE));
		NewsSection section = NewsLedger.section(NewsLedger.MINERALS, "t", "块", "d",
			new java.util.LinkedHashMap<>(Map.of("UNKNOWN", 1L, "DIAMOND_ORE", 2L)));
		assertEquals(1, section.stats().size());
		assertEquals(2, section.total());
	}
}
