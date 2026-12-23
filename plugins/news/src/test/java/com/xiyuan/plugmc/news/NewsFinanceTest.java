package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.FinanceItem;
import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsWeek;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 财经新闻板块的纯逻辑测试：实时附加、跨周定格、失败降级、旧周报补快照、聊天栏格式。 */
class NewsFinanceTest {
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

	private static long millis(int year, int month, int day, int hour) {
		return ZonedDateTime.of(year, month, day, hour, 0, 0, 0, ZONE).toInstant().toEpochMilli();
	}

	private static FinanceItem market(String title, String tone) {
		return new FinanceItem("market", FinanceItem.MARKET, "", title, "GOLD_INGOT",
			List.of("全市场综述：" + title, "第二段：经营收入 12.00 金币。"), tone);
	}

	private static FinanceItem company(String code, String title, String tone) {
		return new FinanceItem("company:" + code, FinanceItem.COMPANY, code, title, "WHEAT",
			List.of("股价从 10.00 变为 10.50（+5.00%）。"), tone);
	}

	@Test
	void previewAttachesLiveFinanceWithoutPersisting() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("DIAMOND_ORE", 3);
		NewsIssue preview = ledger.preview(ZONE, week -> {
			assertEquals("2026-W51", week.key());
			return List.of(market("5 家公司 3 涨 2 跌，本期暂无成交", FinanceItem.UP), company("FARM", "金穗农庄本周无营收", FinanceItem.FLAT));
		});
		assertFalse(preview.published());
		assertEquals(2, preview.finance().size());
		assertEquals("market", preview.finance().get(0).id());
		assertEquals("FARM", preview.finance().get(1).code());
		assertEquals(3, preview.total(NewsLedger.MINERALS), "附带财经不应改变矿物统计");
		// 实时财经不写入周报快照：再次用默认方式预览时为空
		assertTrue(ledger.preview(ZONE).finance().isEmpty());
		assertTrue(ledger.publishedIssues().isEmpty());
	}

	@Test
	void rolloverFreezesFinanceIntoPublishedSnapshot() {
		long monday = millis(2026, 12, 14, 0);
		long nextMonday = millis(2026, 12, 21, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("DIAMOND_ORE", 5);
		List<FinanceItem> captured = List.of(
			market("财经快报：1 家公司上涨", FinanceItem.UP),
			company("FARM", "金穗农庄本期营收 20.00 金币，股价上涨 +1.00%", FinanceItem.UP),
			new FinanceItem("dividend:FARM", FinanceItem.DIVIDEND, "FARM", "分红公告：金穗农庄最近一次结算派发 3 个面包",
				"BREAD", List.of("本期分红池 9.00 金币。"), FinanceItem.NEUTRAL));
		boolean rolled = ledger.rollIfDue(nextMonday, ZONE, week -> {
			assertEquals("2026-W51", week.key());
			return captured;
		});
		assertTrue(rolled);
		NewsIssue published = ledger.publishedFor("2026-W51");
		assertTrue(published.published());
		assertEquals(3, published.finance().size());
		assertEquals("dividend:FARM", published.finance().get(2).id());
		assertEquals("BREAD", published.finance().get(2).icon());
		// 定格后数据源再变化也不会影响已发布快照
		ledger.addMineral("DIAMOND_ORE", 99);
		assertEquals(3, ledger.publishedFor("2026-W51").finance().size());
		assertEquals(5, ledger.publishedFor("2026-W51").total(NewsLedger.MINERALS));
		// 新的一周实时预览用新数据源，不影响上周快照
		ledger.addMineral("IRON_ORE", 1);
		NewsIssue current = ledger.preview(ZONE, week -> List.of(company("MINE", "深岩矿业：本周开盘", FinanceItem.FLAT)));
		assertEquals("2026-W52", current.week().key());
		assertEquals(1, current.finance().size());
		assertEquals("MINE", current.finance().get(0).code());
	}

	@Test
	void failingFinanceSourceNeverBlocksTheWeeklyReport() {
		long monday = millis(2026, 12, 14, 0);
		long nextMonday = millis(2026, 12, 21, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("DIAMOND_ORE", 7);
		assertTrue(ledger.rollIfDue(nextMonday, ZONE, week -> {
			throw new IllegalStateException("stocks not ready");
		}));
		NewsIssue published = ledger.publishedFor("2026-W51");
		assertTrue(published.published());
		assertEquals(7, published.total(NewsLedger.MINERALS), "财经数据源异常不能影响矿物周报");
		assertTrue(published.finance().isEmpty());
		NewsIssue preview = ledger.preview(ZONE, week -> null);
		assertTrue(preview.finance().isEmpty());
	}

	@Test
	void backfillOnlyFillsMissingFinanceSnapshotsOnce() {
		long monday = millis(2026, 12, 14, 0);
		long nextMonday = millis(2026, 12, 21, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		ledger.addMineral("DIAMOND_ORE", 2);
		assertTrue(ledger.rollIfDue(nextMonday, ZONE, week -> List.of()));
		assertTrue(ledger.publishedFor("2026-W51").finance().isEmpty());
		// 数据源后来才可用：给 W51 补一份财经快照
		assertTrue(ledger.updateFinance("2026-W51", List.of(company("FARM", "金穗农庄：补录快照", FinanceItem.DOWN))));
		assertEquals(1, ledger.publishedFor("2026-W51").finance().size());
		// 已有财经不会再次覆盖
		assertFalse(ledger.updateFinance("2026-W51", List.of(company("MINE", "不应覆盖", FinanceItem.UP))));
		assertEquals("金穗农庄：补录快照", ledger.publishedFor("2026-W51").finance().get(0).title());
		// 不存在的周/空数据直接忽略
		assertFalse(ledger.updateFinance("2026-W50", List.of(company("FARM", "x", FinanceItem.FLAT))));
		assertFalse(ledger.updateFinance("2026-W51", List.of()));
		assertFalse(ledger.updateFinance(null, List.of(company("FARM", "x", FinanceItem.FLAT))));
	}

	@Test
	void chatReportListsFinanceHeadlinesAndFinanceReportShowsFullText() {
		long monday = millis(2026, 12, 14, 0);
		NewsLedger ledger = NewsLedger.create(monday, ZONE);
		List<FinanceItem> finance = List.of(
			market("财经快报：5 家公司 3 涨 2 跌", FinanceItem.UP),
			company("FARM", "金穗农庄本期营收 20.00 金币，股价上涨 +1.00%", FinanceItem.UP),
			company("MINE", "深岩矿业本期无经营收入与成交，股价下跌 -0.67%", FinanceItem.DOWN));
		NewsIssue issue = ledger.preview(ZONE, week -> finance);
		String report = NewsFormat.chatReport(issue, ZONE, true, issue.finance());
		assertTrue(report.contains("矿物开采"), "原有周报内容仍在");
		assertTrue(report.contains("财经新闻"), "周报应列出财经新闻板块");
		assertTrue(report.contains("金穗农庄本期营收 20.00 金币"), report);
		assertTrue(report.contains("/news finance"), "应提示查看全文的入口");
		// 不带财经时（旧调用）不应出现财经标题
		assertFalse(NewsFormat.chatReport(issue, ZONE, true).contains("财经新闻"));

		String full = NewsFormat.financeReport("2026-W51 · 本周实时", finance);
		assertTrue(full.contains("2026-W51 · 本周实时"));
		assertTrue(full.contains("全市场综述"));
		assertTrue(full.contains("股价从 10.00 变为 10.50（+5.00%）"), full);
		assertTrue(full.contains("&c") && full.contains("&a"), "上涨用红色、下跌用绿色");
		assertTrue(full.contains("数据来源：虚拟公司交易所"));
		// 空列表也要给出可读说明
		assertTrue(NewsFormat.financeReport("2026-W52", List.of()).contains("暂无财经新闻"));
	}

	@Test
	void financeTextSanitizesSectionSignsAndWrapsCjkWidth() {
		assertEquals("不是颜色", NewsFormat.clean("§c不是颜色"));
		assertEquals("＆c不是颜色", NewsFormat.clean("＆c不是颜色"));
		FinanceItem evil = new FinanceItem("company:FARM", FinanceItem.COMPANY, "FARM", "标题§c彩色&e", "WHEAT",
			List.of("正文 §c 注入 &l"), FinanceItem.FLAT);
		String text = NewsFormat.financeItem(evil);
		assertFalse(text.contains("§"), "正文不得透传原始分节符号");
		assertTrue(text.contains("标题彩色＆e"), text);
		assertTrue(text.contains("注入 ＆l"), text);
		// 折行：每行宽度不超过限制，且内容不丢
		String paragraph = "这是一段比较长的中文财经新闻正文，包含 English words 和 123 数字，用来验证按显示宽度折行不会丢字。";
		List<String> lines = NewsFormat.wrap(paragraph, 24);
		assertTrue(lines.size() >= 3, "应该折成多行: " + lines);
		for (String line : lines) {
			int units = 0;
			for (int i = 0; i < line.length(); ) {
				int cp = line.codePointAt(i);
				i += Character.charCount(cp);
				units += cp > 0x2E7F ? 2 : 1;
			}
			assertTrue(units <= 24, "行超宽：" + line + " (" + units + ")");
		}
		assertEquals(paragraph, String.join("", lines), "折行不应丢字");
		assertTrue(NewsFormat.wrap("", 20).isEmpty());
	}

	@Test
	void weekRangeIsPassedToSourceForPublishedAndPreview() {
		// 2026-W51 是 12-14 至 12-20；验证 rollIfDue 传入的是刚结束那一周
		NewsWeek week = NewsWeek.fromKey("2026-W51");
		assertEquals(LocalDate.of(2026, 12, 14), week.startDate());
		assertEquals(LocalDate.of(2026, 12, 20), week.endDate());
	}
}
