package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.stocks.core.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MarketEngine 纯 Java 核心测试：不依赖 Bukkit，用内存假 Clearing 模拟 economy 的
 * 玩家钱包 + 做市专户 + MINT + TAX 复式记账（每一笔都校验账本合计为 0）。
 */
class MarketEngineTest {
	private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
	private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-00000000000b");

	/** 内存清算：accounts 包含 player:*、system:MINT、system:TAX、exchange:stocks:*；每笔都保持合计 0。 */
	static final class FakeClearing implements MarketEngine.Clearing {
		final Map<String, BigDecimal> accounts = new LinkedHashMap<>();
		final List<String> ledger = new ArrayList<>();

		FakeClearing() {
			accounts.put("system:MINT", BigDecimal.ZERO);
			accounts.put("system:TAX", BigDecimal.ZERO);
		}

		void setPlayer(UUID id, String amount) {
			accounts.put("player:" + id, new BigDecimal(amount));
		}

		void setSystem(String key, String amount) {
			accounts.put(key, new BigDecimal(amount));
		}

		BigDecimal of(String key) {
			return accounts.getOrDefault(key, BigDecimal.ZERO);
		}

		private void commit(Map<String, BigDecimal> deltas, String reason) {
			BigDecimal sum = BigDecimal.ZERO;
			for (var e : deltas.entrySet()) {
				sum = sum.add(e.getValue());
			}
			assertEquals(0, sum.signum(), "账本分录合计必须为 0: " + reason);
			for (var e : deltas.entrySet()) {
				BigDecimal current = accounts.getOrDefault(e.getKey(), BigDecimal.ZERO);
				BigDecimal next = current.add(e.getValue());
				assertTrue(next.signum() >= 0 || e.getKey().equals("system:MINT"), "账户不得为负: " + e.getKey());
				accounts.put(e.getKey(), next);
			}
			ledger.add(reason);
		}

		@Override
		public SetupResult setup(String key, BigDecimal openingBalance, String reason) {
			if (accounts.containsKey(key)) {
				return new SetupResult(true, false, false, accounts.get(key), "");
			}
			accounts.put(key, BigDecimal.ZERO);
			boolean granted = openingBalance != null && openingBalance.signum() > 0;
			if (granted) {
				Map<String, BigDecimal> d = new LinkedHashMap<>();
				d.put("system:MINT", openingBalance.negate());
				d.put(key, openingBalance);
				commit(d, reason);
			}
			return new SetupResult(true, true, granted, accounts.get(key), "");
		}

		@Override
		public boolean hasAccount(String key) {
			return accounts.containsKey(key);
		}

		@Override
		public void ensureAccount(String key) {
			accounts.putIfAbsent(key, BigDecimal.ZERO.setScale(2));
		}

		@Override
		public BigDecimal balance(String key) {
			return accounts.getOrDefault(key, BigDecimal.ZERO.setScale(2));
		}

		@Override
		public boolean fund(String key, BigDecimal amount, String reason) {
			if (!accounts.containsKey(key) || amount.signum() <= 0) return false;
			Map<String, BigDecimal> d = new LinkedHashMap<>();
			d.put("system:MINT", amount.negate());
			d.put(key, amount);
			commit(d, reason);
			return true;
		}

		@Override
		public PayResult playerPays(String key, UUID playerId, BigDecimal goods, BigDecimal tax, String reason, String ref) {
			String player = "player:" + playerId;
			BigDecimal total = goods.add(tax);
			if (of(player).compareTo(total) < 0) return PayResult.fail("INSUFFICIENT_FUNDS", "余额不足");
			Map<String, BigDecimal> d = new LinkedHashMap<>();
			d.put(player, total.negate());
			d.put(key, goods);
			if (tax.signum() > 0) d.put("system:TAX", tax);
			commit(d, reason);
			return PayResult.ok();
		}

		@Override
		public PayResult accountPays(String key, UUID playerId, BigDecimal gross, BigDecimal tax, String reason, String ref) {
			if (of(key).compareTo(gross) < 0) return PayResult.fail("INSUFFICIENT_FUNDS", "做市商现金不足");
			String player = "player:" + playerId;
			Map<String, BigDecimal> d = new LinkedHashMap<>();
			d.put(key, gross.negate());
			d.put(player, gross.subtract(tax));
			if (tax.signum() > 0) d.put("system:TAX", tax);
			commit(d, reason);
			return PayResult.ok();
		}
	}

