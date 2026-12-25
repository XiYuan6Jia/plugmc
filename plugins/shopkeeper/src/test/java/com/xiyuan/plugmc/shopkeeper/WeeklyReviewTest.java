package com.xiyuan.plugmc.shopkeeper;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class WeeklyReviewTest {
	private ShopkeeperConfig cfg() { return ShopkeeperConfigProbe.config(); }
	/** 默认 weekly: maxListed=24, sell∈[0.85,1.15]×原价, buyback∈[0.30,0.55]×原价。 */
	private ShopkeeperConfig cfg(int maxListed) { return withWeekly(new ShopkeeperConfig.Weekly(true, maxListed, 1.15, 0.85, 0.55, 0.30, 1600)); }

	private static MerchantBook.Entry entry(String id, String name, long stock) {
		MerchantBook.Entry e = new MerchantBook.Entry(); e.itemId = id; e.displayName = name; e.stock = stock; return e;
	}

	private static java.nio.file.Path tempFile() {
		try { java.nio.file.Path file = java.nio.file.Files.createTempFile("weekly-review-test", ".json"); java.nio.file.Files.deleteIfExists(file); return file; } catch (java.io.IOException e) { throw new RuntimeException(e); }
	}

	private static void deleteQuietly(java.nio.file.Path file) { try { java.nio.file.Files.deleteIfExists(file); } catch (java.io.IOException ignored) {} }

	private static Map<String, BigDecimal> catalog() {
		Map<String, BigDecimal> m = new LinkedHashMap<>();
		m.put("torch", new BigDecimal("1.00")); m.put("coal", new BigDecimal("8.00")); m.put("stone", new BigDecimal("2.00"));
		m.put("diamond", new BigDecimal("100.00")); m.put("apple", new BigDecimal("3.00"));
		return m;
	}

	@Test void listedOnlyChosenStockedItemsAndClampsPrices() {
		java.nio.file.Path file = tempFile();
		MerchantBook b = new MerchantBook(file);
		b.ensureEntries(List.of(new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("torch", "火把", "TORCH", new BigDecimal("1.00"), 0, List.of("火把")), new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("coal", "煤炭", "COAL", new BigDecimal("8.00"), 0, List.of("煤")), new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("stone", "石头", "STONE", new BigDecimal("2.00"), 0, List.of("石头"))), null);
		// 新版默认不再全员回收：只有每周 AI 的 buybacks 才是收购依据。
		assertFalse(b.entry("torch").buyback); assertFalse(b.entry("coal").buyback); assertFalse(b.entry("stone").buyback);
		b.grantStarterStock(Map.of("torch", 64, "coal", 32));
		b.migrateListings(); assertTrue(b.entry("torch").listed); assertFalse(b.entry("stone").listed);
		String body = "{\"summary\":\"测试周\",\"items\":[{\"item\":\"火把\",\"listed\":true,\"sell\":99,\"buy\":0.01},{\"item\":\"coal\",\"listed\":false},{\"item\":\"stone\",\"listed\":true},{\"item\":\"unknown\",\"listed\":true}]}";
		// 4 参旧入口委托为 allEntries=stocked；没有 buybacks 时 buybacks 为空，且不会自动收购任何商品。
		WeeklyReview.Result r = WeeklyReview.parse(body, b.snapshotEntries(), catalog(), cfg());
		assertNotNull(r); assertEquals(1, r.listed().size()); assertTrue(r.listed().contains("torch")); assertFalse(r.listed().contains("coal")); assertFalse(r.listed().contains("stone"));
		assertTrue(r.buybacks().isEmpty());
		assertFalse(r.prices().get("torch")[0].compareTo(new BigDecimal("1.15")) > 0); assertFalse(r.prices().get("torch")[1].compareTo(new BigDecimal("0.55")) > 0);
		assertTrue(r.prices().get("torch")[1].compareTo(new BigDecimal("0.30")) >= 0);
		assertTrue(r.prices().get("torch")[1].compareTo(r.prices().get("torch")[0]) < 0);
		assertEquals("测试周", r.summary());
		b.applyPriceReview("2026-W51", r.prices(), r.listed(), r.buybacks(), r.summary());
		assertTrue(b.entry("torch").listed); assertFalse(b.entry("coal").listed); assertFalse(b.entry("stone").listed);
		assertFalse(b.entry("torch").buyback); assertEquals(0, b.entry("torch").buyLimit); assertFalse(b.entry("torch").sellable);
		assertFalse(b.entry("coal").buyback); assertEquals(0, b.entry("coal").buyLimit);
		// 新版语义：listed 是“愿意出售”的意图，卖光后库存为 0 但仍保留 listed，购买页按 stock>0 过滤。
		assertTrue(b.takeStock("torch", 64)); assertEquals(0L, b.entry("torch").stock); assertTrue(b.entry("torch").listed);
		deleteQuietly(file);
	}

	@Test void invalidOrNoListedResultIsRejected() {
		MerchantBook.Entry e = entry("torch", "火把", 5);
		assertEquals(null, WeeklyReview.parse("not json", List.of(e), catalog(), cfg()));
		assertNull(WeeklyReview.parse("{\"items\":[{\"item\":\"torch\",\"listed\":false}]}", List.of(e), catalog(), cfg()));
		// buybacks 只有非法项（未知 id / 0 库存非目录）不算有效结果；空 buybacks 且无上架也保持原状态。
		assertNull(WeeklyReview.parse("{\"summary\":\"空\",\"items\":[],\"buybacks\":[]}", List.of(e), catalog(), cfg()));
		assertNull(WeeklyReview.parse("{\"buybacks\":[{\"item\":\"not-a-real-item\",\"sell\":1,\"buy\":0.5,\"max\":5}]}", List.of(e), catalog(), cfg()));
	}

	@Test void nonStockedItemCanBeApprovedInBuybacksAndJoinsListedAndPrices() {
		// diamond 当前 0 库存、未上架、未收购：但 AI 判断本周有销路，批准收购。
		MerchantBook.Entry torch = entry("torch", "火把", 64); torch.listed = true; torch.sellPrice = "1.00"; torch.buyPrice = "0.50";
		MerchantBook.Entry diamond = entry("diamond", "钻石", 0); diamond.listed = false; diamond.buyPrice = "50.00";
		List<MerchantBook.Entry> all = List.of(torch, diamond);
		String body = "{\"summary\":\"本周只上架火把、收购钻石\",\"items\":[{\"item\":\"torch\",\"listed\":true,\"sell\":1.00,\"buy\":0.45}],\"buybacks\":[{\"item\":\"diamond\",\"sell\":110.00,\"buy\":42.00,\"max\":8,\"reason\":\"玩家需求旺，可加价转卖\"}]}";
		WeeklyReview.Result r = WeeklyReview.parse(body, List.of(torch), all, catalog(), cfg());
		assertNotNull(r);
		assertTrue(r.buybacks().containsKey("diamond"));
		WeeklyReview.Buyback bb = r.buybacks().get("diamond");
		assertEquals(0, bb.sell().compareTo(new BigDecimal("110.00"))); // 110 在 [85,115] 内，不夹
		assertEquals(0, bb.buy().compareTo(new BigDecimal("42.00")));   // 42 在 [30,55] 内，且 <= 93.5
		assertEquals(8, bb.limit());
		assertTrue(r.listed().contains("diamond")); assertTrue(r.listed().contains("torch"));
		assertNotNull(r.prices().get("diamond")); assertEquals(0, r.prices().get("diamond")[0].compareTo(new BigDecimal("110.00"))); assertEquals(0, r.prices().get("diamond")[1].compareTo(new BigDecimal("42.00")));
		assertFalse(r.buybacks().containsKey("torch")); // items 里标 buy 参考价不会产生收购
		assertTrue(r.rawText().contains("buybacks"));
		// 写回 MerchantBook：非库存商品也能持久化收购决定与价格，并强制上架。
		java.nio.file.Path file = tempFile();
		try {
			MerchantBook b = new MerchantBook(file);
			b.ensureEntries(List.of(
				new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("torch", "火把", "TORCH", new BigDecimal("1.00"), 0, List.of("火把")),
				new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("diamond", "钻石", "DIAMOND", new BigDecimal("100.00"), 0, List.of("钻石"))), null);
			b.grantStarterStock(Map.of("torch", 64)); b.migrateListings();
			assertFalse(b.entry("diamond").listed); assertFalse(b.entry("diamond").buyback);
			WeeklyReview.Result applied = WeeklyReview.parse(body, b.snapshotEntries().stream().filter(x -> x.stock > 0).toList(), b.snapshotEntries(), catalog(), cfg());
			assertNotNull(applied);
			assertTrue(b.applyPriceReview("2026-W51", applied.prices(), applied.listed(), applied.buybacks(), applied.summary()));
			MerchantBook.Entry d = b.entry("diamond");
			assertTrue(d.buyback); assertEquals(8, d.buyLimit); assertTrue(d.listed); assertTrue(d.sellable);
			assertEquals("110.00", d.sellPrice); assertEquals("42.00", d.buyPrice); assertEquals(0L, d.stock);
			assertTrue(b.entry("torch").listed); assertFalse(b.entry("torch").buyback); assertEquals(0, b.entry("torch").buyLimit); assertFalse(b.entry("torch").sellable);
			assertEquals("2026-W51", b.lastPriceReviewWeek()); assertEquals("本周只上架火把、收购钻石", b.lastPriceReviewSummary());
			// 玩家卖给店主（收购入库后），因为已在 listed 中，库存为正时购买页即可见。
			assertTrue(b.addStock("diamond", 3)); assertTrue(b.entry("diamond").listed); assertEquals(3L, b.entry("diamond").stock);
		} finally { deleteQuietly(file); }
	}

	@Test void onlyBuybacksWithoutItemsIsValid() {
		MerchantBook.Entry torch = entry("torch", "火把", 10);
		String body = "{\"summary\":\"本周不下架调价，只收钻石\",\"items\":[],\"buybacks\":[{\"id\":\"diamond\",\"sell\":105,\"buy\":40,\"maxQty\":3}]}";
		WeeklyReview.Result r = WeeklyReview.parse(body, List.of(torch), List.of(torch, entry("diamond", "钻石", 0)), catalog(), cfg());
		assertNotNull(r); assertTrue(r.listed().equals(Set.of("diamond")));
		assertTrue(r.prices().containsKey("diamond")); assertFalse(r.prices().containsKey("torch"));
		assertEquals(3, r.buybacks().get("diamond").limit());
		// 没有 items 字段、只有 buybacks 也算有效（兼容 AI 省略 items）。
		WeeklyReview.Result only = WeeklyReview.parse("{\"buybacks\":[{\"item\":\"diamond\",\"sell\":105,\"buy\":40,\"limit\":3}]}", List.of(torch), List.of(torch, entry("diamond", "钻石", 0)), catalog(), cfg());
		assertNotNull(only); assertEquals(Set.of("diamond"), only.listed()); assertEquals(3, only.buybacks().get("diamond").limit()); assertEquals("", only.summary());
	}

	@Test void profitBufferCapsBuyAt85PercentOfSellOrDropsIt() {
		MerchantBook.Entry torch = entry("torch", "火把", 10);
		// 原价 100 的钻石：sell 夹到 115，buy 夹到 55；55 > 115*0.85=97.75？否，不会触发。用一个 sell 较低的利润测试：
		// 先验证 sell 被夹低时 buy 被压到 sell*0.85：原价 2 的石头 sell=1.70（min=1.70），buy 原始 0.85 -> buyMax=1.10, buyMin=0.60；1.70*0.85=1.445 -> 压到 1.44。
		MerchantBook.Entry stone = entry("stone", "石头", 0);
		WeeklyReview.Result r = WeeklyReview.parse("{\"buybacks\":[{\"item\":\"stone\",\"sell\":0.01,\"buy\":1.10,\"max\":5},{\"item\":\"torch\",\"sell\":0.01,\"buy\":0.01,\"max\":5}]}", List.of(torch), List.of(torch, stone), catalog(), cfg());
		assertNotNull(r);
		WeeklyReview.Buyback sb = r.buybacks().get("stone"); assertNotNull(sb);
		assertEquals(0, sb.sell().compareTo(new BigDecimal("1.70"))); // 夹到 0.85×2
		// 默认配置下 buyMax=0.55×原价=1.10，低于 0.85×1.70 的盈利上限，因此保留 1.10；
		// 真正触发“压到 85%”的是下面 tight 配置（maxBuybackFactor=.95）。
		assertEquals(0, sb.buy().compareTo(new BigDecimal("1.10")));
		assertTrue(sb.buy().compareTo(sb.sell().multiply(new BigDecimal("0.85"))) <= 0);
		assertEquals(0, r.prices().get("stone")[1].compareTo(new BigDecimal("1.10")));
		// 火把：sell 夹到 0.85，buy 被夹到 buyMin=0.30，但 0.30 > 0.85*0.85=0.7225？否。用 apple 测试：原价 3.00，sellMin=2.55，buyMin=0.90 <= 2.55*0.85=2.1675，不触发丢弃。
		// 构造会被丢弃的情形：原价 1.00 的火把，sell 夹到 0.85，buy 上限 0.55 <= 0.7225。要 buyMin > sell*0.85 需要 minBuyFactor*base > 0.85*minSellFactor*base，即 minBuy > 0.85*minSell。
		// 默认 minBuy=.30 < .85*.85=.7225；改用自定义配置 minBuy=0.70、minSell=0.85、maxBuy=0.95：0.70 > 0.7225? 否；minBuy=0.80 则不满足 Weekly 的 minBuy<=maxBuy(.95)。
		ShopkeeperConfig.Weekly w = new ShopkeeperConfig.Weekly(true, 24, 1.15, 0.85, 0.95, 0.80, 1600);
		ShopkeeperConfig tight = withWeekly(w);
		// 原价 1.00 火把：sell 原始 0.01 夹到 sellMin=0.85；buy 原始 0.01 夹到 buyMin=0.80；盈利上限 0.85*0.85=0.7225 -> 0.72 < buyMin 0.80 => 丢弃。
		WeeklyReview.Result drop = WeeklyReview.parse("{\"buybacks\":[{\"item\":\"torch\",\"sell\":0.01,\"buy\":0.01,\"max\":5}]}", List.of(torch), List.of(torch), catalog(), tight);
		assertNull(drop); // 唯一一条 buyback 被丢弃且无 listed -> 无有效内容
		// 同一配置下 sell 足够高（原价 8.00 的 coal：sell=9.20，9.20*0.85=7.82 >= buyMin 6.40，buyMax 7.60 -> 保留 7.60）。
		MerchantBook.Entry coal = entry("coal", "煤炭", 0);
		WeeklyReview.Result kept = WeeklyReview.parse("{\"buybacks\":[{\"item\":\"coal\",\"sell\":9.20,\"buy\":7.60,\"max\":5}]}", List.of(torch), List.of(torch, coal), catalog(), tight);
		assertNotNull(kept); WeeklyReview.Buyback cb = kept.buybacks().get("coal"); assertNotNull(cb);
		assertEquals(0, cb.buy().compareTo(new BigDecimal("7.60")));
		assertTrue(cb.buy().compareTo(cb.sell().multiply(new BigDecimal("0.85"))) <= 0);
		// 默认配置下最高收购价(0.55×原价)永远低于 0.85×最低售价(0.85×0.85=0.7225×原价)，所以合法 buy 不会被压到 buyMin 以下。
		assertEquals(0, cfg().weekly().maxBuybackFactor() - 0.55d, 1e-9);
	}

	@Test void maxIsCappedAt64AndMissingOrInvalidMaxDropsEntry() {
		MerchantBook.Entry torch = entry("torch", "火把", 10);
		MerchantBook.Entry coal = entry("coal", "煤炭", 10);
		MerchantBook.Entry stone = entry("stone", "石头", 10);
		MerchantBook.Entry apple = entry("apple", "苹果", 10);
		MerchantBook.Entry diamond = entry("diamond", "钻石", 10);
		List<MerchantBook.Entry> all = List.of(torch, coal, stone, apple, diamond);
		String body = "{\"buybacks\":["
			+ "{\"item\":\"torch\",\"sell\":1.00,\"buy\":0.50,\"max\":999},"
			+ "{\"item\":\"coal\",\"sell\":8.00,\"buy\":3.00,\"limit\":100},"
			+ "{\"item\":\"stone\",\"sell\":2.00,\"buy\":0.80,\"maxQty\":64},"
			+ "{\"item\":\"apple\",\"sell\":3.00,\"buy\":1.20,\"max\":0},"
			+ "{\"item\":\"diamond\",\"sell\":100.00,\"buy\":40.00}"
			+ "]}";
		WeeklyReview.Result r = WeeklyReview.parse(body, List.of(torch), all, catalog(), cfg());
		assertNotNull(r);
		assertEquals(3, r.buybacks().size());
		assertEquals(WeeklyReview.MAX_BUYBACK, 64);
		assertEquals(64, r.buybacks().get("torch").limit());
		assertEquals(64, r.buybacks().get("coal").limit());
		assertEquals(64, r.buybacks().get("stone").limit());
		assertFalse(r.buybacks().containsKey("apple")); // max=0 非法丢弃
		assertFalse(r.buybacks().containsKey("diamond")); // 缺 max 丢弃
		assertFalse(r.listed().contains("diamond")); assertFalse(r.prices().containsKey("diamond"));
		// 非法 max 类型/负数/小数同样丢弃；字符串数字 max 可接受。
		String body2 = "{\"buybacks\":["
			+ "{\"item\":\"torch\",\"sell\":1.00,\"buy\":0.50,\"max\":\"12\"},"
			+ "{\"item\":\"coal\",\"sell\":8.00,\"buy\":3.00,\"max\":-3},"
			+ "{\"item\":\"stone\",\"sell\":2.00,\"buy\":0.80,\"max\":1.5},"
			+ "{\"item\":\"apple\",\"sell\":3.00,\"buy\":1.20,\"max\":\"abc\"}"
			+ "]}";
		WeeklyReview.Result r2 = WeeklyReview.parse(body2, List.of(torch), all, catalog(), cfg());
		assertNotNull(r2); assertEquals(1, r2.buybacks().size()); assertEquals(12, r2.buybacks().get("torch").limit());
		assertFalse(r2.listed().contains("coal")); assertFalse(r2.listed().contains("stone")); assertFalse(r2.listed().contains("apple"));
	}

	@Test void buybacksBeyondMaxListedAreSkipped() {
		MerchantBook.Entry torch = entry("torch", "火把", 10);
		MerchantBook.Entry coal = entry("coal", "煤炭", 10);
		MerchantBook.Entry stone = entry("stone", "石头", 10);
		MerchantBook.Entry apple = entry("apple", "苹果", 10);
		MerchantBook.Entry diamond = entry("diamond", "钻石", 10);
		List<MerchantBook.Entry> all = List.of(torch, coal, stone, apple, diamond);
		// maxListed=3：items 上架 torch、coal 占 2 个名额；buybacks 依次 stone、apple、diamond：stone 占第3个，apple/diamond 超限跳过。
		String body = "{\"summary\":\"名额有限\",\"items\":[{\"item\":\"torch\",\"listed\":true,\"sell\":1.00,\"buy\":0.50},{\"item\":\"coal\",\"listed\":true,\"sell\":8.00,\"buy\":3.00}],"
			+ "\"buybacks\":[{\"item\":\"stone\",\"sell\":2.00,\"buy\":0.80,\"max\":5},{\"item\":\"apple\",\"sell\":3.00,\"buy\":1.20,\"max\":5},{\"item\":\"diamond\",\"sell\":100,\"buy\":40,\"max\":5}]}";
		WeeklyReview.Result r = WeeklyReview.parse(body, all, all, catalog(), cfg(3));
		assertNotNull(r);
		assertEquals(3, r.listed().size());
		assertTrue(r.listed().containsAll(Set.of("torch", "coal", "stone")));
		assertFalse(r.listed().contains("apple")); assertFalse(r.listed().contains("diamond"));
		assertEquals(Set.of("stone"), r.buybacks().keySet());
		assertTrue(r.prices().containsKey("torch")); assertTrue(r.prices().containsKey("coal")); assertTrue(r.prices().containsKey("stone"));
		assertFalse(r.prices().containsKey("apple")); assertFalse(r.prices().containsKey("diamond"));
		// buyback 自身最多也只能把 listed 填到 maxListed：items 为空、maxListed=2，则 3 条 buyback 只保留前 2 条。
		String onlyBb = "{\"buybacks\":[{\"item\":\"stone\",\"sell\":2.00,\"buy\":0.80,\"max\":5},{\"item\":\"apple\",\"sell\":3.00,\"buy\":1.20,\"max\":5},{\"item\":\"diamond\",\"sell\":100,\"buy\":40,\"max\":5}]}";
		WeeklyReview.Result r2 = WeeklyReview.parse(onlyBb, List.of(), all, catalog(), cfg(2));
		assertNotNull(r2); assertEquals(2, r2.listed().size()); assertEquals(Set.of("stone", "apple"), r2.buybacks().keySet()); assertFalse(r2.listed().contains("diamond"));
		// 同 id 重复：合并为一条（后一条覆盖价格/上限），不重复占名额；已在 listed 的可覆盖 prices。
		String dup = "{\"items\":[{\"item\":\"torch\",\"listed\":true,\"sell\":1.10,\"buy\":0.50}],\"buybacks\":[{\"item\":\"torch\",\"sell\":1.05,\"buy\":0.45,\"max\":5},{\"item\":\"torch\",\"sell\":1.12,\"buy\":0.50,\"max\":9}]}";
		WeeklyReview.Result r3 = WeeklyReview.parse(dup, all, all, catalog(), cfg(2));
		assertNotNull(r3); assertEquals(Set.of("torch"), r3.listed()); assertEquals(1, r3.buybacks().size());
		assertEquals(9, r3.buybacks().get("torch").limit());
		assertEquals(0, r3.prices().get("torch")[0].compareTo(new BigDecimal("1.12"))); assertEquals(0, r3.prices().get("torch")[1].compareTo(new BigDecimal("0.50")));
		assertEquals(0, r3.buybacks().get("torch").sell().compareTo(new BigDecimal("1.12"))); assertEquals(0, r3.buybacks().get("torch").buy().compareTo(new BigDecimal("0.50")));
	}

	@Test void emptyBuybacksMeansBuyNothing() {
		java.nio.file.Path file = tempFile();
		try {
			MerchantBook b = new MerchantBook(file);
			b.ensureEntries(List.of(
				new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("torch", "火把", "TORCH", new BigDecimal("1.00"), 0, List.of("火把")),
				new com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem("coal", "煤炭", "COAL", new BigDecimal("8.00"), 0, List.of("煤"))), null);
			b.grantStarterStock(Map.of("torch", 64, "coal", 32)); b.migrateListings();
			// 先应用一份有收购的清单：上周确实在收煤炭。
			b.applyPriceReview("2026-W50", Map.of(), Set.of("torch", "coal"), Map.of("coal", new WeeklyReview.Buyback(new BigDecimal("5.00"), new BigDecimal("3.00"), 10)), "上周收煤");
			assertTrue(b.entry("coal").buyback); assertEquals(10, b.entry("coal").buyLimit);
			// 本周 AI 返回空 buybacks：不应收购任何东西；已有库存商品仍可在 items 上架。
			String body = "{\"summary\":\"本周不收购任何东西，只卖库存\",\"items\":[{\"item\":\"torch\",\"listed\":true,\"sell\":1.00,\"buy\":0.50},{\"item\":\"coal\",\"listed\":true,\"sell\":8.00,\"buy\":4.00}],\"buybacks\":[]}";
			WeeklyReview.Result r = WeeklyReview.parse(body, b.snapshotEntries(), b.snapshotEntries(), catalog(), cfg());
			assertNotNull(r); assertTrue(r.buybacks().isEmpty()); assertEquals(Set.of("torch", "coal"), r.listed());
			assertTrue(b.applyPriceReview("2026-W51", r.prices(), r.listed(), r.buybacks(), r.summary()));
			for (MerchantBook.Entry e : b.snapshotEntries()) {
				assertFalse(e.buyback, e.itemId + " 不应被收购");
				assertEquals(0, e.buyLimit);
				assertFalse(e.sellable);
			}
			assertEquals(32, b.entry("coal").stock); // 库存不受影响
			assertEquals("本周不收购任何东西，只卖库存", b.lastPriceReviewSummary());
			// 再测 items 为空且 buybacks=[]：无上架无收购 => 无效结果，保持原状态（不覆盖上周）。
			assertNull(WeeklyReview.parse("{\"summary\":\"空\",\"items\":[],\"buybacks\":[]}", b.snapshotEntries(), b.snapshotEntries(), catalog(), cfg()));
			assertEquals("2026-W51", b.lastPriceReviewWeek()); assertTrue(b.entry("torch").listed);
		} finally { deleteQuietly(file); }
	}

	@Test void summaryIsTruncatedTo400AndUnknownBuybackIdsIgnored() {
		MerchantBook.Entry torch = entry("torch", "火把", 10);
		String longSummary = "经".repeat(500);
		String body = "{\"summary\":\"" + longSummary + "\",\"buybacks\":[{\"item\":\"ghost\",\"sell\":10,\"buy\":5,\"max\":2},{\"item\":\"torch\",\"sell\":0,\"buy\":0.5,\"max\":2},{\"item\":\"coal\",\"sell\":8,\"buy\":-1,\"max\":2},{\"item\":\"stone\",\"sell\":2,\"buy\":0.8,\"max\":2}]}";
		// 原价 100 的 diamond 不在 allEntries 里、也不在 catalogBuy 之外：它真实存在于 catalog，允许。
		MerchantBook.Entry diamond = entry("diamond", "钻石", 0);
		WeeklyReview.Result r = WeeklyReview.parse(body, List.of(torch), List.of(torch, diamond), catalog(), cfg());
		assertNotNull(r);
		// Brain.text 用 LlmClient.truncate(…,400)：最多保留 400 个码点，截断时追加一个省略号。
		assertEquals(401, r.summary().length()); assertTrue(r.summary().startsWith("经".repeat(400))); assertTrue(r.summary().endsWith("…"));
		assertEquals(Set.of("stone"), r.buybacks().keySet()); // ghost 不存在；torch sell=0 丢弃；coal buy<0 丢弃
		assertFalse(r.listed().contains("ghost"));
		String raw = "售".repeat(600);
		String capped = "{\"summary\":\"" + raw + "\",\"items\":[{\"item\":\"torch\",\"listed\":true,\"sell\":1,\"buy\":0.5}]}";
		WeeklyReview.Result r2 = WeeklyReview.parse(capped, List.of(torch), List.of(torch), catalog(), cfg());
		assertNotNull(r2); assertEquals(401, r2.summary().length()); assertTrue(r2.summary().startsWith("售".repeat(400)));
		// 无 summary 字段：空串。
		WeeklyReview.Result r3 = WeeklyReview.parse("{\"items\":[{\"item\":\"torch\",\"listed\":true,\"sell\":1,\"buy\":0.5}]}", List.of(torch), List.of(torch), catalog(), cfg());
		assertNotNull(r3); assertEquals("", r3.summary());
	}

	@Test void buybackPricesAreClampedToCatalogAndWeeklyFactorRange() {
		MerchantBook.Entry torch = entry("torch", "火把", 0);
		MerchantBook.Entry coal = entry("coal", "煤炭", 0);
		List<MerchantBook.Entry> all = List.of(torch, coal);
		// torch 原价 1.00：sell 原始 99 -> 1.15；buy 原始 99 -> 0.55（<= 1.15*0.85=0.9775 不触发盈利压缩）。
		// coal 原价 8.00：sell 原始 0.01 -> 6.80；buy 原始 0.01 -> 2.40（buyMin）；buy 原始 99 -> 4.40（buyMax）。
		String body = "{\"buybacks\":[{\"item\":\"torch\",\"sell\":99,\"buy\":99,\"max\":2},{\"item\":\"coal\",\"sell\":0.01,\"buy\":0.01,\"max\":2},{\"item\":\"coal\",\"sell\":99,\"buy\":99,\"max\":3}]}";
		WeeklyReview.Result r = WeeklyReview.parse(body, List.of(), all, catalog(), cfg());
		assertNotNull(r);
		WeeklyReview.Buyback t = r.buybacks().get("torch");
		assertEquals(0, t.sell().compareTo(new BigDecimal("1.15"))); assertEquals(0, t.buy().compareTo(new BigDecimal("0.55")));
		WeeklyReview.Buyback c = r.buybacks().get("coal");
		assertEquals(0, c.sell().compareTo(new BigDecimal("9.20"))); // 后一条覆盖：99 -> sellMax 1.15*8=9.20
		assertEquals(0, c.buy().compareTo(new BigDecimal("4.40"))); // 99 -> buyMax 0.55*8=4.40，<= 9.20*0.85=7.82
		assertEquals(3, c.limit());
		assertTrue(t.buy().compareTo(t.sell().multiply(new BigDecimal("0.85"))) <= 0);
		assertTrue(c.buy().compareTo(c.sell().multiply(new BigDecimal("0.85"))) <= 0);
		// buy 被夹到 buyMin 后的结果也验证一个：coal 仅给一条 sell=6.80（sellMin）、buy=0.01 -> buyMin=2.40。
		WeeklyReview.Result low = WeeklyReview.parse("{\"buybacks\":[{\"item\":\"coal\",\"sell\":0.01,\"buy\":0.01,\"max\":2}]}", List.of(), all, catalog(), cfg());
		assertNotNull(low); WeeklyReview.Buyback lb = low.buybacks().get("coal");
		assertEquals(0, lb.sell().compareTo(new BigDecimal("6.80"))); assertEquals(0, lb.buy().compareTo(new BigDecimal("2.40")));
		// 金额字符串、非法金额（0/负数/非数字/缺字段）处理。
		String strings = "{\"buybacks\":[{\"item\":\"coal\",\"sell\":\"8.00\",\"buy\":\"3.20\",\"max\":\"4\"},{\"item\":\"torch\",\"sell\":\"free\",\"buy\":0.5,\"max\":2}]}";
		WeeklyReview.Result sr = WeeklyReview.parse(strings, List.of(), all, catalog(), cfg());
		assertNotNull(sr); assertEquals(Set.of("coal"), sr.buybacks().keySet()); assertEquals(4, sr.buybacks().get("coal").limit());
		assertEquals(0, sr.buybacks().get("coal").buy().compareTo(new BigDecimal("3.20")));
	}

	private static ShopkeeperConfig cfgFixed() { return ShopkeeperConfigProbe.config(); }

	private static ShopkeeperConfig withWeekly(ShopkeeperConfig.Weekly weekly) {
		ShopkeeperConfig c = ShopkeeperConfigProbe.config();
		return new ShopkeeperConfig(c.api(), c.shopkeeper(), c.bargain(), c.limits(), c.events(), c.chat(), c.welcome(), c.banter(), c.shop(), weekly);
	}

}
