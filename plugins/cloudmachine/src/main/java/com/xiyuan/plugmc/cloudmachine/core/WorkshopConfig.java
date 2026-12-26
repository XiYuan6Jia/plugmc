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
	/** 配置版本：4 起验证排程默认 30/10，旧版（<4）的旧默认 60/20 只迁移一次。 */
	public static final int CONFIG_VERSION = 4;

	public record Resolution(int chunkSide, boolean rewriteConfig, boolean legacyIgnored, String warning) {}

	/**
	 * 验证排程配置解析结果；非法组合回退默认 30 分钟 / 10 分钟并写回。
	 * {@code rewriteConfig} 表示要重写 verify.total-minutes / sample-interval-minutes；
	 * {@code upgradeVersion} 表示只需把 config-version 升到 4（不改写排程值）；
	 * {@code migratedOldDefault} 表示旧版默认 60/20 被迁移成 30/10；{@code customPreserved} 表示自定义排程原样保留。
	 */
	public record ScheduleResolution(VerificationSchedule schedule, boolean rewriteConfig, boolean legacyIgnored, String warning,
		boolean migratedOldDefault, boolean customPreserved, boolean upgradeVersion, String notice) {}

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
	 * 解析验证总时长与采样间隔（分钟）。旧 config.yml 只有 verify.min-hours 时迁到默认 30/10；
	 * 如果显式写了非法值（非数字、负数、不能整除等）也回退默认并在 warning 中说明，避免升级后无法启动。
	 * <p>版本迁移规则（只对加载时磁盘上原有的 config-version &lt; 4 生效一次）：</p>
	 * <ul>
	 *   <li>旧默认 60/20 → 写回 30/10 并把 config-version 升到 4；</li>
	 *   <li>已是 30/10 → 排程值不动，只把 config-version 升到 4；</li>
	 *   <li>其他合法的显式值（例如 90/30 或 60/25）→ 视为运维自定义，原样保留，只把 config-version 升到 4 并记录日志；</li>
	 *   <li>config-version &ge; 4 时显式写的任何合法值（包括再次主动写 60/20）都会按配置生效，不再被迁移覆盖。</li>
	 * </ul>
	 * 若总时长/间隔缺失、不合法或无法整除，则回退默认 30/10 并写回配置。
	 */
	public static ScheduleResolution resolveSchedule(Object totalMinutesValue, Object intervalMinutesValue, Object legacyMinHours) {
		return resolveSchedule(totalMinutesValue, intervalMinutesValue, legacyMinHours, null);
	}

	/** 带 config-version 的验证排程解析（纯函数，可单测）。 */
	public static ScheduleResolution resolveSchedule(Object totalMinutesValue, Object intervalMinutesValue, Object legacyMinHours, Object configVersion) {
		int version = parseConfigVersion(configVersion);
		boolean oldVersion = version < CONFIG_VERSION;
		if (totalMinutesValue == null && intervalMinutesValue == null) {
			return new ScheduleResolution(VerificationSchedule.defaults(), true, legacyMinHours != null,
				legacyMinHours == null ? null : "旧配置 verify.min-hours=" + legacyMinHours + " 已升级为 verify.total-minutes=" + VerificationSchedule.DEFAULT_TOTAL_MINUTES + " / sample-interval-minutes=" + VerificationSchedule.DEFAULT_INTERVAL_MINUTES,
				false, false, oldVersion, null);
		}
		try {
			int total = parsePositiveInt(totalMinutesValue, VERIFY_TOTAL_KEY);
			int interval = parsePositiveInt(intervalMinutesValue, VERIFY_INTERVAL_KEY);
			VerificationSchedule schedule = VerificationSchedule.of(total, interval);
			if (oldVersion && total == 60 && interval == 20) {
				return new ScheduleResolution(VerificationSchedule.defaults(), true, false, null, true, false, true,
					"旧默认验证排程 60/20 已迁移为总 " + VerificationSchedule.DEFAULT_TOTAL_MINUTES + " 分钟、每 " + VerificationSchedule.DEFAULT_INTERVAL_MINUTES + " 分钟采样一次，并升级 config-version 到 " + CONFIG_VERSION);
			}
			if (oldVersion) {
				boolean alreadyDefault = total == VerificationSchedule.DEFAULT_TOTAL_MINUTES && interval == VerificationSchedule.DEFAULT_INTERVAL_MINUTES;
				String notice = alreadyDefault
					? "验证排程已是 " + total + "/" + interval + "，只升级 config-version 到 " + CONFIG_VERSION
					: "检测到自定义验证排程 " + total + "/" + interval + "（不是旧默认 60/20），原样保留，只升级 config-version 到 " + CONFIG_VERSION;
				return new ScheduleResolution(schedule, false, false, null, false, !alreadyDefault, true, notice);
			}
			return new ScheduleResolution(schedule, false, false, null, false, false, false, null);
		} catch (IllegalArgumentException e) {
			return new ScheduleResolution(VerificationSchedule.defaults(), true, false,
				"无效验证排程配置（" + e.getMessage() + "），已回退默认 " + VerificationSchedule.DEFAULT_TOTAL_MINUTES + " 分钟 / " + VerificationSchedule.DEFAULT_INTERVAL_MINUTES + " 分钟并写回配置",
				false, false, oldVersion, null);
		}
	}

	/** 解析磁盘 config-version；缺失或非数字视为 0（需要走一遍迁移）。 */
	public static int parseConfigVersion(Object raw) {
		if (raw == null) return 0;
		if (raw instanceof Number n) return n.intValue();
		try { return Integer.parseInt(String.valueOf(raw).trim()); } catch (NumberFormatException e) { return 0; }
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
