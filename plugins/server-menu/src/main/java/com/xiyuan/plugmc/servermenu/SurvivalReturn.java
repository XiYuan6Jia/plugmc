package com.xiyuan.plugmc.servermenu;

import com.xiyuan.plugmc.ui.MenuSound;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class SurvivalReturn implements Listener {
	private final ServerMenuPlugin plugin;
	private final NamespacedKey last, visited;
	private final Map<UUID, Location> pending = new HashMap<>();
	private final Map<String, YamlConfiguration> legacy = new HashMap<>();

	SurvivalReturn(ServerMenuPlugin plugin) {
		this.plugin = plugin;
		last = new NamespacedKey(plugin, "survival_exit");
		visited = new NamespacedKey(plugin, "survival_visited");
		for (String name : new String[]{"hub", "megastructures"}) {
			var file = new File(plugin.getDataFolder().getParentFile(), name + "/returns.yml");
			if (file.isFile()) legacy.put(name, YamlConfiguration.loadConfiguration(file));
		}
	}

	static boolean survival(String key) {
		return key.equals("minecraft:overworld") || key.equals("minecraft:the_nether") || key.equals("minecraft:the_end");
	}

	private boolean survival(World world) {
		return world != null && survival(world.getKey().toString());
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void join(PlayerJoinEvent event) {
		Player p = event.getPlayer();
		var data = p.getPersistentDataContainer();
		if (data.has(visited)) return;
		boolean seen = p.hasPlayedBefore() || survival(p.getWorld());
		data.set(visited, PersistentDataType.BOOLEAN, seen);
		if (!seen || survival(p.getWorld())) return;
		// 只从当前所在的旧大厅/巨构恢复一次，绝不消费原插件的返程点。
		String name = p.getWorld().getKey().getKey();
		var source = legacy.get(name.equals("mega") ? "megastructures" : name);
		if (source == null) return;
		var section = source.getConfigurationSection("players." + p.getUniqueId());
		if (section == null) return;
		World world = Bukkit.getWorld(section.getString("world", ""));
		if (survival(world)) save(p, new Location(world, section.getDouble("x"), section.getDouble("y"),
			section.getDouble("z"), (float) section.getDouble("yaw"), (float) section.getDouble("pitch")));
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void teleport(PlayerTeleportEvent event) {
		var from = event.getFrom();
		var to = event.getTo();
		UUID id = event.getPlayer().getUniqueId();
		pending.remove(id);
		if (to == null || !survival(from.getWorld()) || survival(to.getWorld())) return;
		var snapshot = from.clone();
		pending.put(id, snapshot);
		Bukkit.getScheduler().runTask(plugin, () -> pending.remove(id, snapshot));
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void changed(PlayerChangedWorldEvent event) {
		var player = event.getPlayer();
		var from = pending.remove(player.getUniqueId());
		if (survival(player.getWorld())) player.getPersistentDataContainer().set(visited, PersistentDataType.BOOLEAN, true);
		else if (from != null && event.getFrom().equals(from.getWorld())) save(player, from);
	}

	@EventHandler
	public void quit(PlayerQuitEvent event) { pending.remove(event.getPlayer().getUniqueId()); }

	private void save(Player player, Location loc) {
		var data = player.getPersistentDataContainer();
		data.set(visited, PersistentDataType.BOOLEAN, true);
		data.set(last, PersistentDataType.STRING, loc.getWorld().getUID() + "," + loc.getX() + "," + loc.getY()
			+ "," + loc.getZ() + "," + loc.getYaw() + "," + loc.getPitch());
	}

	private Location read(String record) {
		if (record == null) return null;
		String[] f = record.split(",");
		if (f.length != 6) return null;
		try {
			World w = Bukkit.getWorld(UUID.fromString(f[0]));
			if (!survival(w)) return null;
			var loc = new Location(w, Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
				Float.parseFloat(f[4]), Float.parseFloat(f[5]));
			loc.checkFinite();
			return loc;
		} catch (IllegalArgumentException ex) { return null; }
	}

	void travel(Player player) {
		var data = player.getPersistentDataContainer();
		var loc = read(data.get(last, PersistentDataType.STRING));
		if (!data.getOrDefault(visited, PersistentDataType.BOOLEAN, true)) {
			plugin.menu().teleportToOverworldSpawn(player);
			return;
		}
		if (loc == null) {
			fail(player, "暂无可用的离开记录，请在生存世界导航中选择主世界出生点。");
			return;
		}
		var world = loc.getWorld();
		if (loc.getY() <= world.getMinHeight() || loc.getY() + 1.8 >= world.getMaxHeight()
			|| !world.getWorldBorder().isInside(loc)) { fail(player, "原位置超出世界范围。"); return; }
		var feet = loc.getBlock();
		var floor = feet.getRelative(0, -1, 0);
		if (!feet.isPassable() || !feet.getRelative(0, 1, 0).isPassable()
			|| (!floor.getType().isSolid() && feet.getType() != org.bukkit.Material.WATER)
			|| dangerous(feet) || dangerous(floor) || dangerous(feet.getRelative(0, 1, 0))) {
			fail(player, "原位置不安全，可在生存世界导航中选择主世界出生点。");
			return;
		}
		player.closeInventory();
		if (player.teleport(loc)) {
			MenuSound.SUCCESS.play(player);
			player.sendMessage(MenuText.component("&a已返回上次离开生存世界的位置。"));
		} else fail(player, "传送未完成，请先退出当前活动或工坊。");
	}

	private boolean dangerous(org.bukkit.block.Block block) {
		return switch (block.getType()) {
			case LAVA, FIRE, SOUL_FIRE, MAGMA_BLOCK, CAMPFIRE, SOUL_CAMPFIRE, CACTUS, POWDER_SNOW, NETHER_PORTAL, END_PORTAL -> true;
			default -> false;
		};
	}

	private void fail(Player player, String message) {
		MenuSound.FAIL.play(player);
		player.sendMessage(MenuText.component("&c" + message));
	}
}
