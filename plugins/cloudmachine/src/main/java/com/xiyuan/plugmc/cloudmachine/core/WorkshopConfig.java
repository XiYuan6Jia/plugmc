package com.xiyuan.plugmc.cloudmachine.core;

/**
 * 工坊尺寸配置的纯 Java 迁移/校验策略（与 Bukkit FileConfiguration 解耦，可单测）。
 * <p>新键 workshop.flat.chunk-side 是每边区块数；旧键 workshop.flat.size 是旧半径语义，不能复用。</p>
 */
public final class WorkshopConfig {
	public static final String CHUNK_SIDE_KEY = "workshop.flat.chunk-side";
	public static final String LEGACY_SIZE_KEY = "workshop.flat.size";
	public static final int CONFIG_VERSION = 2;

	public record Resolution(int chunkSide, boolean rewriteConfig, boolean legacyIgnored, String warning) {}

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
}
