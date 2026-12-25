package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.core.VerificationLedger;
import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
import com.xiyuan.plugmc.cloudmachine.model.Workshop;
import com.xiyuan.plugmc.cloudmachine.verify.WorkshopScanner;
import org.bukkit.World;

import java.util.LinkedHashMap;
import java.util.Map;

/** 验证阶段：对照初始/最终封闭快照核算净变化，换算为精确的每小时输入/产出速率。 */
public final class VerificationManager {
	public record Report(boolean ready, Map<String, Rate> inputs, Map<String, Rate> outputs, String reason) {}

	private VerificationManager() {}

	/**
	 * 采样窗口以服务器运行时钟为准（serverClockMillis），不是墙钟/时区，也不因玩家下线改变。
	 * 这样三次采样正好覆盖三个服务器小时，速率不受墙钟钟表调整影响。
	 */
	public static Report compute(Workshop w, World world, WorkshopGeometry geometry, long nowServerClockMillis, int minHours) {
		if (geometry == null) return new Report(false, Map.of(), Map.of(), "工坊几何未配置");
		long elapsedMs = nowServerClockMillis - w.verificationStartClockMillis;
		if (elapsedMs < minHours * 3_600_000L) {
			return new Report(false, Map.of(), Map.of(), "采样未满 " + minHours + " 小时");
		}
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, geometry);
		if (scan.entitiesScanned() > 2000 || scan.containers() > 2000) {
			return new Report(false, Map.of(), Map.of(), "实体或容器数量超过上限");
		}
		// 只用初始和最终内部物品差，不允许把验证前藏的东西当成产出。
		VerificationLedger ledger = new VerificationLedger();
		w.initialItems.forEach(ledger::recordInitial);
		w.externalInput.forEach(ledger::recordInput);
		w.externalOutput.forEach(ledger::recordOutput);
		Map<String, Long> net = ledger.netChange(scan.items());
		long measuredHours = Math.max(1L, elapsedMs / 3_600_000L);
		VerificationLedger.HourlyRates rates = VerificationLedger.perHour(net, measuredHours);
		w.measuredNet = new LinkedHashMap<>(net);
		w.measuredMillis = elapsedMs;
		w.verifiedAtMs = System.currentTimeMillis();
		if (rates.outputs().isEmpty()) return new Report(false, rates.inputs(), rates.outputs(), "未测得任何净产出");
		return new Report(true, rates.inputs(), rates.outputs(), "");
	}
}
