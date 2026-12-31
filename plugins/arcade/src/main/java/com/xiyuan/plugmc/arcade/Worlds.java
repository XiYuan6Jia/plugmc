package com.xiyuan.plugmc.arcade;

import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.ChunkGenerator;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Worlds implements Listener {
	static String name(Game g) { return "arcade_" + g.info().id(); }
	private final Arcade plugin;
	private World instance;
	private String error = "无";

	Worlds(Arcade plugin) { this.plugin = plugin; }

	static boolean game(World w) { return w != null && w.getName().startsWith("arcade_"); }
	static boolean cloud(World w) { return w.getName().startsWith("cloudmachine_"); }
	World active() { return instance; }

	private com.xiyuan.plugmc.roles.ProfileGroups groupsApi;

	void install() {
		Bukkit.getPluginManager().registerEvents(this, plugin);
		groupsApi = new com.xiyuan.plugmc.roles.ProfileGroups(plugin, "arcade_");
		groupsApi.install();
	}

	private boolean special(String name) { return name.startsWith("arcade_") || name.startsWith("cloudmachine_"); }

	private YamlConfiguration config(String name, String file) {
		var p = Bukkit.getPluginManager().getPlugin("Multiverse-" + name);
		if (p == null || !p.isEnabled()) return new YamlConfiguration();
		return YamlConfiguration.loadConfiguration(new File(p.getDataFolder(), file + ".yml"));
	}

	boolean ready() {
		var core = config("Core", "config");
		var inv = config("Inventories", "config");
		var groups = config("Inventories", "groups");
		return groupsApi.available() && Bukkit.getWorlds().stream().filter(w -> !cloud(w))
			.allMatch(w -> groupsApi.matches(w, game(w) ? "arcade" : "default"))
			&& !core.getBoolean("world.auto-import-default-worlds", true)
			&& !core.getBoolean("world.auto-import-3rd-party-worlds", true)
			&& !inv.getBoolean("performance.apply-playerdata-on-join", true)
			&& !inv.getBoolean("share-handling.enable-gamemode-share-handling", true)
			&& inv.getBoolean("sharables.use-byte-serialization-for-inventory-data")
			&& groups.getStringList("groups.default.worlds").equals(List.of("r=^(?!arcade_|cloudmachine_ws_|cloudmachine_archive_).*"))
			&& groups.getStringList("groups.arcade.worlds").equals(List.of("arcade_*"))
			&& groups.getStringList("groups.default.shares").equals(List.of("all"));
	}

	String report() {
		return "维度自检 · " + (ready() ? "分组与隔离监听正常" : "禁止开局，请检查 Multiverse 和分组")
			+ " · 已加载 " + Bukkit.getWorlds().stream().map(World::getName).toList() + " · 最近异常 " + error;
	}

	void fail(Exception ex) {
		error = ex.getClass().getSimpleName() + " " + ex.getMessage();
		plugin.getLogger().log(java.util.logging.Level.WARNING, "副本保护 " + error, ex);
	}

	// One reusable, registered void shell. No world enumeration for mutation, no folder deletion.
	World load(Game game) throws IOException {
		if (plugin.games.get(game.info().id()) != game) throw new IOException("未注册的玩法");
		String key = name(game);
		if (instance != null && !instance.getName().equals(key) && !release()) throw new IOException("旧副本仍在使用");
		if (!ready()) throw new IOException("分组自检未通过");
		if (instance != null && Bukkit.getWorld(key) == instance) return instance;
		Path dir = Bukkit.getServer().getLevelDirectory().resolve("dimensions/minecraft/" + key);
		Path reg = plugin.getDataFolder().toPath().resolve(key + ".owner");
		Path stamp = dir.resolve(".arcade-instance");
		if (Bukkit.getWorld(key) != null || Files.exists(Bukkit.getWorldContainer().toPath().resolve(key))
				|| Files.isSymbolicLink(dir) || Files.isSymbolicLink(dir.getParent())
				|| Files.isSymbolicLink(dir.getParent().getParent())) throw new IOException("同名世界或路径冲突");
		boolean fresh = Files.notExists(dir);
		if (!fresh && (!Files.isRegularFile(stamp, LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(reg, LinkOption.NOFOLLOW_LINKS)
				|| !Files.readString(stamp).equals(Files.readString(reg)))) throw new IOException("未登记的维度");
		World w = new WorldCreator(key).generator(new ChunkGenerator() {}).generateStructures(false).createWorld();
		if (w == null || !Files.isDirectory(dir) || !w.getKey().equals(NamespacedKey.minecraft(key)))
			throw new IOException("创建副本失败");
		w.setAutoSave(false);
		if (fresh) {
			String nonce = UUID.randomUUID().toString();
			Files.writeString(reg, nonce);
			Files.writeString(stamp, nonce, StandardOpenOption.CREATE_NEW);
		}
		instance = w;
		if (!groupsApi.matches(w, "arcade")) throw new IOException("副本分组错误");
		w.setGameRule(GameRules.SPAWN_MOBS, false);
		w.setGameRule(GameRules.KEEP_INVENTORY, true);
		w.setGameRule(GameRules.ADVANCE_TIME, false);
		w.setGameRule(GameRules.ADVANCE_WEATHER, false);
		w.setTime(12500);
		w.setStorm(false);
		w.setPVP(game.info().teams() || game.info().minimum() > 1);
		return w;
	}

	boolean release() {
		if (instance == null) return true;
		if (plugin.busy() || !instance.getPlayers().isEmpty() || !Bukkit.unloadWorld(instance, false)) return false;
		instance = null;
		return true;
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void teleport(PlayerTeleportEvent e) {
		if ((plugin.playing(e.getPlayer().getUniqueId()) || game(e.getFrom().getWorld()) || game(e.getTo().getWorld()))
				&& !plugin.sessions.permits(e.getPlayer(), e.getTo())) e.setCancelled(true);
	}

	void show(Player p, int offset) {
		var page = new Page("世界与维度管理");
		page.admin = true;
		var worlds = Bukkit.getWorlds();
		page.button(4, COMPASS, GOLD, "维度安全自检", () -> { p.sendMessage(report()); show(p, offset); },
			"已加载 " + worlds.size() + " 个 · " + (ready() ? "隔离正常" : "禁止开局"), "最近异常 " + error);
		for (int i = offset; i < Math.min(worlds.size(), offset + 27); i++) {
			World w = worlds.get(i);
			boolean visit = !special(w.getName());
			page.button(9 + i - offset, game(w) ? END_STONE : GRASS_BLOCK, AQUA, w.getName(),
				visit ? () -> visit(p, w) : null, w.getKey() + " · " + w.getEnvironment() + " · 已加载",
				"在线 " + w.getPlayerCount() + " · 区块 " + w.getLoadedChunks().length + " · 实体 " + w.getEntityCount(),
				game(w) ? "小游戏 · 会话隔离" : cloud(w) ? "云机器 · 角色隔离" : "生存共享 · 保护中",
				visit ? "点击前往安全出生点" : "只能经所属插件进入");
		}
		int slot = 39;
		for (Game g : plugin.games.values()) {
		boolean loaded = instance != null && instance.getName().equals(name(g));
		page.button(slot++, g.info().icon(), YELLOW, g.info().title() + " · " + (!loaded ? "加载空副本" : "卸载空副本"), () -> {
			try {
				if (plugin.busy()) p.sendMessage("仍有房间或恢复任务");
				else if (!loaded) load(g);
				else if (!release()) p.sendMessage("副本仍被占用");
			} catch (Exception e) { fail(e); p.sendMessage(error); }
			show(p, offset);
		}, "只有登记的空副本允许操作", "正式维度不能卸载或删除");
		}
		if (offset > 0) page.button(46, PAPER, AQUA, "上一页", () -> show(p, offset - 27));
		if (worlds.size() > offset + 27) page.button(52, PAPER, AQUA, "下一页", () -> show(p, offset + 27));
		page.show(p, () -> p.performCommand("admin-menu"));
	}

	private void visit(Player p, World w) {
		p.closeInventory();
		if (w.getName().equals("hub")) { p.performCommand("hub"); return; }
		if (w.getKey().toString().equals("plugmc:mega")) { p.performCommand("mega"); return; }
		if (Bukkit.getWorld(w.getUID()) != w) { p.sendMessage("世界已卸载"); return; }
		Location at = w.getSpawnLocation();
		for (int d = 0; d < 96; d++) {
			for (int y : new int[]{at.getBlockY() + d, at.getBlockY() - d}) {
				if (y <= w.getMinHeight() || y + 1 >= w.getMaxHeight()
						|| w.getEnvironment() == World.Environment.NETHER && y >= 126) continue;
				var b = w.getBlockAt(at.getBlockX(), y, at.getBlockZ());
				var floor = b.getRelative(0, -1, 0).getType();
				if (floor.isOccluding() && floor != MAGMA_BLOCK && b.isEmpty() && b.getRelative(0, 1, 0).isEmpty()) {
					if (!p.teleport(b.getLocation().add(.5, 0, .5))) p.sendMessage("传送被拦截");
					return;
				}
			}
		}
		p.sendMessage("出生点附近没有安全落脚处，已取消");
	}
}
