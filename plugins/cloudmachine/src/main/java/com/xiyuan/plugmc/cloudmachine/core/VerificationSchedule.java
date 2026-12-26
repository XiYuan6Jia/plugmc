package com.xiyuan.plugmc.cloudmachine.core;

/**
 * 云端机器验证排程（独立于 Bukkit，便于纯 Java 单测）。
	 * <p>默认总时长 30 分钟、每 10 分钟采样一次：从确认提交的服务器时钟起算，
	 * 第 10/20/30 分钟各取一次完整快照；3 个间隔等长，最终按整个 30 分钟窗口的总净变化换算每小时速率。</p>
 */
public final class VerificationSchedule {
	public static final int DEFAULT_TOTAL_MINUTES = 30;
	public static final int DEFAULT_INTERVAL_MINUTES = 10;

	private final int totalMinutes;
	private final int intervalMinutes;
	private final int sampleCount;

	private VerificationSchedule(int totalMinutes, int intervalMinutes) {
		this.totalMinutes = totalMinutes;
		this.intervalMinutes = intervalMinutes;
		this.sampleCount = totalMinutes / intervalMinutes;
	}

	public static VerificationSchedule defaults() {
		return of(DEFAULT_TOTAL_MINUTES, DEFAULT_INTERVAL_MINUTES);
	}

	/**
	 * @throws IllegalArgumentException 总时长/间隔不是正数、间隔大于总时长、总时长不能被间隔整除
	 */
	public static VerificationSchedule of(int totalMinutes, int intervalMinutes) {
		if (totalMinutes <= 0) throw new IllegalArgumentException("verify.total-minutes 必须为正整数：" + totalMinutes);
		if (intervalMinutes <= 0) throw new IllegalArgumentException("verify.sample-interval-minutes 必须为正整数：" + intervalMinutes);
		if (intervalMinutes > totalMinutes) throw new IllegalArgumentException("采样间隔不能大于总时长：" + intervalMinutes + " > " + totalMinutes);
		if (totalMinutes % intervalMinutes != 0) throw new IllegalArgumentException("总时长必须能被采样间隔整除：" + totalMinutes + " / " + intervalMinutes);
		return new VerificationSchedule(totalMinutes, intervalMinutes);
	}

	public int totalMinutes() { return totalMinutes; }
	public int intervalMinutes() { return intervalMinutes; }
	public int sampleCount() { return sampleCount; }
	public long totalMillis() { return totalMinutes * 60_000L; }
	public long intervalMillis() { return intervalMinutes * 60_000L; }

	/** 与当前配置一致且已持久化排程的工坊无需自动重新提交。 */
	public boolean matches(int recordedTotalMinutes, int recordedIntervalMinutes) {
		return recordedTotalMinutes == totalMinutes && recordedIntervalMinutes == intervalMinutes;
	}

	/**
	 * 进度快照。{@code elapsedMillis} 永远不小于 0：旧版把起点设成未来整点或服务器时钟回退时，
	 * 展示仍为 0 而不是负数；{@code samplesDue} 最多等于 {@code requiredSamples}。
	 */
	public record Progress(long elapsedMillis, long remainingMillis, int samplesTaken, int requiredSamples,
		int samplesDue, boolean complete) {
		public boolean sampleDue() { return samplesTaken < samplesDue; }
	}

	/** 从提交时刻开始计算已运行时间、剩余时间、应采样次数与是否已完成验证窗口。 */
	public Progress progress(long startClockMillis, long nowClockMillis, int samplesTaken) {
		long elapsed = Math.max(0L, nowClockMillis - startClockMillis);
		int taken = Math.max(0, Math.min(sampleCount, samplesTaken));
		int due = (int) Math.min(sampleCount, elapsed / intervalMillis());
		long remaining = Math.max(0L, totalMillis() - elapsed);
		return new Progress(elapsed, remaining, taken, sampleCount, due, elapsed >= totalMillis() && taken >= sampleCount);
	}
}
