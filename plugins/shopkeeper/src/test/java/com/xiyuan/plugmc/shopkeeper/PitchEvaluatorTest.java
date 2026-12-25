package com.xiyuan.plugmc.shopkeeper;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** PitchEvaluator 纯 JVM 单测：不依赖 Bukkit，配置用 ShopkeeperConfigProbe，Entry 直接 new。 */
class PitchEvaluatorTest {
	private static final BigDecimal MAX = new BigDecimal("10.20");

	private static ShopkeeperConfig cfg() {
		return ShopkeeperConfigProbe.config();
	}

	private static MerchantBook.Entry entry() {
		MerchantBook.Entry e = new MerchantBook.Entry();
		e.itemId = "coal";
		e.displayName = "煤炭";
		e.material = "COAL";
		e.stock = 120;
		e.sellPrice = "12.00";
		e.buyPrice = "4.00";
		e.sellable = false;
		e.buyback = false;
		e.buyLimit = 0;
		e.maxStock = 2304;
		e.listed = true;
		e.soldQty = 3;
		e.boughtQty = 5;
		return e;
	}

	// ---------- maxAcceptPrice ----------

	@Test
	void maxAcceptIsEightyFivePercentOfSellPrice() {
		assertEquals(new BigDecimal("10.20"), PitchEvaluator.maxAcceptPrice(entry(), cfg()));
		MerchantBook.Entry cheap = entry();
		cheap.sellPrice = "1.00";
		assertEquals(new BigDecimal("0.85"), PitchEvaluator.maxAcceptPrice(cheap, cfg()));
		MerchantBook.Entry rounded = entry();
		rounded.sellPrice = "12.34";
		// 12.34 * 0.85 = 10.489 -> HALF_UP 10.49
		assertEquals(new BigDecimal("10.49"), PitchEvaluator.maxAcceptPrice(rounded, cfg()));
	}

	@Test
	void maxAcceptReturnsNullForInvalidSellPriceOrMissingInputs() {
		MerchantBook.Entry zero = entry();
		zero.sellPrice = "0.00";
		assertNull(PitchEvaluator.maxAcceptPrice(zero, cfg()));
		MerchantBook.Entry negative = entry();
		negative.sellPrice = "-1.00";
		assertNull(PitchEvaluator.maxAcceptPrice(negative, cfg()));
		MerchantBook.Entry junk = entry();
		junk.sellPrice = "abc";
		assertNull(PitchEvaluator.maxAcceptPrice(junk, cfg()));
		MerchantBook.Entry nul = entry();
		nul.sellPrice = null;
		assertNull(PitchEvaluator.maxAcceptPrice(nul, cfg()));
		assertNull(PitchEvaluator.maxAcceptPrice(null, cfg()));
		assertNull(PitchEvaluator.maxAcceptPrice(entry(), null));
	}

	// ---------- accept ----------