	private static MarketConfig config(long periodMillis) {
		return new MarketConfig(2, new BigDecimal("0.005"), BigDecimal.ZERO, new BigDecimal("0.05"), 50,
			BigDecimal.ZERO, BigDecimal.ZERO, periodMillis, 30, 60, 200, 100);
	}

	private static Map<String, CompanySpec> specs() {
		Map<String, CompanySpec> map = new LinkedHashMap<>();
		map.put("STEEL", new CompanySpec("STEEL", "赤炉钢铁", "IRON_INGOT", "炼铁", 120, 60,
			new BigDecimal("12.00"), new BigDecimal("800.00"), new BigDecimal("3.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"IRON_INGOT", new BigDecimal("15.00"), Map.of("IRON_INGOT", new BigDecimal("1.50")), new BigDecimal("0.50")));
		map.put("FARM", new CompanySpec("FARM", "金穗农庄", "WHEAT", "种地", 200, 120,
			new BigDecimal("10.00"), new BigDecimal("1500.00"), new BigDecimal("1.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"BREAD", new BigDecimal("3.00"), Map.of("WHEAT", new BigDecimal("1.00"), "PUMPKIN", new BigDecimal("3.00")), BigDecimal.ONE));
		map.put("FISH", new CompanySpec("FISH", "蓝湾渔业", "COD", "钓鱼", 80, 40,
			new BigDecimal("8.00"), new BigDecimal("300.00"), new BigDecimal("0.50"), new BigDecimal("0.5"), BigDecimal.ONE,
			"COOKED_COD", new BigDecimal("6.00"), Map.of("FISH", new BigDecimal("1.00")), BigDecimal.ZERO));
		map.put("TRADE", new CompanySpec("TRADE", "远方商行", "EMERALD", "商贸", 240, 120,
			new BigDecimal("20.00"), new BigDecimal("12000.00"), new BigDecimal("6.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"EMERALD", new BigDecimal("20.00"), Map.of(), BigDecimal.ZERO));
		return map;
	}

	private record Fix(FakeClearing clearing, MarketEngine engine, MarketConfig cfg) {
	}

	private static Fix fix() {
		return fix(config(86_400_000L));
	}

	private static Fix fix(MarketConfig cfg) {
		FakeClearing clearing = new FakeClearing();
		clearing.setPlayer(ALICE, "1000.00");
		clearing.setPlayer(BOB, "1000.00");
		// 让 MINT 为负的已发行货币，模拟已有经济；开户注资后仍平衡
		clearing.setSystem("system:MINT", "-2000.00");
		MarketEngine engine = new MarketEngine(cfg, specs(), new MarketState(), clearing, "exchange:stocks:");
		return new Fix(clearing, engine, cfg);
	}

	/** 一个固定“当天中午”的时间戳，避免测试跨越真实日期边界。 */
	private static long noon() {
		return java.time.LocalDate.of(2026, 12, 19).atTime(12, 0).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
	}

	@Test void bootstrapCreatesMarketAccountsAndGrantsCapitalOnce() {
		Fix f = fix();
		List<String> opened = f.engine().bootstrap(noon());
		assertEquals(List.of("STEEL", "FARM", "FISH", "TRADE"), opened);
		assertEquals(new BigDecimal("800.00"), f.clearing().balance("exchange:stocks:steel"));
		assertEquals(new BigDecimal("1500.00"), f.clearing().balance("exchange:stocks:farm"));
		assertEquals(new BigDecimal("300.00"), f.clearing().balance("exchange:stocks:fish"));
		assertEquals(new BigDecimal("12000.00"), f.clearing().balance("exchange:stocks:trade"));
		// 账本合计始终为 0
		BigDecimal total = BigDecimal.ZERO;
		for (BigDecimal v : f.clearing().accounts.values()) total = total.add(v);
		assertEquals(0, total.signum());
		// 再 bootstrap 不重复发钱
		List<String> again = f.engine().bootstrap(noon());
		assertTrue(again.isEmpty());
		assertEquals(new BigDecimal("800.00"), f.clearing().balance("exchange:stocks:steel"));
		assertEquals(new BigDecimal("12000.00"), f.clearing().balance("exchange:stocks:trade"));
		assertEquals(0, f.clearing().balance("system:TAX").signum());
	}

	@Test void initialQuoteMatchesDesignAndBidAskAreAroundValue() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		MarketEngine.Quote q = f.engine().quote("STEEL");
		// V=12.00, s=0 -> mid 12.00; ask=ceil(12*1.005)=12.06; bid=floor(12*0.995)=11.94
		assertEquals(0, q.mid().compareTo(new BigDecimal("12.0000")));
		assertEquals(new BigDecimal("12.06"), q.ask());
		assertEquals(new BigDecimal("11.94"), q.bid());
		assertEquals(60, q.inventory());
		assertEquals(new BigDecimal("800.00"), q.cash());
		assertEquals(0, q.changePercent(2).signum());
	}

	@Test void buyTenSteelSharesUsesPerShareStepsAndMovesInventory() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 10, now), f.engine().lastError());
		// 逐股卖价：12.06 12.17 12.27 ... 12.97 合计 125.19
		MarketEngine.OrderPreview previewBefore = f.engine().previewBuy(BOB, "STEEL", 10, f.clearing().of("player:" + BOB));
		// 但 ALICE 已经买过：先校验 ALICE 实际扣款
		assertEquals(0, f.clearing().of("player:" + ALICE).compareTo(new BigDecimal("874.81")));
		assertEquals(new BigDecimal("925.19"), f.clearing().balance("exchange:stocks:steel"));
		assertEquals(50, f.engine().company("STEEL").inventory);
		assertEquals(10, f.engine().account(ALICE).stakes.get("STEEL").shares);
		assertEquals("125.19", f.engine().account(ALICE).stakes.get("STEEL").costBasis);
		// 买走后 mid = 12 * (1 + 10/120) = 13.00 -> 下一档 ask=13.07, bid=12.93
		MarketEngine.Quote after = f.engine().quote("STEEL");
		assertEquals(0, after.mid().compareTo(new BigDecimal("13.0000")));
		assertEquals(new BigDecimal("13.07"), after.ask());
		assertEquals(new BigDecimal("12.93"), after.bid());
		assertNotNull(previewBefore);
	}

	@Test void sellRestoresInventoryAndPaysWalletMinusTax() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 10, now));
		BigDecimal before = f.clearing().of("player:" + ALICE);
		MarketEngine.OrderPreview preview = f.engine().previewSell(ALICE, "STEEL", 10);
		assertTrue(preview.valid(), preview.error());
		assertTrue(f.engine().sell(ALICE, "Alice", "STEEL", 10, now + 1000), f.engine().lastError());
		assertEquals(60, f.engine().company("STEEL").inventory);
		assertEquals(0, f.engine().account(ALICE).stakes.get("STEEL").shares);
		assertEquals(0, f.clearing().of("player:" + ALICE).compareTo(before.add(preview.cashAmount())));
		assertEquals(0, f.engine().quote("STEEL").mid().compareTo(new BigDecimal("12.0000")));
	}

	@Test void sellRejectsMoreThanHeldAndWhenMarketCashIsShort() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		// 没有持仓
		assertFalse(f.engine().sell(ALICE, "Alice", "STEEL", 1, now));
		assertTrue(f.engine().lastError().contains("只持有"));
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 10, now));
		// 超持仓预览无效
		MarketEngine.OrderPreview tooMany = f.engine().previewSell(ALICE, "STEEL", 50);
		assertFalse(tooMany.valid());
		assertTrue(tooMany.error().contains("只持有"), tooMany.error());
		// 让 BOB 买走柜台剩余 50 股，专户现金大增（买盘的钱进了专户，800 -> 约 2438）
		assertTrue(f.engine().buy(BOB, "Bob", "STEEL", 50, now), f.engine().lastError());
		assertEquals(0, f.engine().company("STEEL").inventory);
		BigDecimal marketCash = f.clearing().balance("exchange:stocks:steel");
		// 构造现金不足：把专户大部分资金视为已用于其他用途（用 MINT 反向分录把专户现金降到 20.00，仍保持账本平衡）
		BigDecimal sweep = marketCash.subtract(new BigDecimal("20.00"));
		f.clearing().setSystem("system:MINT", f.clearing().of("system:MINT").subtract(sweep).toPlainString());
		f.clearing().accounts.put("exchange:stocks:steel", new BigDecimal("20.00"));
		marketCash = f.clearing().balance("exchange:stocks:steel");
		// ALICE 想卖 10 股（库存 0 时逐股买价下移，合计远超 20）：专户现金 20.00 不够，必须拒绝且不扣持仓
		MarketEngine.OrderPreview sellPreview = f.engine().previewSell(ALICE, "STEEL", 10);
		assertTrue(sellPreview.valid(), sellPreview.error());
		assertTrue(sellPreview.cashAmount().compareTo(marketCash) > 0, "该笔卖单金额应超过专户现金");
		boolean sold = f.engine().sell(ALICE, "Alice", "STEEL", 10, now);
		assertFalse(sold);
		assertTrue(f.engine().lastError().contains("现金不足"), f.engine().lastError());
		assertEquals(10, f.engine().account(ALICE).stakes.get("STEEL").shares, "失败不得扣持仓");
		assertEquals(0, f.engine().company("STEEL").inventory, "失败不得改库存");
		assertEquals(0, f.clearing().balance("exchange:stocks:steel").compareTo(marketCash), "失败不得动专户现金");
	}

	@Test void insufficientBalanceRejectedWithoutChangingAnything() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		// ALICE 余额 1000 无法买 50 股（约 700 多可以，改小余额）
		f.clearing().setPlayer(BOB, "5.00");
		assertFalse(f.engine().buy(BOB, "Bob", "STEEL", 1, noon()));
		assertTrue(f.engine().lastError().contains("余额不足"), f.engine().lastError());
		assertEquals(60, f.engine().company("STEEL").inventory);
		assertEquals(0, f.engine().account(BOB) == null ? 0 : f.engine().account(BOB).stakes.getOrDefault("STEEL", new Stake("STEEL")).shares);
		assertEquals(0, f.clearing().of("player:" + BOB).compareTo(new BigDecimal("5.00")));
	}

	@Test void operatingIncomeRaisesValueAndFillsDividendPool() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		// 50 个铁锭 × 1.50 = 75.00；留存 50% = 37.50 -> V += 37.50/120 = +0.3125
		BigDecimal income = f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 50, now);
		assertEquals(0, income.compareTo(new BigDecimal("75.00")));
		Company c = f.engine().company("STEEL");
		assertEquals(0, new BigDecimal(c.value).compareTo(new BigDecimal("12.3125")));
		assertEquals(0, new BigDecimal(c.cycleDividendPool).compareTo(new BigDecimal("37.50")));
		assertEquals(0, new BigDecimal(c.cycleRevenue).compareTo(new BigDecimal("75.00")));
		// mid 也随 V 上移
		assertEquals(0, f.engine().quote("STEEL").mid().compareTo(new BigDecimal("12.3125")));
	}

	@Test void dividendIsPaidInKindByShareRatioWithCarryAndNoShareholderRollover() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		// 先买股票：ALICE 10 股 BOB 10 股
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 10, now));
		assertTrue(f.engine().buy(BOB, "Bob", "STEEL", 10, now));
		// 记录 120 个铁锭经营收入 -> 180.00；分红池 = 90.00 -> 90/15 = 6 份
		f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 120, now);
		MarketEngine.SettlementResult result = f.engine().settle(now);
		// 各 3 份（6 × 10/20）
		assertEquals(6, result.distributed.get("STEEL").intValue());
		assertEquals(3, result.grants.stream().filter(g -> g.playerId().equals(ALICE.toString()) && g.code().equals("STEEL")).findFirst().orElseThrow().count());
		Stake a = f.engine().account(ALICE).stakes.get("STEEL");
		assertEquals(3, a.pendingItems.get("IRON_INGOT").intValue());
		assertEquals(10, a.shares);
		// 买卖不改变 V；营收 180 => 留存 90 => V += 90/120 = +0.75（12.00 -> 12.75）；经营成本 3.00 => -3/120 = -0.025 -> 12.725
		assertEquals(0, new BigDecimal(f.engine().company("STEEL").value).compareTo(new BigDecimal("12.725")));
		// 无股东时滚存：FARM 没有任何股东
		f.engine().recordOperatingIncome("FARM", ALICE.toString(), "WHEAT", 20, now);
		MarketEngine.SettlementResult second = f.engine().settle(now + 86_400_000L);
		assertTrue(second.distributed.getOrDefault("FARM", 0) == 0);
		assertTrue(second.carriedPool.get("FARM").signum() > 0);
		assertEquals(0, new BigDecimal(f.engine().company("FARM").cycleDividendPool).compareTo(second.carriedPool.get("FARM")));
	}

	@Test void dividendCarryAccumulatesFractionalSharesUntilWhole() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		// 买 FARM 1 股；FARM 分红品面包 unitValue 3.00，留存 50%
		assertTrue(f.engine().buy(ALICE, "Alice", "FARM", 1, now));
		// 营收 3.00 -> 分红池 1.50 -> 0.5 份面包 -> 不足 1，不发放，零头 0.5
		f.engine().recordOperatingIncome("FARM", ALICE.toString(), "PUMPKIN", 1, now);
		MarketEngine.SettlementResult r1 = f.engine().settle(now);
		assertTrue(r1.grants.isEmpty());
		Stake stake = f.engine().account(ALICE).stakes.get("FARM");
		assertEquals(0, new BigDecimal(stake.dividendCarry).compareTo(new BigDecimal("0.5")));
		assertTrue(stake.pendingItems.isEmpty());
		// 下一周期营收 3.00 -> +0.5 份，累计 1.0 -> 发 1 个面包，零头 0
		f.engine().recordOperatingIncome("FARM", ALICE.toString(), "PUMPKIN", 1, now + 86_400_000L);
		MarketEngine.SettlementResult r2 = f.engine().settle(now + 86_400_000L);
		assertEquals(1, r2.distributed.get("FARM").intValue());
		assertEquals(1, stake.pendingItems.get("BREAD").intValue());
		assertEquals(0, new BigDecimal(stake.dividendCarry).signum());
		// 标记领取后进入 received
		f.engine().markClaimed(ALICE, "FARM", "BREAD", 1);
		assertTrue(stake.pendingItems.isEmpty());
		assertEquals(1, stake.receivedItems.get("BREAD").intValue());
	}

	@Test void marketRevenueIsChargedOnlyOnRealTradesAtFivePercent() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		UUID actor = ALICE;
		// 真实商店成交：玩家支出 103（货款100 + 税3），税进 TAX；商行计入 100×5%=5.00
		List<StockEvents.LedgerEntry> shop = List.of(
			new StockEvents.LedgerEntry("player:" + ALICE, new BigDecimal("-103.00")),
			new StockEvents.LedgerEntry("system:MINT", new BigDecimal("100.00")),
			new StockEvents.LedgerEntry("system:TAX", new BigDecimal("3.00"))
		);
		StockEvents.TradeContribution c = StockEvents.tradeContribution("SHOP_BUY", shop);
		assertNotNull(c);
		assertEquals(0, c.grossWithoutTax().compareTo(new BigDecimal("100.00")));
		BigDecimal rev = f.engine().recordTradeRevenue(actor, c.label(), c.grossWithoutTax(), now);
		assertEquals(0, rev.compareTo(new BigDecimal("5.00")));
		// 市场成交（买家 100 出，卖家 97 收，税 3）：按成交额 100 抽 5% = 5.00
		List<StockEvents.LedgerEntry> market = List.of(
			new StockEvents.LedgerEntry("player:" + BOB, new BigDecimal("-100.00")),
			new StockEvents.LedgerEntry("player:" + ALICE, new BigDecimal("97.00")),
			new StockEvents.LedgerEntry("system:TAX", new BigDecimal("3.00"))
		);
		assertEquals(0, StockEvents.tradeContribution("MARKET_BUY", market).grossWithoutTax().compareTo(new BigDecimal("100.00")));
		// 拍卖落槌：escrow 出 200
		List<StockEvents.LedgerEntry> auction = List.of(
			new StockEvents.LedgerEntry("escrow:AUCTION", new BigDecimal("-200.00")),
			new StockEvents.LedgerEntry("player:" + ALICE, new BigDecimal("194.00")),
			new StockEvents.LedgerEntry("system:TAX", new BigDecimal("6.00"))
		);
		assertEquals(0, StockEvents.tradeContribution("AUCTION_SETTLE", auction).grossWithoutTax().compareTo(new BigDecimal("200.00")));
		// 非成交类不算
		assertNull(StockEvents.tradeContribution("PAY", shop));
		assertNull(StockEvents.tradeContribution("STOCK_BUY", shop));
		assertNull(StockEvents.tradeContribution("MARKET_FEE", shop));
		assertNull(StockEvents.tradeContribution("SHOP_REFUND", shop));
		// 股票买卖本身不经 recordTradeRevenue，也不产生商行营收
		assertEquals(0, new BigDecimal(f.engine().company("TRADE").cycleRevenue).compareTo(new BigDecimal("5.00")));
	}

	@Test void tradeTaxIsAddedOnBuyAndDeductedOnSell() {
		MarketConfig taxed = new MarketConfig(2, new BigDecimal("0.005"), new BigDecimal("0.03"), new BigDecimal("0.05"), 50,
			BigDecimal.ZERO, BigDecimal.ZERO, 86_400_000L, 30, 60, 200, 100);
		Fix f = fix(taxed);
		f.engine().bootstrap(noon());
		long now = noon();
		MarketEngine.OrderPreview p = f.engine().previewBuy(ALICE, "STEEL", 10, f.clearing().of("player:" + ALICE));
		// 货款 125.19；税 ceil(125.19*0.03)=3.76；合计 128.95
		assertEquals(0, p.goodsTotal().compareTo(new BigDecimal("125.19")));
		assertEquals(0, p.tax().compareTo(new BigDecimal("3.76")));
		assertEquals(0, p.cashAmount().compareTo(new BigDecimal("128.95")));
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 10, now), f.engine().lastError());
		assertEquals(0, f.clearing().of("player:" + ALICE).compareTo(new BigDecimal("1000.00").subtract(new BigDecimal("128.95"))));
		assertEquals(0, f.clearing().balance("system:TAX").compareTo(new BigDecimal("3.76")));
		MarketEngine.OrderPreview s = f.engine().previewSell(ALICE, "STEEL", 10);
		assertEquals(0, s.cashAmount().compareTo(s.goodsTotal().subtract(s.tax())));
		assertTrue(f.engine().sell(ALICE, "Alice", "STEEL", 10, now + 1000));
		// 买卖后税收累计增加
		assertTrue(f.clearing().balance("system:TAX").compareTo(new BigDecimal("3.76")) > 0);
	}

	@Test void maxAffordableBuyMatchesActualCharge() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		UUID carol = UUID.randomUUID();
		f.clearing().setPlayer(carol, "300.00");
		int max = f.engine().maxAffordableBuy(carol, "STEEL", new BigDecimal("300.00"));
		assertTrue(max > 0);
		MarketEngine.OrderPreview preview = f.engine().previewBuy(carol, "STEEL", max, new BigDecimal("300.00"));
		assertTrue(preview.valid());
		assertTrue(preview.cashAmount().compareTo(new BigDecimal("300.00")) <= 0);
		assertFalse(f.engine().previewBuy(carol, "STEEL", max + 1, new BigDecimal("300.00")).valid());
		assertTrue(f.engine().buy(carol, "Carol", "STEEL", max, noon()), f.engine().lastError());
		assertEquals(0, f.clearing().of("player:" + carol).compareTo(new BigDecimal("300.00").subtract(preview.cashAmount())));
	}

	@Test void auditChecksPassForConservedShares() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long now = noon();
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 12, now));
		assertTrue(f.engine().buy(BOB, "Bob", "FARM", 30, now));
		assertTrue(f.engine().sell(ALICE, "Alice", "STEEL", 2, now));
		for (MarketEngine.AuditCheck check : f.engine().auditChecks()) {
			assertTrue(check.passed(), check.name() + " -> " + check.detail());
		}
	}

	@Test void klineAggregatesTradesAndRendersChart() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		long day1 = noon();
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 5, day1));
		long day2 = day1 + 86_400_000L;
		assertTrue(f.engine().buy(BOB, "Bob", "STEEL", 3, day2));
		f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 100, day2);
		List<KlineBar> bars = f.engine().klines("STEEL", day2 + 1000, 30);
		assertTrue(bars.size() >= 2, "应有至少两天 K 线: " + bars.size());
		KlineBar d1 = bars.get(bars.size() - 2);
		assertEquals(MarketEngine.epochDay(day1), d1.epochDay);
		assertEquals(5, d1.volumeShares);
		assertTrue(d1.high.compareTo(d1.low) >= 0);
		KlineBar d2 = bars.get(bars.size() - 1);
		assertTrue(d2.volumeShares >= 3);
		assertTrue(d2.revenue.signum() > 0);
		List<String> lines = KlineChart.render("STEEL 日K", bars, 8);
		assertTrue(lines.size() >= 10);
		for (String line : lines) {
			assertFalse(line.contains("null"), line);
		}
		assertTrue(lines.stream().anyMatch(l -> l.contains("█") || l.contains("│")), "应画出蜡烛实体或影线");
		assertFalse(KlineChart.sparkline(List.of(new BigDecimal("10"), new BigDecimal("12"), new BigDecimal("11"))).isBlank());
	}

	@Test void haltResumeAndFundWork() {
		Fix f = fix();
		f.engine().bootstrap(noon());
		assertTrue(f.engine().halt("STEEL", "测试停牌"));
		assertFalse(f.engine().buy(ALICE, "Alice", "STEEL", 1, noon()));
		assertTrue(f.engine().lastError().contains("停牌"), f.engine().lastError());
		assertTrue(f.engine().resume("STEEL"));
		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 1, noon()), f.engine().lastError());
		BigDecimal before = f.clearing().balance("exchange:stocks:steel");
		assertTrue(f.engine().fundCompany("STEEL", new BigDecimal("500.00"), "STOCK_EXCHANGE_ADMIN_FUND"));
		assertEquals(0, f.clearing().balance("exchange:stocks:steel").compareTo(before.add(new BigDecimal("500.00"))));
	}

	@Test void perPlayerCycleCapLimitsContributionPerCycle() {
		MarketConfig capped = new MarketConfig(2, new BigDecimal("0.005"), BigDecimal.ZERO, new BigDecimal("0.05"), 50,
			BigDecimal.ZERO, new BigDecimal("20.00"), 86_400_000L, 30, 60, 200, 100);
		Fix f = fix(capped);
		f.engine().bootstrap(noon());
		long now = noon();
		// 单玩家本期最多计 20.00：60 个铁锭 × 1.50 = 90 -> 截到 20
		BigDecimal first = f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 60, now);
		assertEquals(0, first.compareTo(new BigDecimal("20.00")));
		// 同周期再刷不再计入
		assertEquals(0, f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 10, now).signum());
		// 另一玩家独立额度
		assertTrue(f.engine().recordOperatingIncome("STEEL", BOB.toString(), "IRON_INGOT", 3, now).signum() > 0);
		// 跨周期恢复
		f.engine().settle(now);
		assertTrue(f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 1, now + 86_400_000L).signum() > 0);
	}

	@Test void nextBoundaryAlignsToMidnightAndHour() {
		Fix f = fix();
		long noon = noon();
		long next = f.engine().nextBoundary(noon);
		java.time.ZonedDateTime z = java.time.Instant.ofEpochMilli(next).atZone(java.time.ZoneId.of("Asia/Shanghai"));
		assertEquals(0, z.getHour());
		assertEquals(0, z.getMinute());
		assertEquals(20, z.getDayOfMonth());
		Fix hourly = fix(config(3_600_000L));
		long h = hourly.engine().nextBoundary(noon);
		assertEquals(0, java.time.Instant.ofEpochMilli(h).atZone(java.time.ZoneId.of("Asia/Shanghai")).getMinute());
		assertEquals(13, java.time.Instant.ofEpochMilli(h).atZone(java.time.ZoneId.of("Asia/Shanghai")).getHour());
	}
}
