package com.xiyuan.plugmc.cloudmachine.core;

import com.xiyuan.plugmc.cloudmachine.model.Patent;
import com.xiyuan.plugmc.cloudmachine.model.PluginState;
import com.xiyuan.plugmc.cloudmachine.model.ProductionCall;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 人工审核标记与审核动作纯 Java 测试：波动仅提醒不阻止专利/调用，人工可确认/调产/撤销。 */
class PatentReviewTest {
	@Test
	void flaggedPatentStillUsableUntilAdminAction() {
		Patent p = new Patent();
		p.id = "patent_1";
		p.manualReviewRequired = true;
		p.reviewStatus = "PENDING";
		PluginState state = new PluginState();
		ProductionCall c = new ProductionCall();
		c.id = "call_1"; c.patentId = p.id; c.running = true;
		state.calls.put(c.id, c);
		state.patents.put(p.id, p);
		assertEquals(1, PatentReview.pending(state).size());
		assertTrue(c.running, "待人工审核不停止调用");
		assertEquals(PatentReview.Result.APPROVED, PatentReview.approve(p, "admin", "ok"));
		assertEquals("APPROVED", p.reviewStatus);
		assertTrue(p.manualReviewRequired, "保留预警历史");
	}

	@Test
	void adjustUpdatesRatesAndKeepsFractionalPrecision() {
		Patent p = new Patent();
		p.id = "patent_1";
		p.reviewStatus = "PENDING";
		p.inputsPerHour.put("coal", "1");
		p.outputsPerHour.put("iron_ingot", "10");
		assertEquals(PatentReview.Result.ADJUSTED, PatentReview.adjust(p, Map.of("coal", "2"), Map.of("iron_ingot", "7/2"), "admin", "fix"));
		assertEquals(Map.of("coal", "2"), p.inputsPerHour);
		assertEquals(Map.of("iron_ingot", "7/2"), p.outputsPerHour);
		assertEquals("ADJUSTED", p.reviewStatus);
		assertEquals("admin", p.reviewedBy);
	}

	@Test
	void invalidRateLeavesOriginalContractUntouched() {
		Patent p = new Patent();
		p.reviewStatus = "PENDING";
		p.inputsPerHour.put("coal", "1");
		p.outputsPerHour.put("iron_ingot", "10");
		assertEquals(PatentReview.Result.INVALID_RATES, PatentReview.adjust(p, Map.of("coal", "-1"), Map.of("iron_ingot", "10"), "admin", "bad"));
		assertEquals(Map.of("coal", "1"), p.inputsPerHour);
		assertEquals(Map.of("iron_ingot", "10"), p.outputsPerHour);
		assertEquals("PENDING", p.reviewStatus);
	}

	@Test
	void revokeStopsAllMatchingCallsAndDoesNotDeleteAuditRecord() {
		Patent p = new Patent();
		p.id = "patent_1";
		p.reviewStatus = "PENDING";
		PluginState state = new PluginState();
		state.patents.put(p.id, p);
		ProductionCall c1 = new ProductionCall(); c1.id = "c1"; c1.patentId = p.id; c1.running = true;
		ProductionCall c2 = new ProductionCall(); c2.id = "c2"; c2.patentId = "other"; c2.running = true;
		state.calls.put(c1.id, c1); state.calls.put(c2.id, c2);
		assertEquals(PatentReview.Result.REVOKED, PatentReview.revoke(p, state, "admin", "invalid machine"));
		assertEquals("REVOKED", p.reviewStatus);
		assertFalse(c1.running);
		assertEquals("PATENT_REVOKED", c1.lastStatus);
		assertTrue(c2.running);
		assertTrue(state.patents.containsKey(p.id));
	}

	@Test
	void approveRejectsAlreadyReviewedNormalPatents() {
		Patent p = new Patent();
		p.reviewStatus = "NONE";
		assertEquals(PatentReview.Result.NOT_PENDING, PatentReview.approve(p, "admin", ""));
		assertEquals("NONE", p.reviewStatus);
	}
}
