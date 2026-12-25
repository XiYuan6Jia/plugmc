package com.xiyuan.plugmc.cloudmachine.world;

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
	private final int radius;
	private final int floorY;

	public WorkshopWorlds(JavaPlugin plugin, int radius, int floorY) {
		this.plugin = plugin;
		this.radius = radius;
		this.floorY = floorY;
	}
	public int radius() { return radius; }
	public int floorY() { return floorY; }

	/** 新建（或取回已有）一个独立的平坦工坊维度，并锁定边界和基础规则。 */
	public World create(String worldName) {
		World existing = Bukkit.getWorld(worldName);
		if (existing != null) return existing;
		World world = new WorldCreator(worldName)
			.generator(new FlatWorkshopGenerator(floorY))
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
		World existing = Bukkit.getWorld(worldName);
		if (existing != null) return existing;
		if (!safeName(worldName)) return null;
		Path dir = worldDir(worldName);
		if (!Files.isDirectory(dir)) return null;
		World world = new WorldCreator(worldName)
			.generator(new FlatWorkshopGenerator(floorY))
			.environment(World.Environment.NORMAL)
			.type(WorldType.FLAT)
			.generateStructures(false)
			.keepSpawnLoaded(net.kyori.adventure.util.TriState.FALSE)
			.createWorld();
		if (world != null) {
			if (worldName.startsWith("cloudmachine_archive_")) applyArchiveRules(world);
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
		world.setViewDistance(8);
		world.setSimulationDistance(8);
		world.getWorldBorder().setCenter(0.5, 0.5);
		world.getWorldBorder().setSize(radius * 2.0);
		world.getWorldBorder().setWarningDistance(8);
		Location spawn = new Location(world, 0.5, floorY + 1.0, 0.5, 0f, 0f);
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
		return new Location(world, 0.5, floorY + 1.0, 0.5, 0f, 0f);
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
		Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
		return container.resolve(worldName).normalize();
	}

	/** 复制已卸载的世界到档案目录；源和目标必须都是直接位于服务端世界容器下的安全名称。 */
	public boolean copyDirectory(String sourceWorldName, String targetWorldName) {
		if (!safeName(sourceWorldName) || !safeName(targetWorldName) || sourceWorldName.equals(targetWorldName)) return false;
		if (Bukkit.getWorld(sourceWorldName) != null || Bukkit.getWorld(targetWorldName) != null) return false;
		Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
		Path source = worldDir(sourceWorldName);
		Path target = worldDir(targetWorldName);
		if (!source.startsWith(container) || !target.startsWith(container) || source.equals(target)) return false;
		if (!Files.isDirectory(source) || Files.exists(target)) return false;
		try {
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
				Path dst = target.resolve(source.relativize(p).toString());
				if (Files.isDirectory(p)) Files.createDirectories(dst);
				else {
					Files.createDirectories(dst.getParent());
					Files.copy(p, dst, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	/** 只删除已卸载、位于 world container 直接子目录、名字以 allowedPrefix 开头的世界。 */
	public boolean delete(String worldName, String allowedPrefix) {
		if (!hasPrefix(worldName, allowedPrefix)) return false;
		if (Bukkit.getWorld(worldName) != null) return false;
		Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
		Path target = worldDir(worldName);
		if (!container.equals(target.getParent())) return false;
		if (!Files.exists(target)) return true;
		try {
			try (Stream<Path> walk = Files.walk(target)) {
				walk.sorted(Comparator.reverseOrder()).forEach(p -> {
					try { Files.deleteIfExists(p); } catch (IOException e) { plugin.getLogger().warning("删除工坊文件失败 " + p + "：" + e.getMessage()); }
				});
			}
			return !Files.exists(target);
		} catch (IOException e) {
			plugin.getLogger().warning("删除工坊世界失败 " + target + "：" + e.getMessage());
			return false;
		}
	}
}
