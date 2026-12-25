package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MerchantBookTest {
	private static Path tempFile() {
		try {
			Path file = Files.createTempFile("merchant-book-test", ".json");
			Files.deleteIfExists(file);
			return file;
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private static void deleteQuietly(Path file) {
		try { Files.deleteIfExists(file); } catch (IOException ignored) {}
	}

	private static ShopCatalogService.CatalogItem item(String id, String name, String material, String price) {
		return new ShopCatalogService.CatalogItem(id, name, material, new BigDecimal(price), 0, List.of(name));
	}

	private static void assertMoney(String expected, String actual) {
		assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(actual)), "expected " + expected + " but was " + actual);
	}

	@Test void defaultPricesAndStockNeverInventedUntilOneTimeGrant() {
		Path file = tempFile();
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(List.of(item("torch", "火把", "TORCH", "1.00")), null);
		MerchantBook.Entry e = b.entry("torch");
		assertMoney("1.00", e.sellPrice);
		assertMoney("0.50", e.buyPrice);
		assertEquals(0, e.stock);
		// 新版默认：不再全员自动回收，没人决定收购前一律关闭。
		assertFalse(e.sellable);
		assertFalse(e.buyback);
		assertEquals(0, e.buyLimit);
		assertFalse(b.capitalGranted()); assertFalse(b.stockGranted());
		b.grantStarterStock(Map.of("torch", 64));
		assertEquals(64, b.entry("torch").stock); assertTrue(b.stockGranted());
		b.grantStarterStock(Map.of("torch", 64));
		assertEquals(64, b.entry("torch").stock);
		b.migrateListings(); assertTrue(b.entry("torch").listed);
		assertTrue(b.takeStock("torch", 60)); assertEquals(4, b.entry("torch").stock);
		assertFalse(b.takeStock("torch", 5)); assertEquals(4, b.entry("torch").stock);
		b.restoreStock("torch", 56); assertEquals(60, b.entry("torch").stock);
		assertTrue(b.addStock("torch", 4)); assertEquals(64, b.entry("torch").stock);
		assertFalse(b.addStock("torch", 2305)); assertEquals(64, b.entry("torch").stock);
		b.setPrices("torch", new BigDecimal("0.90"), new BigDecimal("0.40"));
		assertMoney("0.90", b.entry("torch").sellPrice);
		// 手动改价不再顺手打开收购；收购只能由每周 AI 收购清单打开。
		assertFalse(b.entry("torch").sellable);
		assertFalse(b.entry("torch").buyback);
		assertFalse(b.takeStock("torch", 0));
		assertFalse(b.takeStock("torch", 65));
		deleteQuietly(file);
	}

	@Test void takeStockKeepsListedIntentAtZeroStockForRestock() {
		Path file = tempFile();
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(List.of(item("torch", "火把", "TORCH", "1.00")), null);
		assertTrue(b.grantStarterStock(Map.of("torch", 10)) > 0);
		assertTrue(b.applyPriceReview("2026-W52", Map.of(), Set.of("torch"), Map.of(), "本周上架"));
		assertTrue(b.entry("torch").listed);
		assertTrue(b.takeStock("torch", 10));
		MerchantBook.Entry empty = b.entry("torch");
		assertEquals(0, empty.stock);
		// listed 是 AI 愿意出售的意图，不随库存归零被清掉；购买页自己按 stock>0 过滤。
		assertTrue(empty.listed);
		b.enforceListings();
		assertTrue(b.entry("torch").listed);
		assertTrue(b.addStock("torch", 3));
		assertTrue(b.entry("torch").listed);
		deleteQuietly(file);
	}

	@Test void migrateBuybacksDisablesLegacyPolicyOnceAndPersists() {
		Path file = tempFile();
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(List.of(item("torch", "火把", "TORCH", "1.00"), item("stone", "石头", "STONE", "2.00")), null);
		// 模拟旧版数据：全员可回收、已有上周复盘标记。
		MerchantBook.Entry legacyTorch = b.data().items.get("torch");
		legacyTorch.sellable = true; legacyTorch.buyback = true; legacyTorch.buyLimit = 20;
		MerchantBook.Entry legacyStone = b.data().items.get("stone");
		legacyStone.sellable = true; legacyStone.buyback = true; legacyStone.buyLimit = 5;
		b.markPriceReview("2026-W51", "旧版复盘");
		assertFalse(b.data().buybackPolicyInitialized);

		b.migrateBuybacks();
		for (String id : List.of("torch", "stone")) {
			MerchantBook.Entry e = b.entry(id);
			assertFalse(e.sellable);
			assertFalse(e.buyback);
			assertEquals(0, e.buyLimit);
		}
		assertEquals("", b.lastPriceReviewWeek());
		assertTrue(b.data().buybackPolicyInitialized);

		// 落盘后重启：迁移标记与关闭状态仍在，不允许旧 sellable 复活。
		MerchantBook reloaded = new MerchantBook(file);
		reloaded.load();
		assertTrue(reloaded.data().buybackPolicyInitialized);
		assertFalse(reloaded.entry("torch").buyback);
		assertFalse(reloaded.entry("torch").sellable);
		assertEquals(0, reloaded.entry("torch").buyLimit);
		assertEquals("", reloaded.lastPriceReviewWeek());

		// 只跑一次：AI 已给出新收购清单后再调迁移，不得清掉新决策与本周标记。
		assertTrue(reloaded.applyPriceReview("2026-W52", Map.of(), Set.of("torch"),
			Map.of("torch", new WeeklyReview.Buyback(new BigDecimal("1.30"), new BigDecimal("0.60"), 8)), "新复盘"));
		reloaded.migrateBuybacks();
		MerchantBook.Entry kept = reloaded.entry("torch");
		assertTrue(kept.buyback);
		assertEquals(8, kept.buyLimit);
		assertEquals("2026-W52", reloaded.lastPriceReviewWeek());
		deleteQuietly(file);
	}

	@Test void applyPriceReviewAppliesBuybacksAndClampsLimits() {
		Path file = tempFile();
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(List.of(
			item("torch", "火把", "TORCH", "1.00"),
			item("stone", "石头", "STONE", "2.00"),
			item("diamond", "钻石", "DIAMOND", "100.00"),
			item("apple", "苹果", "APPLE", "3.00")), null);

		b.recordSale("torch", 3);
		b.recordBuy("torch", 2);
		b.recordGlobalTrade("torch");
		assertEquals(3, b.entry("torch").soldQty);
		assertEquals(2, b.entry("torch").boughtQty);
		assertEquals(1, b.globalTradeEvents("torch"));

		Map<String, BigDecimal[]> prices = Map.of(
			"torch", new BigDecimal[]{new BigDecimal("1.50"), new BigDecimal("0.70")},
			"stone", new BigDecimal[]{new BigDecimal("2.50"), new BigDecimal("1.10")},
			"diamond", new BigDecimal[]{new BigDecimal("100.00"), new BigDecimal("40.00")},
			"apple", new BigDecimal[]{new BigDecimal("3.50"), new BigDecimal("0.80")});
		Map<String, WeeklyReview.Buyback> buybacks = Map.of(
			"torch", new WeeklyReview.Buyback(new BigDecimal("1.80"), new BigDecimal("0.75"), 12),
			"stone", new WeeklyReview.Buyback(new BigDecimal("2.60"), new BigDecimal("1.20"), 0),
			"diamond", new WeeklyReview.Buyback(new BigDecimal("120.00"), new BigDecimal("50.00"), 200));
		assertTrue(b.applyPriceReview("2026-W52", prices, Set.of("torch", "diamond", "apple"), buybacks, "本周收购清单"));

		MerchantBook.Entry torch = b.entry("torch");
		assertTrue(torch.buyback);
		assertEquals(12, torch.buyLimit);
		assertTrue(torch.listed);
		assertTrue(torch.sellable);
		assertMoney("1.80", torch.sellPrice);
		assertMoney("0.75", torch.buyPrice);

		// limit 下限 1、上限 64；收购项即使未在 listedIds 里也强制上架并带 AI 定价。
		MerchantBook.Entry stone = b.entry("stone");
		assertTrue(stone.buyback);
		assertEquals(1, stone.buyLimit);
		assertTrue(stone.listed);
		assertTrue(stone.sellable);
		assertMoney("2.60", stone.sellPrice);
		assertMoney("1.20", stone.buyPrice);

		MerchantBook.Entry diamond = b.entry("diamond");
		assertTrue(diamond.buyback);
		assertEquals(64, diamond.buyLimit);
		assertTrue(diamond.listed);
		assertTrue(diamond.sellable);
		assertMoney("120.00", diamond.sellPrice);
		assertMoney("50.00", diamond.buyPrice);

		// 非收购项：listed 由 AI 上架集合决定，buyback/sellable/buyLimit 一律关闭，但 prices 仍会写入价格。
		MerchantBook.Entry apple = b.entry("apple");
		assertFalse(apple.buyback);
		assertEquals(0, apple.buyLimit);
		assertTrue(apple.listed);
		assertFalse(apple.sellable);
		assertMoney("3.50", apple.sellPrice);
		assertMoney("0.80", apple.buyPrice);

		// 周成交计数与全局事件清零，所有条目（含未购买项）都清零。
		for (MerchantBook.Entry e : b.snapshotEntries()) {
			assertEquals(0, e.soldQty);
			assertEquals(0, e.boughtQty);
		}
		assertEquals(0, b.globalTradeEvents("torch"));
		assertEquals("2026-W52", b.lastPriceReviewWeek());
		assertEquals("本周收购清单", b.lastPriceReviewSummary());

		// 下一次复盘只保留新清单：上一周的收购决定必须被清掉。
		b.recordBuy("torch", 4);
		b.recordSale("torch", 1);
		assertEquals(4, b.entry("torch").boughtQty);
		assertTrue(b.applyPriceReview("2026-W53", Map.of("torch", new BigDecimal[]{new BigDecimal("1.60"), new BigDecimal("0.60")}),
			Set.of("torch"), Map.of(), "本周不收购"));
		torch = b.entry("torch");
		assertFalse(torch.buyback);
		assertEquals(0, torch.buyLimit);
		assertFalse(torch.sellable);
		assertTrue(torch.listed);
		assertMoney("1.60", torch.sellPrice);
		assertMoney("0.60", torch.buyPrice);
		assertEquals(0, torch.boughtQty);
		assertEquals(0, torch.soldQty);
		assertFalse(b.entry("stone").buyback);
		assertEquals(0, b.entry("stone").buyLimit);
		assertFalse(b.entry("diamond").buyback);
		assertFalse(b.entry("diamond").listed);

		// 4 参旧入口委托空收购清单：不会保留/打开收购。
		assertTrue(b.applyPriceReview("2026-W53", Map.of(), Set.of("torch", "diamond"), "旧入口"));
		assertTrue(b.entry("torch").listed);
		assertFalse(b.entry("torch").buyback);
		assertFalse(b.entry("torch").sellable);
		assertEquals(0, b.entry("torch").buyLimit);
		assertTrue(b.entry("diamond").listed);
		assertFalse(b.entry("diamond").buyback);
		assertEquals(0, b.entry("diamond").buyLimit);
		deleteQuietly(file);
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
