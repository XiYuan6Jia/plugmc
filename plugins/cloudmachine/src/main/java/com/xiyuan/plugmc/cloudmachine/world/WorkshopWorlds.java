package com.xiyuan.plugmc.cloudmachine.world;

import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
import io.papermc.paper.util.Tick;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Biome;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 云端工坊/专利档案的世界生命周期：每个尝试独立世界名；删除只处理明确属于插件的安全前缀目录。 */
public final class WorkshopWorlds {
	private static final Pattern SAFE_NAME = Pattern.compile("[a-z0-9_-]{4,64}");
	private final JavaPlugin plugin;
	private final WorkshopGeometry geometry;
	private final int floorY;

	public WorkshopWorlds(JavaPlugin plugin, WorkshopGeometry geometry, int floorY) {
		if (geometry == null) throw new IllegalArgumentException("geometry 不能为空");
		this.plugin = plugin;
		this.geometry = geometry;
		this.floorY = floorY;
	}
	/** Paper 26.3 的维度目录解析：<level>/dimensions/minecraft/<world>，并兼容旧版 world-container 直接子目录。 */
	public WorkshopWorldFolders folders() {
		return new WorkshopWorldFolders(Bukkit.getWorldContainer().toPath(), Bukkit.getServer().getLevelDirectory());
	}
	public WorkshopGeometry geometry() { return geometry; }
	public int floorY() { return floorY; }

	/** 新建（或取回已有）一个独立的平坦工坊维度，并锁定边界和基础规则。 */
	public World create(String worldName) {
		World existing = Bukkit.getWorld(worldName);
		if (existing != null) { applyWorkshopRules(existing); return existing; }
		World world = new WorldCreator(worldName)
			.generator(new FlatWorkshopGenerator(floorY, geometry))
			.environment(World.Environment.NORMAL)
			.type(WorldType.FLAT)
			.generateStructures(false)
			.keepSpawnLoaded(net.kyori.adventure.util.TriState.FALSE)
			.createWorld();
		if (world == null) throw new IllegalStateException("无法创建工坊世界 " + worldName);
		applyWorkshopRules(world);
		return world;
	}

	public World load(String worldName) {
		if (!safeName(worldName)) return null;
		boolean archive = worldName.startsWith("cloudmachine_archive_");
		World existing = Bukkit.getWorld(worldName);
		if (existing != null) {
			// 已加载的进行中工坊也要在当前规则路径上收敛边界（旧世界升级回来时旧边界可能仍是 256 格）。档案保留历史边界。
			if (!archive) applyWorkshopRules(existing);
			return existing;
		}
		// Paper 26.3 把新维度保存在 <level>/dimensions/minecraft/<world>；旧版本在 world-container 直接子目录。
		// 只认 getWorldContainer()/worldName 会漏掉真实存档，重启后 continue 报“工坊维度不存在”。
		if (folders().existing(worldName).isEmpty()) return null;
		World world = new WorldCreator(worldName)
			.generator(new FlatWorkshopGenerator(floorY, geometry))
			.environment(World.Environment.NORMAL)
			.type(WorldType.FLAT)
			.generateStructures(false)
			.keepSpawnLoaded(net.kyori.adventure.util.TriState.FALSE)
			.createWorld();
		if (world != null) {
			if (archive) applyArchiveRules(world);
			else applyWorkshopRules(world);
		}
		return world;
	}

	public void applyWorkshopRules(World world) {
		world.setDifficulty(Difficulty.NORMAL);
		world.setStorm(false);
		world.setThundering(false);
		world.setTime(6000L);
		world.setGameRule(GameRules.ADVANCE_TIME, false);
		world.setGameRule(GameRules.ADVANCE_WEATHER, false);
		world.setGameRule(GameRules.KEEP_INVENTORY, true);
		world.setGameRule(GameRules.SPAWN_MOBS, false);
		world.setGameRule(GameRules.MOB_GRIEFING, false);
		world.setAutoSave(true);
		// 视距恰好覆盖边界内的区块；4×4 区块为 3（最小 2），避免无故把远处旧外围区块加载成活动区块。
		int viewDistance = Math.min(32, Math.max(2, geometry.chunkSide() - 1));
		world.setViewDistance(viewDistance);
		world.setSimulationDistance(viewDistance);
		// WorldBorder 的边界是 [center-size/2, center+size/2) 的半开区间：中心必须对齐区块边界。
		// 4×4 区块：center=0、size=64 → [-32,32)，恰好覆盖 chunk -2..1、方块 -32..31；不能用 center=0.5 跨入第 5 个区块。
		world.getWorldBorder().setCenter(geometry.borderCenterX(), geometry.borderCenterZ());
		world.getWorldBorder().setSize(geometry.borderSize());
		world.getWorldBorder().setWarningDistance(2);
		Location spawn = spawn(world);
		world.setSpawnLocation(spawn);
	}