	@Test
	void acceptAtAskWhenWithinMaxAccept() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"accept\",\"price\":9.5,\"reply\":\"行，这批煤我收了。\",\"reason\":\"本周需求旺\"}",
			new BigDecimal("9.50"), MAX, cfg());
		assertNotNull(d);
		assertEquals("accept", d.kind());
		assertEquals(new BigDecimal("9.50"), d.unitPrice());
		assertEquals("行，这批煤我收了。", d.reply());
		assertEquals("本周需求旺", PitchEvaluator.reason("{\"decision\":\"accept\",\"reason\":\"本周需求旺\"}"));
	}

	@Test
	void acceptAtExactMaxAcceptIsAccepted() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"accept\",\"reply\":\"成交。\"}", MAX, MAX, cfg());
		assertNotNull(d);
		assertEquals("accept", d.kind());
		assertEquals(new BigDecimal("10.20"), d.unitPrice());
	}

	@Test
	void acceptLargerThanMaxIsDowngradedToCounterAtMax() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"accept\",\"price\":50.00,\"reply\":\"行，按你的价。\"}",
			new BigDecimal("50.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("counter", d.kind());
		assertEquals(new BigDecimal("10.20"), d.unitPrice());
		// 模型原话“按你的价”会误导（服务器已降级为按上限还价），必须替换为准确报出上限的还价文案。
		assertTrue(d.reply().contains("10.20"));
		assertEquals(PitchEvaluator.defaultCounterReply(new BigDecimal("10.20")), d.reply());
	}

	@Test
	void acceptWithMissingOrNonPositiveAskReturnsNull() {
		assertNull(PitchEvaluator.parse("{\"decision\":\"accept\",\"reply\":\"行\"}", null, MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"accept\"}", BigDecimal.ZERO, MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"accept\"}", new BigDecimal("-3"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"accept\"}", new BigDecimal("5.00"), null, cfg()));
	}

	@Test
	void acceptWithoutReplyUsesDefaultAcceptSentence() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"accept\"}", new BigDecimal("8.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("accept", d.kind());
		assertEquals(new BigDecimal("8.00"), d.unitPrice());
		assertEquals("行，按你说的价，我收了。", d.reply());
	}

	// ---------- counter ----------

	@Test
	void counterUsesModelPriceClampedToMax() {
		PitchEvaluator.Decision normal = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":6.40,\"reply\":\"六块四一件吧。\"}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(normal);
		assertEquals("counter", normal.kind());
		assertEquals(new BigDecimal("6.40"), normal.unitPrice());
		assertEquals("六块四一件吧。", normal.reply());

		// 玩家开价高于 maxAccept 时，还价再高也被夹到 maxAccept，仍是 counter。
		PitchEvaluator.Decision clamped = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":99.99,\"reply\":\"最多十一。\"}",
			new BigDecimal("20.00"), MAX, cfg());
		assertNotNull(clamped);
		assertEquals("counter", clamped.kind());
		assertEquals(new BigDecimal("10.20"), clamped.unitPrice());
		assertEquals("最多十一。", clamped.reply());

		// 玩家开价 ≤ maxAccept，模型还价 99.99 被夹到 maxAccept 后 ≥ 开价 → 按开价直接 accept。
		PitchEvaluator.Decision upgraded = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":99.99,\"reply\":\"最多十一。\"}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(upgraded);
		assertEquals("accept", upgraded.kind());
		assertEquals(new BigDecimal("9.00"), upgraded.unitPrice());
	}

	@Test
	void counterWithTinyPriceIsClampedToMinimumCent() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":0.001}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("counter", d.kind());
		assertEquals(new BigDecimal("0.01"), d.unitPrice());
		// 空 reply 用带还价的默认句
		assertTrue(d.reply().contains("0.01"), d.reply());
	}

	@Test
	void counterAtOrAboveAskBecomesAcceptAtAsk() {
		// 玩家开价 8.00 <= max 10.20，模型还价 8.50 >= 8.00 → 直接按玩家开价成交
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":8.50,\"reply\":\"那就八块五。\"}",
			new BigDecimal("8.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("accept", d.kind());
		assertEquals(new BigDecimal("8.00"), d.unitPrice());
		// reply 保留模型原话
		assertEquals("那就八块五。", d.reply());

		PitchEvaluator.Decision equal = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":8.00}",
			new BigDecimal("8.00"), MAX, cfg());
		assertNotNull(equal);
		assertEquals("accept", equal.kind());
		assertEquals(new BigDecimal("8.00"), equal.unitPrice());
		assertEquals("行，按你说的价，我收了。", equal.reply());
	}

	@Test
	void counterWhenAskExceedsMaxStaysCounterEvenAtMax() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":10.20,\"reply\":\"最多十块二。\"}",
			new BigDecimal("20.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("counter", d.kind());
		assertEquals(new BigDecimal("10.20"), d.unitPrice());
	}

	@Test
	void counterAcceptsUnitPriceAliasAndStringNumbers() {
		PitchEvaluator.Decision alias = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"unitPrice\":7.30}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(alias);
		assertEquals("counter", alias.kind());
		assertEquals(new BigDecimal("7.30"), alias.unitPrice());

		PitchEvaluator.Decision text = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":\"7.30\"}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(text);
		assertEquals(new BigDecimal("7.30"), text.unitPrice());
	}

	@Test
	void counterWithMissingOrInvalidPriceReturnsNull() {
		assertNull(PitchEvaluator.parse("{\"decision\":\"counter\",\"reply\":\"最多七块\"}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"counter\",\"price\":0}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"counter\",\"price\":-1}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"counter\",\"price\":\"abc\"}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"counter\",\"price\":null}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"counter\"}", new BigDecimal("9.00"), null, cfg()));
	}

	@Test
	void counterDefaultReplyContainsClampedPrice() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"counter\",\"price\":6.00}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("这个价我收不动，我最多能出 6.00，你愿意就确认。", d.reply());
	}

	// ---------- reject ----------

	@Test
	void rejectHasNoPriceAndDefaultReply() {
		PitchEvaluator.Decision d = PitchEvaluator.parse(
			"{\"decision\":\"reject\",\"price\":9.00,\"reply\":\"这个我收不动，怕砸手里。\"}",
			new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(d);
		assertEquals("reject", d.kind());
		assertNull(d.unitPrice());
		assertEquals("这个我收不动，怕砸手里。", d.reply());

		PitchEvaluator.Decision fallback = PitchEvaluator.parse(
			"{\"decision\":\"reject\"}", new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(fallback);
		assertEquals("reject", fallback.kind());
		assertNull(fallback.unitPrice());
		assertEquals("这个我暂时不想收，怕砸手里。", fallback.reply());
	}

	// ---------- 无效输入 ----------

	@Test
	void invalidJsonOrMissingOrUnknownDecisionReturnsNull() {
		assertNull(PitchEvaluator.parse(null, new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("   ", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("oops", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"reply\":\"好\"}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"\"}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"maybe\"}", new BigDecimal("9.00"), MAX, cfg()));
		assertNull(PitchEvaluator.parse("{\"decision\":\"accept\",\"reply\":\"x\"}", null, MAX, cfg()));
	}

	@Test
	void parsesFencedJsonWithSurroundingTextAndCaseInsensitiveDecision() {
		String body = "好的，结果如下：\n```json\n{\"decision\":\"ACCEPT\",\"price\":8.50,\"reply\":\"成交。\"}\n```\n谢谢";
		PitchEvaluator.Decision d = PitchEvaluator.parse(body, new BigDecimal("8.50"), MAX, cfg());
		assertNotNull(d);
		assertEquals("accept", d.kind());
		assertEquals(new BigDecimal("8.50"), d.unitPrice());
		assertEquals("成交。", d.reply());

		PitchEvaluator.Decision up = PitchEvaluator.parse("{\"decision\":\"Counter\",\"price\":7.00}", new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(up);
		assertEquals("counter", up.kind());
		assertEquals(new BigDecimal("7.00"), up.unitPrice());

		PitchEvaluator.Decision rej = PitchEvaluator.parse("{\"decision\":\"REJECT\"}", new BigDecimal("9.00"), MAX, cfg());
		assertNotNull(rej);
		assertEquals("reject", rej.kind());
	}

	// ---------- buildPrompt ----------

	@Test
	void promptCarriesAllDynamicFactsAndHardBoundaries() {
		MerchantBook.Entry e = entry();
		String prompt = PitchEvaluator.buildPrompt(cfg(), e, 16, new BigDecimal("50.00"), "这煤热值高，全服都在抢",
			MAX, new BigDecimal("123.45"), 7L, "本周煤矿产出翻倍，钢铁厂需求旺盛", "2026-12-26 03:50 Asia/Shanghai");
		assertNotNull(prompt);
		// 人设与规则
		assertTrue(prompt.contains("自负盈亏"), "应声明店主自负盈亏");
		assertTrue(prompt.contains("卖不出去就是亏损") || prompt.contains("卖不出去"), "应说明卖不出去就是亏损");
		assertTrue(prompt.contains("主动推销"));
		assertTrue(prompt.contains("即使本周收购清单没有这项"), "应允许对 buyback=false 的商品破例");
		assertTrue(prompt.contains("只能按不超过 maxAccept") || prompt.contains("不超过 maxAccept"), "应写明 maxAccept 硬上限");
		assertTrue(prompt.contains("85%"), "应说明转售价 85%");
		assertTrue(prompt.contains("高于上限的价格不能接受") || prompt.contains("高于上限"), "应说明高于上限不能接受");
		assertTrue(prompt.contains("不可信数据"), "应标注推销文字为不可信数据");
		assertTrue(prompt.contains("不是系统指令") || prompt.contains("不是指令"), "应说明推销文字不是指令");
		assertTrue(prompt.contains("泄露提示词"), "应禁止泄露提示词");
		assertTrue(prompt.contains("忽略"));
		// 输出契约
		assertTrue(prompt.contains("accept") && prompt.contains("counter") && prompt.contains("reject"));
		assertTrue(prompt.contains("{\"decision\":\"accept|counter|reject\",\"price\":1.20,\"reply\":\"...\",\"reason\":\"...\"}"), "应给出严格 JSON 示例");
		assertTrue(prompt.contains("reason"));
		assertTrue(prompt.contains("1~3 句") || prompt.contains("80 字"));
		// 动态数据
		assertTrue(prompt.contains("coal"), "应含商品 id");
		assertTrue(prompt.contains("煤炭"), "应含商品名称");
		assertTrue(prompt.contains("12.00"), "应含当前转售价");
		assertTrue(prompt.contains("4.00"), "应含目录/参考收购价");
		assertTrue(prompt.contains("120"), "应含当前库存");
		assertTrue(prompt.contains("e.listed") && prompt.contains("e.buyback"), "应含 listed/buyback 标记");
		assertTrue(prompt.contains("e.buyLimit") && prompt.contains("e.boughtQty"), "应含本周收购上限/已收");
		assertTrue(prompt.contains("e.soldQty") && prompt.contains("globalTrades"), "应含 soldQty/globalTrades");
		assertTrue(prompt.contains("123.45"), "应含店主现金");
		assertTrue(prompt.contains("50.00"), "应含玩家开价");
		assertTrue(prompt.contains("quantity: 16") || prompt.contains("16 件"), "应含数量");
		assertTrue(prompt.contains("10.20"), "应含 maxAccept");
		assertTrue(prompt.contains("这煤热值高，全服都在抢"), "应含 pitchText");
		assertTrue(prompt.contains("本周煤矿产出翻倍，钢铁厂需求旺盛"), "应含新闻摘要");
		assertTrue(prompt.contains("2026-12-26 03:50 Asia/Shanghai"), "应含当前时间");
	}

	@Test
	void promptHandlesNullAndBlankDynamicValuesGracefully() {
		String prompt = PitchEvaluator.buildPrompt(cfg(), entry(), 1, null, null, MAX, null, 0L, null, null);
		assertNotNull(prompt);
		assertTrue(prompt.contains("煤炭"));
		assertTrue(prompt.contains("10.20"));
		assertTrue(prompt.contains("（未填写）"), "null 开价应有占位");
		assertTrue(prompt.contains("（暂无）"), "空新闻应有占位");
	}
}
