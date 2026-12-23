package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.news.api.FinanceItem;
import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.MarketConfig;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.MarketState;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 财经新闻数据源测试：用真实 MarketEngine（内存清算）跑行情/营收/结算，
 * 验证财经新闻的每个数字都来自真实状态，且读取新闻不会改动任何行情。
 */
class StockFinanceNewsTest {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
	private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-00000000000b");

	/** 与插件里 itemName 相同的映射（只取测试涉及的分红物品）。 */
	private static final UnaryOperator<String> NAMES = name -> switch (name) {
		case "BREAD" -> "面包";
		case "RAW_GOLD" -> "粗金";
		case "IRON_INGOT" -> "铁锭";
		case "COOKED_COD" -> "熟鳕鱼";
		case "EMERALD" -> "绿宝石";
		default -> name;
	};

	private record Fix(MarketEngineTest.FakeClearing clearing, MarketEngine engine) {
	}

	private static MarketConfig config() {
		return new MarketConfig(2, new BigDecimal("0.005"), BigDecimal.ZERO, new BigDecimal("0.05"), 50,
			BigDecimal.ZERO, BigDecimal.ZERO, 86_400_000L, 30, 60, 200, 100);
	}

	private static Map<String, CompanySpec> specs() {
		Map<String, CompanySpec> map = new LinkedHashMap<>();
		map.put("FARM", new CompanySpec("FARM", "金穗农庄", "WHEAT", "种地养公司：收获的每一份农作物都是它的营收", 200, 120,
			new BigDecimal("10.00"), new BigDecimal("1500.00"), new BigDecimal("1.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"BREAD", new BigDecimal("3.00"), Map.of("WHEAT", new BigDecimal("1.00"), "PUMPKIN", new BigDecimal("3.00")), BigDecimal.ONE));
		map.put("MINE", new CompanySpec("MINE", "深岩矿业", "DIAMOND_PICKAXE", "挖矿养公司：生存模式挖掉的矿石都算它的产量", 160, 80,
			new BigDecimal("15.00"), new BigDecimal("5000.00"), new BigDecimal("4.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"RAW_GOLD", new BigDecimal("16.00"), Map.of("DIAMOND_ORE", new BigDecimal("10.00")), new BigDecimal("0.50")));
		map.put("STEEL", new CompanySpec("STEEL", "赤炉钢铁", "IRON_INGOT", "炼铁养公司：从熔炉、高炉亲手取出的铁锭算它的营收", 120, 60,
			new BigDecimal("12.00"), new BigDecimal("800.00"), new BigDecimal("3.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"IRON_INGOT", new BigDecimal("15.00"), Map.of("IRON_INGOT", new BigDecimal("1.50")), new BigDecimal("0.50")));
		map.put("FISH", new CompanySpec("FISH", "蓝湾渔业", "COD", "钓鱼养公司：每次成功收竿都给它带来营收", 80, 40,
			new BigDecimal("8.00"), new BigDecimal("300.00"), new BigDecimal("0.50"), new BigDecimal("0.5"), BigDecimal.ONE,
			"COOKED_COD", new BigDecimal("6.00"), Map.of("FISH", new BigDecimal("1.00")), BigDecimal.ZERO));
		map.put("TRADE", new CompanySpec("TRADE", "远方商行", "EMERALD", "做生意养公司：商店、市场、拍卖、收购的成交给它带来营收", 240, 120,
			new BigDecimal("20.00"), new BigDecimal("12000.00"), new BigDecimal("6.00"), new BigDecimal("0.5"), BigDecimal.ONE,
			"EMERALD", new BigDecimal("20.00"), Map.of(), BigDecimal.ZERO));
		return map;
	}

	private static Fix fix() {
		MarketEngineTest.FakeClearing clearing = new MarketEngineTest.FakeClearing();
		clearing.setPlayer(ALICE, "10000.00");
		clearing.setPlayer(BOB, "10000.00");
		clearing.setSystem("system:MINT", "-20000.00");
		MarketEngine engine = new MarketEngine(config(), specs(), new MarketState(), clearing, "exchange:stocks:");
		return new Fix(clearing, engine);
	}

	private static long at(int day, int hour) {
		return ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, ZONE).toInstant().toEpochMilli();
	}

	private static LocalDate date(int day) {
		return LocalDate.of(2026, 12, day);
	}

	private static FinanceItem find(List<FinanceItem> items, String id) {
		return items.stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
	}

	@Test
	void marketOverviewAndCompanyStoriesReflectRealTradesAndRevenue() {
		Fix f = fix();
		long day1 = at(19, 12);
		f.engine().bootstrap(day1);

		assertTrue(f.engine().buy(ALICE, "Alice", "STEEL", 10, day1));
		BigDecimal income = f.engine().recordOperatingIncome("STEEL", ALICE.toString(), "IRON_INGOT", 5, day1);
		assertEquals(0, new BigDecimal("7.50").compareTo(income));
		assertTrue(f.engine().buy(BOB, "Bob", "FARM", 3, day1));

		StockFinanceNews source = new StockFinanceNews(f.engine(), NAMES);
		List<FinanceItem> items = source.financeNews(date(19), date(19));
		assertNotNull(items);
		// 市场综述在前，五家公司新闻随后；当天没有结算，不产生分红公告
		FinanceItem market = items.get(0);
		assertEquals("market", market.id());
		assertEquals(FinanceItem.MARKET, market.category());
		String overview = String.join("\n", market.paragraphs());
		assertTrue(market.title().contains("2 家公司有成交") || market.title().contains("2 家公司"), market.title());
		assertTrue(overview.contains("合计成交 13 股"), overview);
		assertTrue(overview.contains("经营收入合计 7.50 金币"), overview);
		assertTrue(items.stream().noneMatch(item -> item.category().equals(FinanceItem.DIVIDEND)), "没有结算就不应有分红公告");
		assertEquals(6, items.size(), "1 条综述 + 5 条公司新闻");

		FinanceItem steel = find(items, "company:STEEL");
		assertNotNull(steel);
		String steelText = String.join("\n", steel.paragraphs());
		assertTrue(steel.title().contains("本期营收 7.50 金币"), steel.title());
		assertTrue(steelText.contains("从 12.00 变为"), steelText);
		assertTrue(steelText.contains("区间成交 10 股"), steelText);
		assertTrue(steelText.contains("炼铁养公司"), "公司新闻应解释真实经营来源: " + steelText);
		assertEquals(FinanceItem.UP, steel.tone(), "营收留存抬高每股价值，股价应为涨");

		FinanceItem farm = find(items, "company:FARM");
		assertNotNull(farm);
		String farmText = String.join("\n", farm.paragraphs());
		assertTrue(farm.title().contains("本期无经营收入") || farm.title().contains("本期成交 3 股"), farm.title());
		assertTrue(farmText.contains("区间成交 3 股"), farmText);

		FinanceItem mine = find(items, "company:MINE");
		assertNotNull(mine);
		assertTrue(mine.paragraphs().get(0).contains("从 15.00 变为 15.00"), "没有事件的 MINE 当天应持平: " + mine.paragraphs());
		assertTrue(String.join("\n", mine.paragraphs()).contains("区间内没有玩家与做市商成交"));
	}

	@Test
	void dividendStoryReportsActualDistributedItems() {
		Fix f = fix();
		long day1 = at(19, 12);
		f.engine().bootstrap(day1);
		assertTrue(f.engine().buy(ALICE, "Alice", "FARM", 20, day1));
		BigDecimal income = f.engine().recordOperatingIncome("FARM", null, "WHEAT", 20, day1);
		assertEquals(20, income.intValueExact());
		// 周期结束：先扣成本，再按持股比例把分红池折成实物（10 金币 / 3.00 = 3 份，Alice 是唯一股东）
		long day2 = at(20, 0);
		MarketEngine.SettlementResult settled = f.engine().settle(day2);
		assertEquals(3, settled.distributed.getOrDefault("FARM", 0), "本次结算应发 3 个面包: " + settled.distributed);
		assertEquals(1, settled.grants.size(), "只有 Alice 一个股东，应产生一笔发放记录");
		assertEquals(3, settled.grants.get(0).count(), "这一笔发放 3 个面包");

		StockFinanceNews source = new StockFinanceNews(f.engine(), NAMES);
		List<FinanceItem> items = source.financeNews(date(19), date(20));
		FinanceItem dividend = find(items, "dividend:FARM");
		assertNotNull(dividend, "FARM 在区间内有结算且分红池非空，应有分红公告");
		assertEquals(FinanceItem.DIVIDEND, dividend.category());
		assertEquals("FARM", dividend.code());
		assertEquals("BREAD", dividend.icon());
		assertTrue(dividend.title().contains("3 个面包"), dividend.title());
		String text = String.join("\n", dividend.paragraphs());
		assertTrue(text.contains("分红池 10.00 金币"), text);
		assertTrue(text.contains("3 个面包"), text);
		assertTrue(text.contains("2026-12-20"), text);
		// 其他公司没有营收、没有分红池 → 没有分红公告
		assertEquals(5, items.stream().filter(item -> item.category().equals(FinanceItem.DIVIDEND)).count() + 4,
			"只有 FARM 有可公告的分红");
		assertEquals(null, find(items, "dividend:MINE"));

		// 同一周里带营收与成交的日 K 线汇总到 FARM 公司新闻
		FinanceItem farm = find(items, "company:FARM");
		assertNotNull(farm);
		assertTrue(String.join("\n", farm.paragraphs()).contains("区间经营收入 20.00 金币"));
	}

	@Test
	void noShareholdersRollsPoolAndAnnouncesCarryover() {
		Fix f = fix();
		long day1 = at(19, 12);
		f.engine().bootstrap(day1);
		f.engine().recordOperatingIncome("MINE", null, "DIAMOND_ORE", 10, day1); // 100 金币营收，50 进分红池
		long day2 = at(20, 0);
		MarketEngine.SettlementResult settled = f.engine().settle(day2);
		assertTrue(settled.distributed.isEmpty(), "无人持股不能派发实物");
		assertTrue(settled.carriedPool.get("MINE").signum() > 0, "无人持股分红池滚存");

		StockFinanceNews source = new StockFinanceNews(f.engine(), NAMES);
		List<FinanceItem> items = source.financeNews(date(20), date(20));
		FinanceItem dividend = find(items, "dividend:MINE");
		assertNotNull(dividend);
		assertTrue(dividend.title().contains("滚存"), dividend.title());
		String text = String.join("\n", dividend.paragraphs());
		assertTrue(text.contains("没有玩家持股"), text);
		assertTrue(text.contains("50.00 金币"), text);
	}

	@Test
	void moneyAndRevenueDoNotLeakFromFutureDays() {
		Fix f = fix();
		long day1 = at(19, 12);
		f.engine().bootstrap(day1);
		f.engine().recordOperatingIncome("STEEL", null, "IRON_INGOT", 2, day1); // 3.00
		long day2 = at(20, 12);
		f.engine().recordOperatingIncome("STEEL", null, "IRON_INGOT", 10, day2); // 15.00
		StockFinanceNews source = new StockFinanceNews(f.engine(), NAMES);
		FinanceItem d1 = find(source.financeNews(date(19), date(19)), "company:STEEL");
		assertNotNull(d1);
		assertTrue(d1.title().contains("3.00 金币"), "19 日只应包含 19 日营收: " + d1.title());
		assertFalse(d1.title().contains("18.00"), "不能把 20 日营收混进 19 日新闻");
		FinanceItem both = find(source.financeNews(date(19), date(20)), "company:STEEL");
		assertNotNull(both);
		assertTrue(both.title().contains("18.00 金币"), "两天区间合计 18.00: " + both.title());
		assertTrue(source.financeNews(date(10), date(12)).isEmpty(), "没有任何日线/结算的区间应为空");
		assertTrue(source.financeNews(date(20), date(19)).isEmpty(), "起止颠倒应为空");
	}

	@Test
	void haltedCompanyGetsRiskWarningAndReadingNewsIsReadOnly() {
		Fix f = fix();
		long day1 = at(19, 12);
		f.engine().bootstrap(day1);
		assertTrue(f.engine().halt("STEEL", "熔炉检修"));
		StockFinanceNews source = new StockFinanceNews(f.engine(), NAMES);
		String before = klineText(f.engine(), day1);
		BigDecimal valueBefore = f.engine().valueOf("STEEL");
		BigDecimal cashBefore = f.clearing().of("exchange:stocks:steel");
		List<FinanceItem> items = source.financeNews(date(19), date(19));
		FinanceItem steel = find(items, "company:STEEL");
		assertNotNull(steel);
		assertTrue(String.join("\n", steel.paragraphs()).contains("风险提示：该公司已停牌（熔炉检修）"));
		FinanceItem market = items.get(0);
		assertTrue(String.join("\n", market.paragraphs()).contains("停牌提示：目前有 1 家公司处于停牌状态"));
		// 只读：行情、账本、K 线均未改变
		assertEquals(0, valueBefore.compareTo(f.engine().valueOf("STEEL")));
		assertEquals(0, cashBefore.compareTo(f.clearing().of("exchange:stocks:steel")));
		assertEquals(before, klineText(f.engine(), day1));
	}

	/** KlineBar 没有重写 equals，用字段文本比较 K 线前后是否变化。 */
	private static String klineText(MarketEngine engine, long now) {
		StringBuilder text = new StringBuilder();
		for (var bar : engine.klines("STEEL", now, 30)) {
			text.append(bar.epochDay).append('|').append(bar.open).append('|').append(bar.high).append('|').append(bar.low)
				.append('|').append(bar.close).append('|').append(bar.volumeShares).append('|').append(bar.volumeValue)
				.append('|').append(bar.revenue).append(';');
		}
		return text.toString();
	}
}
