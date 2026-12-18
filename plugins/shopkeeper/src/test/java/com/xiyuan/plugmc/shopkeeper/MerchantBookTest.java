package com.xiyuan.plugmc.shopkeeper;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class MerchantBookTest {
	@Test void defaultPricesAndStockNeverInventedUntilOneTimeGrant() {
		java.nio.file.Path file;
		try { file = java.nio.file.Files.createTempFile("merchant-book-test", ".json"); java.nio.file.Files.deleteIfExists(file); }
		catch (java.io.IOException e) { throw new RuntimeException(e); }
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(java.util.List.of(new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem(
			"torch", "火把", "TORCH", new BigDecimal("1.00"), 0, java.util.List.of("火把"))), null);
		MerchantBook.Entry e = b.entry("torch");
		assertEquals(0, new BigDecimal(e.sellPrice).compareTo(new BigDecimal("1.00")));
		assertEquals(0, new BigDecimal(e.buyPrice).compareTo(new BigDecimal("0.50")));
		assertEquals(0, e.stock); assertTrue(e.sellable);
		assertFalse(b.capitalGranted()); assertFalse(b.stockGranted());
		b.grantStarterStock(java.util.Map.of("torch", 64));
		assertEquals(64, b.entry("torch").stock); assertTrue(b.stockGranted());
		b.grantStarterStock(java.util.Map.of("torch", 64));
		assertEquals(64, b.entry("torch").stock);
		b.migrateListings(); assertTrue(b.entry("torch").listed);
		assertTrue(b.takeStock("torch", 60)); assertEquals(4, b.entry("torch").stock);
		assertFalse(b.takeStock("torch", 5)); assertEquals(4, b.entry("torch").stock);
		b.restoreStock("torch", 56); assertEquals(60, b.entry("torch").stock);
		assertTrue(b.addStock("torch", 4)); assertEquals(64, b.entry("torch").stock);
		assertFalse(b.addStock("torch", 2305)); assertEquals(64, b.entry("torch").stock);
		b.setPrices("torch", new BigDecimal("0.90"), new BigDecimal("0.40"));
		assertEquals(0, new BigDecimal(b.entry("torch").sellPrice).compareTo(new BigDecimal("0.90")));
		assertFalse(b.takeStock("torch", 0));
		try { java.nio.file.Files.deleteIfExists(file); } catch (java.io.IOException ignored) {}
	}
	@Test void ledgerMathAppliesTaxWithCeiling() {
		assertEquals(0.20, new BigDecimal("0.20").doubleValue());
		LedgerMath.Settlement s = LedgerMath.quoteBuy(85, 12, 0.03);
		assertEquals(1020, s.goods()); assertEquals(31, s.tax()); assertEquals(1051, s.total());
		LedgerMath.Settlement r = LedgerMath.quoteSell(100, 10, 0.03);
		assertEquals(1000, r.goods()); assertEquals(30, r.tax()); assertEquals(970, r.total());
		assertEquals(new BigDecimal("0.43"), LedgerMath.buyFloor(new BigDecimal("0.50"), 0.15, 2));
	}
}