	/** 专利档案查看：尽量关闭随机刻、爆炸、刷怪、掉落和自动保存，避免访客触发机器再运行。 */
	public void applyArchiveRules(World world) {
		world.setAutoSave(false);
		world.setDifficulty(Difficulty.PEACEFUL);
		world.setStorm(false);
		world.setThundering(false);
		world.setTime(6000L);
		world.setGameRule(GameRules.ADVANCE_TIME, false);
		world.setGameRule(GameRules.ADVANCE_WEATHER, false);
		world.setGameRule(GameRules.RANDOM_TICK_SPEED, 0);
		world.setGameRule(GameRules.TNT_EXPLODES, false);
		world.setGameRule(GameRules.MOB_GRIEFING, false);
		world.setGameRule(GameRules.SPAWN_MOBS, false);
		world.setGameRule(GameRules.MOB_DROPS, false);
		world.setGameRule(GameRules.BLOCK_DROPS, false);
	}

	public Location spawn(World world) {
		return new Location(world, geometry.borderCenterX() + 0.5, floorY + 1.0, geometry.borderCenterZ() + 0.5, 0f, 0f);
	}

	public boolean unload(String worldName, boolean save) {
		World world = Bukkit.getWorld(worldName);
		if (world == null) return true;
		world.save();
		world.setAutoSave(false);
		return Bukkit.unloadWorld(world, save);
	}

	public boolean safeName(String name) { return name != null && SAFE_NAME.matcher(name).matches() && !name.contains(".."); }
	public boolean hasPrefix(String name, String prefix) { return safeName(name) && name.startsWith(prefix); }

	public Path worldDir(String worldName) {
		return folders().dimensionDir(worldName);
	}

	/** 复制已卸载的世界到 Paper 26.3 的档案维度目录；源兼容新旧布局，目标必须是当前维度目录。 */
	public boolean copyDirectory(String sourceWorldName, String targetWorldName) {
		if (!safeName(sourceWorldName) || !safeName(targetWorldName) || sourceWorldName.equals(targetWorldName)) return false;
		if (Bukkit.getWorld(sourceWorldName) != null || Bukkit.getWorld(targetWorldName) != null) return false;
		WorkshopWorldFolders f = folders();
		Path source = f.existing(sourceWorldName).orElse(null);
		Path target = f.targetDir(targetWorldName);
		if (source == null || source.equals(target)) return false;
		Path sourceParent = source.getParent();
		if (sourceParent == null || (!sourceParent.equals(f.dimensionsRoot().resolve(WorkshopWorldFolders.DEFAULT_NAMESPACE).normalize()) && !sourceParent.equals(f.worldContainer()))) return false;
		if (!target.equals(f.targetDir(targetWorldName)) || !f.dimensionsRoot().resolve(WorkshopWorldFolders.DEFAULT_NAMESPACE).normalize().equals(target.getParent())) return false;
		if (!Files.isDirectory(source) || Files.exists(target)) return false;
		try {
			Files.createDirectories(target.getParent());
			copyTree(source, target);
			return true;
		} catch (IOException e) {
			plugin.getLogger().warning("复制专利档案失败：" + sourceWorldName + " -> " + targetWorldName + "：" + e.getMessage());
			return false;
		}
	}

	private static void copyTree(Path source, Path target) throws IOException {
		try (Stream<Path> stream = Files.walk(source)) {
			for (Path p : stream.toList()) {
				// A new archive must get its own Paper world identity, even while the source is loaded.
				if (p.equals(source.resolve("data/paper/metadata.dat")) || p.equals(source.resolve("uid.dat"))
						|| p.equals(source.resolve("session.lock"))) continue;
				if (Files.isSymbolicLink(p)) throw new IOException("拒绝复制符号链接");
				Path dst = target.resolve(source.relativize(p).toString());
				if (Files.isDirectory(p)) Files.createDirectories(dst);
				else {
					Files.createDirectories(dst.getParent());
					Files.copy(p, dst, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	/** 只删除已卸载、位于 Paper 当前维度目录或旧 world-container 直接子目录、名字以 allowedPrefix 开头的世界。 */
	public boolean delete(String worldName, String allowedPrefix) {
		if (!hasPrefix(worldName, allowedPrefix)) return false;
		if (Bukkit.getWorld(worldName) != null) return false;
		WorkshopWorldFolders f = folders();
		if (!f.isSafeName(worldName)) return false;
		boolean allDeleted = true;
		for (Path target : f.candidates(worldName)) {
			Path parent = target.getParent();
			Path expectedParent = target.equals(f.dimensionDir(worldName)) ? f.dimensionsRoot().resolve(WorkshopWorldFolders.DEFAULT_NAMESPACE).normalize() : f.worldContainer();
			if (parent == null || !expectedParent.equals(parent) || !containerMatches(f, target)) { allDeleted = false; continue; }
			if (!Files.exists(target)) continue;
			try {
				try (Stream<Path> walk = Files.walk(target)) {
					walk.sorted(Comparator.reverseOrder()).forEach(p -> {
						try { Files.deleteIfExists(p); } catch (IOException e) { plugin.getLogger().warning("删除工坊文件失败 " + p + "：" + e.getMessage()); }
					});
				}
				if (Files.exists(target)) allDeleted = false;
			} catch (IOException e) {
				plugin.getLogger().warning("删除工坊世界失败 " + target + "：" + e.getMessage());
				allDeleted = false;
			}
		}
		return allDeleted;
	}
	private static boolean containerMatches(WorkshopWorldFolders f, Path target) {
		// getWorldContainer() 在 Paper 26.3 是 level 目录的父目录；只允许两处固定父目录。
		return target.startsWith(f.worldContainer()) || target.startsWith(f.levelRoot());
	}
}
