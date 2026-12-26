package com.xiyuan.plugmc.cloudmachine.core;

/**
 * 工坊尺寸配置的纯 Java 迁移/校验策略（与 Bukkit FileConfiguration 解耦，可单测）。
 * <p>新键 workshop.flat.chunk-side 是每边区块数；旧键 workshop.flat.size 是旧半径语义，不能复用。</p>
 */
public final class WorkshopConfig {
	public static final String CHUNK_SIDE_KEY = "workshop.flat.chunk-side";
	public static final String LEGACY_SIZE_KEY = "workshop.flat.size";
	public static final String VERIFY_TOTAL_KEY = "verify.total-minutes";
	public static final String VERIFY_INTERVAL_KEY = "verify.sample-interval-minutes";
	/** 旧版验证配置键（整点逐小时、最短 3 小时）；加载时只用于迁移说明，不再作为新排程。 */
	public static final String LEGACY_MIN_HOURS_KEY = "verify.min-hours";
	public static final int CONFIG_VERSION = 3;

	public record Resolution(int chunkSide, boolean rewriteConfig, boolean legacyIgnored, String warning) {}

	/** 验证排程配置解析结果；非法组合回退默认 60 分钟 / 20 分钟并写回。 */
	public record ScheduleResolution(VerificationSchedule schedule, boolean rewriteConfig, boolean legacyIgnored, String warning) {}

	private WorkshopConfig() {}

	/**
	 * @param hasChunkSide   配置中是否显式存在新键
	 * @param chunkSideValue 新键原值
	 * @param legacySizeValue 旧键原值（可能为 null；只用于日志提示，永远不解读为新边长）
	 */
	public static Resolution resolve(boolean hasChunkSide, Object chunkSideValue, Object legacySizeValue) {
		if (!hasChunkSide) {
			// 旧 config.yml 没有新键：无论旧 size=128 还是别的半径，统一落到默认 4×4 区块。
			return new Resolution(WorkshopGeometry.DEFAULT_CHUNK_SIDE, true, legacySizeValue != null, null);
		}
		try {
			int side = WorkshopGeometry.parseChunkSide(chunkSideValue);
			return new Resolution(side, false, false, null);
		} catch (IllegalArgumentException e) {
			return new Resolution(WorkshopGeometry.DEFAULT_CHUNK_SIDE, true, false,
				"无效配置 " + CHUNK_SIDE_KEY + "=" + chunkSideValue + "（" + e.getMessage() + "），已回退默认 " + WorkshopGeometry.DEFAULT_CHUNK_SIDE + " 并写回配置");
		}
	}

	/**
	 * 解析验证总时长与采样间隔（分钟）。旧 config.yml 只有 verify.min-hours 时迁到默认 60/20；
	 * 如果显式写了非法值（非数字、负数、不能整除等）也回退默认并在 warning 中说明，避免升级后无法启动。
	 */
	public static ScheduleResolution resolveSchedule(Object totalMinutesValue, Object intervalMinutesValue, Object legacyMinHours) {
		if (totalMinutesValue == null && intervalMinutesValue == null) {
			return new ScheduleResolution(VerificationSchedule.defaults(), true, legacyMinHours != null,
				legacyMinHours == null ? null : "旧配置 verify.min-hours=" + legacyMinHours + " 已升级为 verify.total-minutes=60 / sample-interval-minutes=20");
		}
		try {
			int total = parsePositiveInt(totalMinutesValue, VERIFY_TOTAL_KEY);
			int interval = parsePositiveInt(intervalMinutesValue, VERIFY_INTERVAL_KEY);
			return new ScheduleResolution(VerificationSchedule.of(total, interval), false, false, null);
		} catch (IllegalArgumentException e) {
			return new ScheduleResolution(VerificationSchedule.defaults(), true, false,
				"无效验证排程配置（" + e.getMessage() + "），已回退默认 60 分钟 / 20 分钟并写回配置");
		}
	}

	private static int parsePositiveInt(Object raw, String key) {
		if (raw == null || raw instanceof Boolean) throw new IllegalArgumentException(key + " 必须为正整数（分钟）");
		String text = String.valueOf(raw).trim();
		int value;
		try { value = Integer.parseInt(text); } catch (NumberFormatException e) { throw new IllegalArgumentException(key + " 必须为正整数（分钟）：" + raw); }
		if (value <= 0) throw new IllegalArgumentException(key + " 必须为正整数（分钟）：" + raw);
		return value;
	}
}
