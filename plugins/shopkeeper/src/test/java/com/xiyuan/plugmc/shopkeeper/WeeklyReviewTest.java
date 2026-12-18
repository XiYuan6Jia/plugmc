package com.xiyuan.plugmc.shopkeeper;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class WeeklyReviewTest {
	private ShopkeeperConfig cfg() { return ShopkeeperConfigProbe.config(); }

	@Test void listedOnlyChosenStockedItemsAndClampsPrices() {
		java.nio.file.Path file;
		try { file = java.nio.file.Files.createTempFile("weekly-review-test", ".json"); java.nio.file.Files.deleteIfExists(file); } catch (java.io.IOException e) { throw new RuntimeException(e); }
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(List.of(new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("torch", "火把", "TORCH", new BigDecimal("1.00"), 0, List.of("火把")), new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("coal", "煤炭", "COAL", new BigDecimal("8.00"), 0, List.of("煤")), new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("stone", "石头", "STONE", new BigDecimal("2.00"), 0, List.of("石头"))), null);
		b.grantStarterStock(Map.of("torch", 64, "coal", 32));
		b.migrateListings(); assertTrue(b.entry("torch").listed); assertFalse(b.entry("stone").listed);
		String body = "{\"summary\":\"测试周\",\"items\":[{\"item\":\"火把\",\"listed\":true,\"sell\":99,\"buy\":0.01},{\"item\":\"coal\",\"listed\":false},{\"item\":\"stone\",\"listed\":true},{\"item\":\"unknown\",\"listed\":true}]}";
		WeeklyReview.Result r = WeeklyReview.parse(body, b.snapshotEntries(), Map.of("torch", new BigDecimal("1.00"), "coal", new BigDecimal("8.00"), "stone", new BigDecimal("2.00")), cfg());
		assertNotNull(r); assertEquals(1, r.listed().size()); assertTrue(r.listed().contains("torch")); assertFalse(r.listed().contains("coal")); assertFalse(r.listed().contains("stone"));
		BigDecimal[] p = r.prices().get("torch"); assertNotNull(p); assertTrue(p[0].compareTo(new BigDecimal("1.15")) <= 0); assertTrue(p[1].compareTo(new BigDecimal("0.55")) <= 0);
		b.applyPriceReview("2026-W51", r.prices(), r.listed(), r.summary());
		assertTrue(b.entry("torch").listed); assertFalse(b.entry("coal").listed); assertFalse(b.entry("stone").listed);
		assertTrue(b.takeStock("torch", 64)); assertFalse(b.entry("torch").listed);
		try { java.nio.file.Files.deleteIfExists(file); } catch (java.io.IOException ignored) {}
	}

	@Test void invalidOrNoListedResultIsRejected() {
		assertEquals(null, WeeklyReview.parse("not json", List.of(), Map.of(), cfg()));
		MerchantBook.Entry e = new MerchantBook.Entry(); e.itemId = "torch"; e.displayName = "火把"; e.stock = 5;
		assertNull(WeeklyReview.parse("{\"items\":[{\"item\":\"torch\",\"listed\":false}]}", List.of(e), Map.of("torch", new BigDecimal("1.00")), cfg()));
	}
}
