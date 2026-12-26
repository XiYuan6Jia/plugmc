package com.xiyuan.plugmc.cloudmachine.world;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 工坊世界目录解析。Paper 26.3 把 WorldCreator 创建的维度放在
 * {@code <level>/dimensions/minecraft/<world>}（见 DimensionType#getStorageFolder），
 * 而不是 old Bukkit 的 world container 直接子目录；只认旧位置会导致重启后
 * load/copy/delete 都找不到仍在磁盘上的工坊存档。这里集中保留两种布局并做安全名称校验。
 */
public final class WorkshopWorldFolders {
	public static final String DIMENSIONS = "dimensions";
	public static final String DEFAULT_NAMESPACE = "minecraft";
	private static final Pattern SAFE_NAME = Pattern.compile("[a-z0-9_-]{4,64}");
	private final Path worldContainer;
	private final Path levelRoot;

	public WorkshopWorldFolders(Path worldContainer, Path levelRoot) {
		if (worldContainer == null || levelRoot == null) throw new IllegalArgumentException("worldContainer/levelRoot 不能为空");
		this.worldContainer = worldContainer.toAbsolutePath().normalize();
		this.levelRoot = levelRoot.toAbsolutePath().normalize();
	}

	public Path worldContainer() { return worldContainer; }
	public Path levelRoot() { return levelRoot; }
	public Path dimensionsRoot() { return levelRoot.resolve(DIMENSIONS); }

	public boolean isSafeName(String worldName) { return worldName != null && SAFE_NAME.matcher(worldName).matches() && !worldName.contains(".."); }

	/** 旧 Bukkit 直接子目录：<world-container>/<worldName>。 */
	public Path legacyDir(String worldName) {
		requireSafe(worldName);
		return worldContainer.resolve(worldName).normalize();
	}

	/** Paper 26.3 当前维度目录：<level-root>/dimensions/minecraft/<worldName>。 */
	public Path dimensionDir(String worldName) {
		requireSafe(worldName);
		return dimensionsRoot().resolve(DEFAULT_NAMESPACE).resolve(worldName).normalize();
	}

	/** 两种布局都可能存在旧文件；先找新布局，再回退旧布局。 */
	public Optional<Path> existing(String worldName) {
		if (!isSafeName(worldName)) return Optional.empty();
		Path paper = dimensionDir(worldName);
		if (Files.isDirectory(paper)) return Optional.of(paper);
		Path legacy = legacyDir(worldName);
		if (Files.isDirectory(legacy)) return Optional.of(legacy);
		return Optional.empty();
	}

	/** 删除时两种布局都要覆盖；新目录在前。不安全名称不返回任何路径。 */
	public List<Path> candidates(String worldName) {
		if (!isSafeName(worldName)) return List.of();
		return List.of(dimensionDir(worldName), legacyDir(worldName));
	}

	/** 新建的专利档案副本必须写到 Paper 当前维度布局，之后 WorldCreator 才能再次加载。 */
	public Path targetDir(String worldName) { return dimensionDir(worldName); }

	private void requireSafe(String worldName) {
		if (!isSafeName(worldName)) throw new IllegalArgumentException("不安全的工坊世界名：" + worldName);
	}
}
