package com.xiyuan.plugmc.cloudmachine.core;

import com.xiyuan.plugmc.cloudmachine.CloudViewModel;
import com.xiyuan.plugmc.cloudmachine.model.Patent;
import com.xiyuan.plugmc.cloudmachine.model.PluginState;
import com.xiyuan.plugmc.cloudmachine.model.ProductionCall;
import com.xiyuan.plugmc.cloudmachine.model.Workshop;
import com.xiyuan.plugmc.cloudmachine.model.WorkshopStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static com.xiyuan.plugmc.cloudmachine.CloudViewModel.*;

/** GUI 纯逻辑：页面状态/启用条件、分页边界、仓库容量与图标、二次确认、空态与时钟回退不出现负时长。 */
class CloudViewModelTest {
	private static final UUID ME = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");
	private static final VerificationSchedule CFG = VerificationSchedule.defaults();

	private static Map<String, Long> stock(Object... kv) {
		Map<String, Long> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], ((Number) kv[i + 1]).longValue());
		return m;
	}

	private static Page page(PluginState s, View view, String id) { return build(s, CFG, ME, "tester", view, id, 0); }

	private static Workshop workshop(String id, WorkshopStatus status) {
		Workshop w = new Workshop();
		w.id = id; w.owner = ME; w.name = "机器设计_" + id; w.worldName = "cloudmachine_ws_" + id; w.status = status;
		return w;
	}

	private static Patent patent(String id, UUID owner, String... outRate) {
		Patent p = new Patent();
		p.id = id; p.owner = owner; p.name = "专利 " + id; p.workshopId = "w_" + id; p.sourceWorkshopId = "w_" + id;
		p.archiveWorld = "cloudmachine_archive_" + id; p.reviewStatus = "NONE";
		for (int i = 0; i + 1 < outRate.length; i += 2) p.outputsPerHour.put(outRate[i], outRate[i + 1]);
		return p;
	}

	private static ProductionCall call(String id, UUID owner, Patent pat) {
		ProductionCall c = new ProductionCall();
		c.id = id; c.owner = owner; c.patentId = pat.id; c.name = pat.name; c.inputCapacity = 100; c.outputCapacity = 200; c.lastSettledHour = 7;
		return c;
	}

	@Test
	void mainEmptyStateHasNoActiveDesignAndDisabledContinue() {
		PluginState s = new PluginState();
		Page p = page(s, View.MAIN, null);
		assertEquals(SIZE, 54);
		for (Button b : p.buttons()) { assertTrue(b.slot() >= 0 && b.slot() < SIZE, "按钮必须在 54 格内"); }
		assertNotNull(p.button(Action.NEW_DESIGN));
		assertNull(p.button(Action.CONTINUE_DESIGN), "无设计时继续设计禁用");
		assertNotNull(p.button(Action.OPEN_VERIFY));
		assertNotNull(p.button(Action.OPEN_PATENTS));
		assertNotNull(p.button(Action.OPEN_CALLS));
		assertNotNull(p.button(Action.OPEN_HELP));
		assertNotNull(p.button(Action.CLOSE));
		Button newBtn = p.button(Action.NEW_DESIGN);
		assertTrue(newBtn.lore().stream().anyMatch(l -> l.contains("分配")));
		assertTrue(p.headerLore().stream().anyMatch(l -> l.contains("总 30 分钟")));
		assertTrue(p.headerLore().stream().anyMatch(l -> l.contains("每 10 分钟")));
		assertTrue(p.headerLore().stream().anyMatch(l -> l.contains("无")), "主页面显示未结案设计为空");
	}

	@Test
	void mainWithActiveDesignDisablesNewButKeepsContinue() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_1", WorkshopStatus.DESIGNING);
		s.workshops.put(w.id, w);
		Page p = page(s, View.MAIN, null);
		assertNull(p.button(Action.NEW_DESIGN), "已有设计时新建设计必须禁用");
		assertNotNull(p.button(Action.CONTINUE_DESIGN));
		Button continueBtn = p.at(p.button(Action.CONTINUE_DESIGN).slot());
		assertTrue(continueBtn.lore().stream().anyMatch(l -> l.contains("workshop_1")));
	}

	@Test
	void workshopEmptyStateOffersNewDesignAndBackClose() {
		Page p = page(new PluginState(), View.WORKSHOP, null);
		assertNotNull(p.button(Action.NEW_DESIGN));
		assertNotNull(p.button(Action.BACK));
		assertNotNull(p.button(Action.CLOSE));
		assertNull(p.button(Action.CONFIRM_ASK));
		assertNull(p.button(Action.ABANDON_ASK));
		assertTrue(p.headerTitle().contains("没有"));
		assertTrue(p.headerLore().stream().anyMatch(l -> l.contains("总 30 分钟")));
	}

	@Test
	void workshopDesigningAllowsConfirmAndAbandonButNotWhenVerifying() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_2", WorkshopStatus.DESIGNING);
		s.workshops.put(w.id, w);
		Page d = page(s, View.WORKSHOP, null);
		assertNotNull(d.button(Action.CONFIRM_ASK));
		assertNotNull(d.button(Action.ABANDON_ASK));
		assertNotNull(d.button(Action.CONTINUE_DESIGN));
		assertTrue(d.headerLore().stream().anyMatch(l -> l.contains("总 30 分钟")));
		assertTrue(d.headerLore().stream().anyMatch(l -> l.contains("每 10 分钟")));
		assertTrue(d.headerLore().stream().anyMatch(l -> l.contains("验证尚未开始")));

		w.status = WorkshopStatus.VERIFYING; w.verificationActive = true; w.verificationStartClockMillis = 1000;
		w.verifyTotalMinutes = 30; w.verifyIntervalMinutes = 10;
		w.hourlySnapshots = new ArrayList<>();
		w.hourlySnapshots.add(stock("WHITE_CARPET", 10));
		s.serverClockMillis = 1000 + 15 * 60_000L;
		Page v = page(s, View.WORKSHOP, null);
		assertNull(v.button(Action.CONFIRM_ASK), "验证中不能再次确认完工");
		assertNotNull(v.button(Action.ABANDON_ASK));
		assertNotNull(v.button(Action.CONTINUE_DESIGN));
		assertTrue(v.headerLore().stream().anyMatch(l -> l.contains("已运行 15 分钟")), "50% 窗口：" + v.headerLore());
		assertTrue(v.headerLore().stream().anyMatch(l -> l.contains("剩余 15 分钟")), "不得出现负时长：" + v.headerLore());
		assertTrue(v.headerLore().stream().anyMatch(l -> l.contains("采样进度：1/3")), "15 分钟时应已到点 1 次：" + v.headerLore());
		assertTrue(v.headerLore().stream().anyMatch(l -> l.contains("下一次采样")), "应有下一次采样倒计时：" + v.headerLore());
		assertTrue(v.headerLore().stream().anyMatch(l -> l.contains("white carpet")), "应展示最近一次采样物品：" + v.headerLore());
	}

	@Test
	void workshopProgressNeverNegativeWhenClockBehindStartAndNeverShowsNegativeCountdown() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_3", WorkshopStatus.VERIFYING);
		w.verificationActive = true; w.verifyTotalMinutes = 30; w.verifyIntervalMinutes = 10;
		w.verificationStartClockMillis = 5_000_000L;
		w.verificationStartMs = 999_999_999L;
		s.serverClockMillis = 1_000_000L;
		s.workshops.put(w.id, w);
		Page p = page(s, View.WORKSHOP, null);
		String all = String.join("\n", p.headerLore());
		assertTrue(all.contains("已运行 0 分钟") , "时钟回退/未来起点必须按 0 分钟显示：" + all);
		assertFalse(all.contains("-1") || all.contains("-" ) && all.matches("(?s).*已运行 [-\\d]+.*"), "不得出现负时长：" + all);
		assertTrue(all.contains("剩余 30 分钟"), "剩余应封顶为总 30 分钟：" + all);
		assertFalse(all.contains("剩余 -"), "不得出现负剩余：" + all);
		assertFalse(all.contains("约 -") || all.contains("约 -1"), "倒计时不为负：" + all);
		assertTrue(all.contains("下一次采样"), all);
		// 直接测纯函数：负的 elapsed/remaining 都封 0。
		assertEquals("已运行 0 分钟 · 剩余 0 分钟", progressClock(-123_456L, -1L));
		assertEquals("已运行 0 分钟 · 剩余 1 分钟", progressClock(-1L, 30_001L));
	}

	@Test
	void workshopBeyondWindowShowsZeroRemainingAndCompletedSamples() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_4", WorkshopStatus.VERIFYING);
		w.verificationActive = true; w.verifyTotalMinutes = 30; w.verifyIntervalMinutes = 10;
		w.verificationStartClockMillis = 0;
		w.hourlySnapshots = new ArrayList<>(List.of(stock("COAL", 1), stock("COAL", 2), stock("COAL", 3)));
		w.measuredMillis = 1_800_000L; w.measuredNet = stock("COAL", 30); w.failReason = "未测得任何净产出";
		s.serverClockMillis = 9_999_999L;
		s.workshops.put(w.id, w);
		Page p = page(s, View.WORKSHOP, null);
		String all = String.join("\n", p.headerLore());
		assertTrue(all.contains("剩余 0 分钟"), all);
		assertTrue(all.contains("采样进度：3/3"), all);
		assertTrue(all.contains("等待自动结案"), all);
		assertTrue(all.contains("未测得任何净产出"), "失败原因要显示：" + all);
		assertTrue(all.contains("整个窗口"), "最近核算应标明是整个窗口净变化：" + all);
	}

	@Test
	void historicalSixtyTwentyPatentStillDisplayedAsItsOwnSchedule() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_5", WorkshopStatus.VERIFYING);
		w.verificationActive = true; w.verifyTotalMinutes = 60; w.verifyIntervalMinutes = 20; w.verificationStartClockMillis = 0;
		s.serverClockMillis = 20 * 60_000L;
		s.workshops.put(w.id, w);
		Page p = page(s, View.WORKSHOP, null);
		String all = String.join("\n", p.headerLore());
		assertTrue(all.contains("总 60 分钟") && all.contains("每 20 分钟"), "历史工坊按其记录显示排程：" + all);
		assertTrue(all.contains("已运行 20 分钟") && all.contains("剩余 40 分钟"), all);
		assertTrue(all.contains("采样进度：0/3"), all);
	}

	@Test
	void confirmAskPageAndDoubleConfirmationGate() {
		PluginState s = new PluginState();
		Page empty = page(s, View.CONFIRM_ASK, "workshop_1");
		assertNull(empty.button(Action.CONFIRM_YES), "无设计时确认按钮必须禁用");
		Workshop w = workshop("workshop_1", WorkshopStatus.DESIGNING);
		s.workshops.put(w.id, w);
		Page ask = page(s, View.CONFIRM_ASK, w.id);
		assertNotNull(ask.button(Action.CONFIRM_YES));
		assertNotNull(ask.button(Action.BACK));
		assertTrue(ask.headerLore().stream().anyMatch(l -> l.contains("封存") && l.contains("旁观")));
		assertTrue(ask.headerLore().stream().anyMatch(l -> l.contains("总 30 分钟")));
		w.status = WorkshopStatus.VERIFYING;
		assertNull(page(s, View.CONFIRM_ASK, w.id).button(Action.CONFIRM_YES), "状态已变成验证中：确认必须禁用");
	}

	@Test
	void abandonAskOnlyForOwnActiveAndConfirmRevalidates() {
		PluginState s = new PluginState();
		assertNull(page(s, View.ABANDON_ASK, null).button(Action.ABANDON_YES));
		Workshop w = workshop("workshop_2", WorkshopStatus.DESIGNING);
		s.workshops.put(w.id, w);
		Page ask = page(s, View.ABANDON_ASK, w.id);
		Button yes = ask.button(Action.ABANDON_YES);
		assertNotNull(yes);
		assertTrue(ask.headerLore().stream().anyMatch(l -> l.contains("不可恢复")));
		assertNotNull(ask.button(Action.BACK));
		assertNull(ask.button(Action.ABANDON_YES).action() == Action.ABANDON_YES ? (findActionIn(ask, Action.CLOSE) ? null : ask.button(Action.CLOSE)) : null);
		w.owner = OTHER;
		Page other = build(s, CFG, ME, "tester", View.ABANDON_ASK, w.id, 0);
		assertNull(other.button(Action.ABANDON_YES), "别人的设计不能确认放弃");
	}

	private static boolean findActionIn(Page p, Action a) { return p.button(a) != null; }

	@Test
	void patentsListPagesAt45PerPageAndKeepsNavigationWithinBounds() {
		PluginState s = new PluginState();
		for (int i = 0; i < 100; i++) {
			String id = String.format("patent_%03d", i);
			Patent p = patent(id, i % 2 == 0 ? ME : OTHER, "IRON_INGOT", "10");
			s.patents.put(id, p);
		}
		Page p0 = build(s, CFG, ME, "tester", View.PATENTS, null, 0);
		assertEquals(45, p0.buttons().stream().filter(b -> b.action() == Action.PATENT_DETAIL).count(), "每页最多 45 条");
		assertNotNull(p0.button(Action.PATENT_NEXT));
		assertNull(p0.button(Action.PATENT_PREV), "第一页上一页禁用");
		for (Button b : p0.buttons()) { assertTrue(b.slot() >= 0 && b.slot() < SIZE); if (b.action() == Action.PATENT_DETAIL) assertTrue(b.slot() < PER_PAGE, "条目不能占用底部导航槽"); }
		assertNotNull(p0.button(Action.BACK)); assertNotNull(p0.button(Action.CLOSE));
		Page p1 = build(s, CFG, ME, "tester", View.PATENTS, null, 1);
		assertEquals(45, p1.buttons().stream().filter(b -> b.action() == Action.PATENT_DETAIL).count());
		assertNotNull(p1.button(Action.PATENT_PREV)); assertNotNull(p1.button(Action.PATENT_NEXT));
		Page p2 = build(s, CFG, ME, "tester", View.PATENTS, null, 2);
		assertEquals(10, p2.buttons().stream().filter(b -> b.action() == Action.PATENT_DETAIL).count());
		assertNull(p2.button(Action.PATENT_NEXT), "最后一页下一页禁用");
		assertEquals(p2.page(), build(s, CFG, ME, "tester", View.PATENTS, null, 99).page(), "越界页码夹到末页");
		assertEquals(0, build(s, CFG, ME, "tester", View.PATENTS, null, -5).page(), "负页码夹到首页");
		assertNotEquals(p0.at(0).targetId(), p1.at(0).targetId(), "翻页后条目不重复");
		// 列表条目点击后进入详情页
		Page detail = build(s, CFG, ME, "tester", View.PATENT, p0.at(0).targetId(), 0);
		assertEquals(View.PATENT, detail.view());
		assertNotNull(detail.button(Action.BACK));
	}

	@Test
	void patentsEmptyStateAndBoundaryAtExact45() {
		PluginState s = new PluginState();
		Page empty = page(s, View.PATENTS, null);
		assertNull(empty.button(Action.PATENT_DETAIL));
		assertNotNull(empty.button(Action.BACK)); assertNotNull(empty.button(Action.CLOSE));
		assertTrue(empty.headerTitle().contains("还没有"));
		for (int i = 0; i < 45; i++) { Patent p = patent("patent_" + i, ME, "STONE", "1"); s.patents.put(p.id, p); }
		Page p0 = page(s, View.PATENTS, null);
		assertEquals(45, p0.buttons().stream().filter(b -> b.action() == Action.PATENT_DETAIL).count());
		assertNull(p0.button(Action.PATENT_NEXT), "恰好 45 条时只有一页");
		assertNull(p0.button(Action.PATENT_PREV));
	}

	@Test
	void patentDetailShowsReviewVerdictRatesAndDisabledCallReasons() {
		PluginState s = new PluginState();
		Patent pat = patent("patent_5", ME, "WHITE_CARPET", "9308");
		pat.manualReviewRequired = true; pat.manualReviewReason = "每 20 分钟采样产量波动过大"; pat.reviewStatus = "PENDING";
		pat.verifyTotalMinutes = 60; pat.verifyIntervalMinutes = 20; pat.hourlySampleCount = 3;
		pat.hourlyMean.put("WHITE_CARPET", "9308"); pat.intervalMean.put("WHITE_CARPET", "3102.6666666667");
		pat.hourlyVariance.put("WHITE_CARPET", "0"); pat.hourlyCv.put("WHITE_CARPET", "0");
		pat.reviewedBy = "admin"; pat.reviewNote = "ok";
		s.patents.put(pat.id, pat);
		Page d = page(s, View.PATENT, pat.id);
		String all = header(d);
		assertTrue(all.contains("待人工审核"), all);
		assertTrue(all.contains("每 20 分钟采样产量波动过大"), all);
		assertTrue(all.contains("9308 个/小时"), "产出速率按每小时显示：" + all);
		assertTrue(all.contains("总 60 分钟") && all.contains("每 20 分钟"), "历史专利按记录值显示：" + all);
		assertTrue(all.contains("每 20 分钟均值"), all);
		assertTrue(all.contains("输入速率（每小时）：无"), all);
		assertTrue(all.contains("速率口径"), "应说明速率按整个验证窗口折合每小时：" + all);
		assertTrue(all.contains("admin"), all);
		assertNotNull(d.button(Action.PATENT_CALL), "待审核仍可申请调用（不阻止上线）");
		assertNotNull(d.button(Action.PATENT_VIEW));
		assertNotNull(d.button(Action.BACK)); assertNotNull(d.button(Action.CLOSE));
		// 审核已调整/已通过/已撤销的显示
		pat.reviewStatus = "REVOKED";
		Page revoked = page(s, View.PATENT, pat.id);
		assertNull(revoked.button(Action.PATENT_CALL), "已撤销不能申请调用");
		assertTrue(String.join("\n", revoked.headerLore()).contains("REVOKED"));
		pat.reviewStatus = "ADJUSTED";
		Page adjusted = page(s, View.PATENT, pat.id);
		assertNotNull(adjusted.button(Action.PATENT_CALL));
		assertTrue(String.join("\n", adjusted.headerLore()).contains("ADJUSTED"));
	}

	@Test
	void patentDetailDisablesCallAtQuotaAndArchiveViewWithActiveDesign() {
		PluginState s = new PluginState();
		Patent pat = patent("patent_1", OTHER, "DIAMOND", "2");
		s.patents.put(pat.id, pat);
		for (int i = 0; i < 4; i++) { ProductionCall c = call("call_" + i, ME, pat); s.calls.put(c.id, c); }
		Page full = page(s, View.PATENT, pat.id);
		assertNull(full.button(Action.PATENT_CALL), "达到 4 台调用上限后申请按钮禁用");
		assertTrue(buttonLore(full, Action.PATENT_CALL).contains("名额已满") || all(full).contains("名额已满"));
		assertNotNull(full.button(Action.PATENT_VIEW));
		Workshop w = workshop("workshop_1", WorkshopStatus.DESIGNING); s.workshops.put(w.id, w);
		Page withActive = page(s, View.PATENT, pat.id);
		assertNull(withActive.button(Action.PATENT_VIEW), "有进行中设计时不能查看档案（同 /view 校验）");
		ProductionCall otherCall = call("call_x", OTHER, pat); s.calls.put(otherCall.id, otherCall);
		// 别人的调用不占我的名额：删除自己的一个后恢复可申请
		s.calls.remove("call_0");
		assertNotNull(page(s, View.PATENT, pat.id).button(Action.PATENT_CALL));
	}

	/** 去掉 § 颜色/格式代码，便于断言玩家实际读到的文字。 */
	private static String strip(String s) { return s == null ? "" : s.replaceAll("§.", ""); }
	private static String header(Page p) { return strip(String.join("\n", p.headerLore())); }
	private static String buttonLore(Page p, Action a) { for (Button b : p.buttons()) if (b.action() == a) return strip(String.join("\n", b.lore())); return ""; }
	private static String all(Page p) { return header(p) + "\n" + strip(p.buttons().stream().map(b -> String.join("\n", b.lore()) + "\n" + b.title()).reduce("", (a, b) -> a + "\n" + b)); }

	@Test
	void missingOrForeignPatentShowsEmptyDetailWithBack() {
		PluginState s = new PluginState();
		Page missing = page(s, View.PATENT, "patent_missing");
		assertNotNull(missing.button(Action.BACK)); assertNotNull(missing.button(Action.CLOSE));
		assertTrue(missing.headerTitle().contains("不存在"));
		assertNull(missing.button(Action.PATENT_CALL)); assertNull(missing.button(Action.PATENT_VIEW));
		assertEquals(View.PATENTS, missing.backView());
	}

	@Test
	void callDetailShowsBothWarehousesWithIconsCapacityAndButtons() {
		PluginState s = new PluginState();
		Patent pat = patent("patent_1", ME, "WHITE_CARPET", "100", "GOLD_INGOT", "5");
		pat.inputsPerHour.put("COAL", "20"); pat.inputsPerHour.put("IRON_INGOT", "10");
		s.patents.put(pat.id, pat);
		ProductionCall c = call("call_1", ME, pat);
		c.inputStock.put("COAL", 30L);
		c.inputStock.put("IRON_INGOT", 0L);
		c.inputStock.put("COAL", 30L); c.inputStock.put("IRON_INGOT", 0L); c.outputStock.put("WHITE_CARPET", 25L);
		s.calls.put(c.id, c);
		Page d = page(s, View.CALL, c.id);
		assertEquals(2, d.capacities().size(), "输入仓与产出仓各一条容量展示");
		Capacity in = d.capacities().get(0), out = d.capacities().get(1);
		assertTrue(in.input()); assertEquals(10, in.slot()); assertEquals(30, in.used()); assertEquals(100, in.capacity());
		assertFalse(out.input()); assertEquals(28, out.slot()); assertEquals(25, out.used()); assertEquals(200, out.capacity());
		assertTrue(d.capacities().stream().allMatch(cap -> cap.slot() < 54));
		assertTrue(d.stocks().stream().anyMatch(st -> st.input() && st.slot() == 11 && st.itemKey().equals("COAL") && st.amount() == 30), "输入图标显示实际存量");
		assertTrue(d.stocks().stream().anyMatch(st -> st.input() && st.slot() == 12 && st.itemKey().equals("IRON_INGOT") && st.amount() == 0), "合约输入种类即使存量为0也显示灰色图标");
		assertTrue(d.stocks().stream().anyMatch(st -> !st.input() && st.slot() == 29 && st.itemKey().equals("WHITE_CARPET") && st.amount() == 25), "产出图标显示实际存量");
		assertTrue(d.stocks().stream().anyMatch(st -> !st.input() && st.slot() == 30 && st.itemKey().equals("GOLD_INGOT") && st.amount() == 0));
		String lore = header(d);
		assertTrue(lore.contains("输入仓库：30 / 100"), lore);
		assertTrue(lore.contains("剩余 70 件"), lore);
		assertTrue(lore.contains("产出仓库：25 / 200"), lore);
		assertTrue(lore.contains("剩余 175 件"), lore);
		assertTrue(lore.contains("white carpet 100 个/小时"), "合约产出按每小时显示：" + lore);
		assertTrue(lore.contains("coal 20 个/小时") && lore.contains("iron ingot 10 个/小时"), lore);
		assertNotNull(d.button(Action.CALL_STOCK));
		assertNotNull(d.button(Action.CALL_TAKE));
		assertNotNull(d.button(Action.CALL_PAUSE), "运行中显示暂停");
		assertNull(d.button(Action.CALL_RESUME));
		assertNotNull(d.button(Action.CALL_STOP_ASK));
		assertNull(d.button(Action.CALL_DELETE_ASK), "仓库有物品时只能显示禁用的删除入口，不能点");
		assertNotNull(d.at(38), "删除入口仍然显示为禁用图标并说明原因");
		assertNotNull(d.button(Action.BACK)); assertNotNull(d.button(Action.CLOSE));
		// 图标槽不与按钮槽重叠
		for (Stock st : d.stocks()) for (Button b : d.buttons()) assertNotEquals(st.slot(), b.slot(), "库存图标不可与按钮重叠");
		for (Capacity cap : d.capacities()) for (Button b : d.buttons()) assertNotEquals(cap.slot(), b.slot());
	}

	@Test
	void callDetailDisablesStockTakeAndDeleteWhenUnavailable() {
		PluginState s = new PluginState();
		Patent pat = patent("patent_1", ME, "WHITE_CARPET", "100");
		s.patents.put(pat.id, pat);
		pat.inputsPerHour.put("COAL", "5");
		ProductionCall c = call("call_1", ME, pat);
		c.outputStock.clear(); c.inputCapacity = 10; c.inputStock.put("COAL", 10L);
		s.calls.put(c.id, c);
		Page d = page(s, View.CALL, c.id);
		assertNull(d.button(Action.CALL_TAKE), "产出仓库为空时取出禁用");
		assertNull(d.button(Action.CALL_STOCK), "输入仓库已满时投入禁用");
		assertNull(d.button(Action.CALL_DELETE_ASK), "仓库有物品时删除禁用");
		assertTrue(all(d).contains("已满"), all(d));
		// 暂停后显示继续且停止按钮禁用
		c.running = false; c.lastStatus = "PAUSED_BY_PLAYER";
		Page paused = page(s, View.CALL, c.id);
		assertNotNull(paused.button(Action.CALL_RESUME));
		assertNull(paused.button(Action.CALL_PAUSE));
		assertNotNull(paused.button(Action.CALL_STOP_ASK));
		assertTrue(String.join("\n", paused.headerLore()).contains("已暂停"));
		c.lastStatus = "STOPPED";
		Page stopped = page(s, View.CALL, c.id);
		assertNull(stopped.button(Action.CALL_STOP_ASK), "已经停止时停止按钮禁用");
		assertNotNull(stopped.button(Action.CALL_RESUME), "已停止仍可继续（旧命令语义）");
		assertTrue(String.join("\n", stopped.headerLore()).contains("已停止"));
		// 无输入的专利：不需要投入
		Patent noInput = patent("patent_2", ME, "STONE", "1"); s.patents.put(noInput.id, noInput);
		ProductionCall free = call("call_2", ME, noInput);
		s.calls.put(free.id, free);
		Page freePage = page(s, View.CALL, free.id);
		assertNull(freePage.button(Action.CALL_STOCK), "机器不需要输入时投入禁用");
		assertNotNull(freePage.button(Action.CALL_DELETE_ASK), "两仓为空的无输入机器允许进入删除二次确认");
		assertNotNull(freePage.button(Action.CALL_STOP_ASK));
		assertNotEquals(Action.CALL_STOP_YES, freePage.button(Action.CALL_STOP_ASK).action());
	}

	@Test
	void callDetailEmptyWarehousesCanDeleteAndTakeEnabledWithStock() {
		PluginState s = new PluginState();
		Patent pat = patent("patent_1", ME, "STONE", "5");
		s.patents.put(pat.id, pat);
		ProductionCall c = call("call_1", ME, pat);
		s.calls.put(c.id, c);
		Page d = page(s, View.CALL, c.id);
		assertNotNull(d.button(Action.CALL_DELETE_ASK), "两仓为空时允许进入删除二次确认");
		assertNull(d.button(Action.CALL_TAKE), "产物为空时取出禁用");
		assertNull(d.button(Action.CALL_STOCK));
		// 点删除必须先进入二次确认页，确认后才执行
		Page ask = page(s, View.CALL_DELETE_ASK, c.id);
		assertNotNull(ask.button(Action.CALL_DELETE_YES));
		assertNotNull(ask.button(Action.BACK));
		assertTrue(ask.headerLore().stream().anyMatch(l -> l.contains("不可恢复")));
		c.outputStock.put("STONE", 1L);
		Page changed = page(s, View.CALL_DELETE_ASK, c.id);
		assertNull(changed.button(Action.CALL_DELETE_YES), "打开确认页后仓库有物品：确认按钮必须重新禁用");
		// 停止二次确认
		Page stop = page(s, View.CALL_STOP_ASK, c.id);
		assertNotNull(stop.button(Action.CALL_STOP_YES));
		assertTrue(stop.headerLore().stream().anyMatch(l -> l.contains("保留")));
		c.running = false; c.lastStatus = "STOPPED";
		assertNull(page(s, View.CALL_STOP_ASK, c.id).button(Action.CALL_STOP_YES));
	}

	@Test
	void foreignOrDeletedCallDetailShowsNoActions() {
		PluginState s = new PluginState();
		Patent pat = patent("patent_1", OTHER, "STONE", "5");
		s.patents.put(pat.id, pat);
		ProductionCall c = call("call_1", OTHER, pat);
		c.inputStock.put("COAL", 5L); c.outputStock.put("STONE", 5L);
		s.calls.put(c.id, c);
		Page foreign = page(s, View.CALL, c.id);
		assertNull(foreign.button(Action.CALL_STOCK)); assertNull(foreign.button(Action.CALL_TAKE));
		assertNull(foreign.button(Action.CALL_PAUSE)); assertNull(foreign.button(Action.CALL_RESUME));
		assertNull(foreign.button(Action.CALL_STOP_ASK)); assertNull(foreign.button(Action.CALL_DELETE_ASK));
		assertTrue(foreign.headerTitle().contains("不是你的"));
		assertTrue(foreign.headerLore().stream().noneMatch(l -> l.contains("coal") || l.contains("STONE")), "不泄露别人仓库内容");
		assertNotNull(foreign.button(Action.BACK));
		s.calls.remove(c.id);
		Page gone = page(s, View.CALL, c.id);
		assertNotNull(gone.button(Action.BACK)); assertNotNull(gone.button(Action.CLOSE));
		assertTrue(gone.headerTitle().contains("不存在"));
		// 别人的调用不出现在我的调用列表和名额统计里
		ProductionCall other = call("call_2", OTHER, pat); s.calls.put(other.id, other);
		assertTrue(page(s, View.CALLS, null).headerTitle().contains("还没有"));
		for (int i = 0; i < 3; i++) { ProductionCall own = call("call_o" + i, ME, pat); s.calls.put(own.id, own); }
		assertNotNull(page(s, View.PATENT, pat.id).button(Action.PATENT_CALL), "别人的调用不占我的名额");
	}

	@Test
	void callsListPaginatesAndEmptyStateRoutesToPatents() {
		PluginState s = new PluginState();
		Page empty = page(s, View.CALLS, null);
		assertNotNull(empty.button(Action.OPEN_PATENTS));
		assertNotNull(empty.button(Action.BACK)); assertNotNull(empty.button(Action.CLOSE));
		assertTrue(empty.headerTitle().contains("还没有"));
		Patent pat = patent("patent_1", ME, "STONE", "5"); s.patents.put(pat.id, pat);
		for (int i = 0; i < 46; i++) { ProductionCall c = call(String.format("call_%03d", i), ME, pat); c.inputStock.put("STONE", (long) i); s.calls.put(c.id, c); }
		Page p0 = page(s, View.CALLS, null);
		assertEquals(45, p0.buttons().stream().filter(b -> b.action() == Action.CALL_DETAIL).count());
		assertNotNull(p0.button(Action.CALL_NEXT)); assertNull(p0.button(Action.CALL_PREV));
		Page p1 = build(s, CFG, ME, "tester", View.CALLS, null, 1);
		assertEquals(1, p1.buttons().stream().filter(b -> b.action() == Action.CALL_DETAIL).count());
		assertNotNull(p1.button(Action.CALL_PREV)); assertNull(p1.button(Action.CALL_NEXT));
		Page pOut = build(s, CFG, ME, "tester", View.CALLS, null, 55);
		assertEquals(1, pOut.page());
		assertEquals(0, build(s, CFG, ME, "tester", View.CALLS, null, -3).page());
		for (Button b : p0.buttons()) { assertTrue(b.slot() >= 0 && b.slot() < SIZE); if (b.action() == Action.CALL_DETAIL) assertTrue(b.slot() < PER_PAGE); }
		assertEquals(46, page(s, View.CALLS, null).buttons().stream().filter(b -> b.action() == Action.CALL_DETAIL).count() + p1.buttons().stream().filter(b -> b.action() == Action.CALL_DETAIL).count());
	}

	@Test
	void capacityBarAndFormattingNeverShowNegativeOrFractionalCounter() {
		assertEquals("□□□□□□□□□□ 0%", capacityBar(0, 100));
		assertEquals("■■■■■□□□□□ 50%", capacityBar(50, 100));
		assertEquals("■■■■■■■■■■ 100%", capacityBar(100, 100));
		assertEquals("■■■■■■■■■■ 100%", capacityBar(500, 100), "超出容量封顶 100%");
		assertEquals("■■■■■■■■■■ 100%", capacityBar(50, 1), "容量 1 也安全");
		assertEquals("□□□□□□□□□□ 0%", capacityBar(-5, 100));
		assertTrue(capacityLine("输入仓库", 500, 100).contains("剩余 0 件"), "不得出现负剩余");
		assertEquals("0 个/小时", formatRate("0"));
		assertTrue(formatRate("100/3").contains("100/3"));
		assertTrue(formatRate("3/2").contains("个/小时"));
		assertNotEquals("30 个/小时", formatRate("180"), "速率显示按持久化每小时值，不把 10 分钟增量当每小时");
		assertEquals("10/3 个/小时", formatRate(" 10 / 3 "));
		assertEquals("无", formatRates(Map.of()));
		assertEquals("空", formatAmounts(Map.of()));
		assertEquals("white carpet × 9308", formatAmounts(stock("WHITE_CARPET", 9308L)));
		assertEquals(100, total(stock("A", 59L, "B", 41L, "C", -1L)));
		assertEquals(9308, total(stock("WHITE_CARPET", 9308L)));
	}

	@Test
	void helpAndUnknownStateStayUsable() {
		Page help = page(new PluginState(), View.HELP, null);
		assertNotNull(help.button(Action.BACK)); assertNotNull(help.button(Action.CLOSE));
		String lore = String.join("\n", help.headerLore());
		assertTrue(lore.contains("总 30 分钟") && lore.contains("每 10 分钟") && lore.contains("3 次"), lore);
		assertTrue(lore.contains("投入库存") && lore.contains("取出产物") && lore.contains("暂停") && lore.contains("停止") && lore.contains("永久删除"));
		assertNull(page(null, View.MAIN, null).button(Action.CONTINUE_DESIGN));
		// 损坏字段兜底：专利 id 为 null 不抛异常
		PluginState broken = new PluginState();
		Patent nullId = new Patent(); broken.patents.put("patent_bad", nullId);
		assertNotNull(page(broken, View.PATENT, "patent_bad").buttons().get(0));
		assertNotNull(page(broken, View.PATENTS, null).buttons().get(0));
	}

	@Test
	void onlyOneSecondaryConfirmationButtonIsEverEnabledPerPage() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_1", WorkshopStatus.DESIGNING); s.workshops.put(w.id, w);
		long confirmButtons = page(s, View.CONFIRM_ASK, w.id).buttons().stream().filter(b -> b.action() == Action.CONFIRM_YES).count();
		assertEquals(1, confirmButtons, "确认页只有一个确认按钮");
		long confirmOnWorkshop = page(s, View.WORKSHOP, null).buttons().stream().filter(b -> b.action() == Action.CONFIRM_YES).count();
		assertEquals(0, confirmOnWorkshop, "第一次点击只能进入确认页，不能直接提交");
		Patent pat = patent("patent_1", ME, "STONE", "1"); s.patents.put(pat.id, pat);
		ProductionCall c = call("call_1", ME, pat); s.calls.put(c.id, c);
		assertEquals(0, page(s, View.CALL, c.id).buttons().stream().filter(b -> b.action() == Action.CALL_DELETE_YES || b.action() == Action.CALL_STOP_YES).count(), "详情页不能直接删除/停止，必须先进入确认页");
		assertEquals(1, page(s, View.CALL_DELETE_ASK, c.id).buttons().stream().filter(b -> b.action() == Action.CALL_DELETE_YES).count());
	}
	@Test
	void clickCheckUsesFreshPageStateAndRejectsStaleOrDisabledButtons() {
		PluginState s = new PluginState();
		Workshop w = workshop("workshop_1", WorkshopStatus.DESIGNING);
		s.workshops.put(w.id, w);
		// 打开确认页时按钮可点 → 状态未变时 EXECUTE
		Page ask = page(s, View.CONFIRM_ASK, w.id);
		assertEquals(ClickDecision.EXECUTE, checkClick(ask, Action.CONFIRM_YES, w.id).decision());
		// 页面打开后设计被（别的入口）提交验证：确认按钮必须变为 DISABLED，不能重复提交
		w.status = WorkshopStatus.VERIFYING;
		Page fresh = page(s, View.CONFIRM_ASK, w.id);
		ClickCheck disabled = checkClick(fresh, Action.CONFIRM_YES, w.id);
		assertEquals(ClickDecision.DISABLED, disabled.decision());
		assertTrue(disabled.reason().contains("无法执行"), disabled.reason());
		assertFalse(disabled.reason().contains("§"), "反馈文字应去掉颜色代码：" + disabled.reason());
		// 状态未变的取消/返回按钮仍可执行
		assertEquals(ClickDecision.EXECUTE, checkClick(fresh, Action.BACK, null).decision());
		assertEquals(ClickDecision.EXECUTE, checkClick(fresh, Action.CLOSE, null).decision());
		// 主页面新建设计被其他入口占用后进行点击 → DISABLED 并带原因
		Page mainFresh = page(s, View.MAIN, null);
		ClickCheck newDisabled = checkClick(mainFresh, Action.NEW_DESIGN, null);
		assertEquals(ClickDecision.DISABLED, newDisabled.decision());
		assertTrue(newDisabled.reason().contains("已有未结案设计"), newDisabled.reason());
		// 调用详情打开时调用被删 → STALE，必须刷新，不能按旧快照执行
		Patent pat = patent("patent_1", ME, "STONE", "1"); pat.inputsPerHour.put("COAL", "1"); s.patents.put(pat.id, pat);
		ProductionCall c = call("call_1", ME, pat);
		s.calls.put(c.id, c);
		assertEquals(ClickDecision.EXECUTE, checkClick(page(s, View.CALL, c.id), Action.CALL_STOCK, null).decision());
		s.calls.remove(c.id);
		Page gone = page(s, View.CALL, c.id);
		assertEquals(ClickDecision.STALE, checkClick(gone, Action.CALL_STOCK, null).decision());
		assertNotNull(checkClick(gone, Action.CALL_STOCK, null).reason());
		// 目标 ID 不匹配（旧页面/别的专利）→ STALE
		Page detail = page(s, View.PATENT, pat.id);
		assertEquals(ClickDecision.STALE, checkClick(detail, Action.PATENT_CALL, "patent_other").decision());
		// 无动作/空页面 → STALE；空操作按钮不会出现
		assertEquals(ClickDecision.STALE, checkClick(null, Action.BACK, null).decision());
		assertEquals(ClickDecision.STALE, checkClick(detail, null, null).decision());
		for (Button b : detail.buttons()) assertNotEquals(Action.NONE, b.action(), "可渲染页面不应包含 NONE 按钮");
	}

}