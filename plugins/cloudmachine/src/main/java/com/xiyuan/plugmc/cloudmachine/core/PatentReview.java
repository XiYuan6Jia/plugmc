package com.xiyuan.plugmc.cloudmachine.core;

import com.xiyuan.plugmc.cloudmachine.model.Patent;
import com.xiyuan.plugmc.cloudmachine.model.PluginState;
import com.xiyuan.plugmc.cloudmachine.model.ProductionCall;

import java.util.ArrayList;
import java.util.List;

/**
 * 人工审核后的专利决策（纯 Java）：审核通过、修改每小时速率、撤销并停掉相关调用。
 * 不处理任何玩家角色，只维护专利合约与调用状态。
 */
public final class PatentReview {
	public enum Result { APPROVED, ADJUSTED, REVOKED, NOT_FOUND, NOT_PENDING, INVALID_RATES }

	private PatentReview() {}

	public static Result approve(Patent p, String adminName, String note) {
		if (p == null) return Result.NOT_FOUND;
		if (!"PENDING".equals(p.reviewStatus)) return Result.NOT_PENDING;
		p.reviewStatus = "APPROVED";
		p.manualReviewRequired = true; // 保留预警历史，但审核已确认
		p.reviewedBy = adminName == null ? "" : adminName;
		p.reviewedAtMs = System.currentTimeMillis();
		p.reviewNote = note == null ? "" : note;
		return Result.APPROVED;
	}

	/** 管理员用显式输入的新速率覆盖；rates 必须是非负整数/分数文本，不允许空。 */
	public static Result adjust(Patent p, java.util.Map<String, String> inputsPerHour, java.util.Map<String, String> outputsPerHour,
		String adminName, String note) {
		if (p == null) return Result.NOT_FOUND;
		if (!"PENDING".equals(p.reviewStatus) && !"APPROVED".equals(p.reviewStatus) && !"ADJUSTED".equals(p.reviewStatus)) return Result.NOT_PENDING;
		try {
			if (inputsPerHour.isEmpty() && outputsPerHour.isEmpty()) throw new IllegalArgumentException("产量不能同时为空");
			for (var e : inputsPerHour.entrySet()) { Rate.parse(e.getValue()); }
			for (var e : outputsPerHour.entrySet()) { Rate.parse(e.getValue()); }
			p.inputsPerHour.clear();
			p.outputsPerHour.clear();
			p.inputsPerHour.putAll(inputsPerHour);
			p.outputsPerHour.putAll(outputsPerHour);
		} catch (RuntimeException e) { return Result.INVALID_RATES; }
		p.reviewStatus = "ADJUSTED";
		p.reviewedBy = adminName == null ? "" : adminName;
		p.reviewedAtMs = System.currentTimeMillis();
		p.reviewNote = note == null ? "" : note;
		return Result.ADJUSTED;
	}

	/** 撤销专利：停掉所有相关调用；不删除历史审计记录。 */
	public static Result revoke(Patent p, PluginState state, String adminName, String note) {
		if (p == null) return Result.NOT_FOUND;
		p.reviewStatus = "REVOKED";
		p.reviewedBy = adminName == null ? "" : adminName;
		p.reviewedAtMs = System.currentTimeMillis();
		p.reviewNote = note == null ? "" : note;
		int stopped = 0;
		if (state != null) {
			for (ProductionCall c : state.calls.values()) {
				if (p.id.equals(c.patentId) && c.running) { c.running = false; c.lastStatus = "PATENT_REVOKED"; stopped++; }
			}
		}
		return Result.REVOKED;
	}

	public static List<Patent> pending(PluginState state) {
		List<Patent> out = new ArrayList<>();
		if (state != null) for (Patent p : state.patents.values()) if ("PENDING".equals(p.reviewStatus)) out.add(p);
		return out;
	}
}
