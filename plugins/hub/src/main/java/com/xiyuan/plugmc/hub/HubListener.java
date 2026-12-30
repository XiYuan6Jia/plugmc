package com.xiyuan.plugmc.hub;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.block.Block;

/** 主城保护：禁建造、禁 PvP、禁刷怪、掉虚空拉回、主城死亡原地重生。 */
public final class HubListener implements Listener {
	private final HubPlugin plugin;

	public HubListener(HubPlugin plugin) {
		this.plugin = plugin;
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onPlace(BlockPlaceEvent event) {
		HubConfig config = plugin.settings();
		if (!config.denyBuild() || !plugin.hubWorld().isHub(event.getBlock().getLocation())) {
			return;
		}
		if (event.getPlayer().hasPermission("hub.build")) {
			return;
		}
		event.setCancelled(true);
		event.getPlayer().sendMessage(HubText.component("&c主城大厅不允许建造。"));
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onBreak(BlockBreakEvent event) {
		HubConfig config = plugin.settings();
		if (!config.denyBuild() || !plugin.hubWorld().isHub(event.getBlock().getLocation())) {
			return;
		}
		if (event.getPlayer().hasPermission("hub.build")) {
			return;
		}
		event.setCancelled(true);
		event.getPlayer().sendMessage(HubText.component("&c主城大厅不允许破坏方块。"));
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onPvp(EntityDamageByEntityEvent event) {
		HubConfig config = plugin.settings();
		if (!config.denyPvp() || !plugin.hubWorld().isHub(event.getEntity().getLocation())) {
			return;
		}
		if (!(event.getEntity() instanceof Player)) {
			return;
		}
		if (event.getDamager() instanceof Player) {
			event.setCancelled(true);
		}
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onSpawn(CreatureSpawnEvent event) {
		HubConfig config = plugin.settings();
		if (!config.denyMobSpawn() || !plugin.hubWorld().isHub(event.getLocation())) {
			return;
		}
		// 只拦自然刷出来的怪。插件和命令召唤的实体（人偶、盔甲架、展示实体）也走
		// CreatureSpawnEvent，一律取消的话商业街的摊位模型和牌子根本建不出来。
		if (!isNaturalSpawn(event.getSpawnReason())) {
			return;
		}
		event.setCancelled(true);
	}

	/** 自然刷怪才拦；召唤、刷怪蛋、生成笼之外的人工来源都放行。 */
	private static boolean isNaturalSpawn(CreatureSpawnEvent.SpawnReason reason) {
		return reason == CreatureSpawnEvent.SpawnReason.NATURAL
			|| reason == CreatureSpawnEvent.SpawnReason.CHUNK_GEN
			|| reason == CreatureSpawnEvent.SpawnReason.SPAWNER
			|| reason == CreatureSpawnEvent.SpawnReason.RAID
			|| reason == CreatureSpawnEvent.SpawnReason.PATROL
			|| reason == CreatureSpawnEvent.SpawnReason.VILLAGE_INVASION
			|| reason == CreatureSpawnEvent.SpawnReason.REINFORCEMENTS
			|| reason == CreatureSpawnEvent.SpawnReason.NETHER_PORTAL
			|| reason == CreatureSpawnEvent.SpawnReason.LIGHTNING
			|| reason == CreatureSpawnEvent.SpawnReason.INFECTION
			|| reason == CreatureSpawnEvent.SpawnReason.DROWNED
			|| reason == CreatureSpawnEvent.SpawnReason.SLIME_SPLIT;
	}

	@EventHandler
	public void onRespawn(PlayerRespawnEvent event) {
		HubConfig config = plugin.settings();
		if (!config.respawnInHub() || !plugin.hubWorld().ready()) {
			return;
		}
		// 死亡时玩家还在主城里，直接在主城出生点重生
		if (!plugin.hubWorld().isHub(event.getPlayer().getLocation())) {
			return;
		}
		event.setRespawnLocation(plugin.hubWorld().spawn(config));
		Player player = event.getPlayer();
		// 重生后血量/饱食度已被重置，用新值重新锁定
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline()) {
				plugin.vitals().capture(player);
			}
		});
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onMove(PlayerMoveEvent event) {
		HubConfig config = plugin.settings();
		if (!plugin.hubWorld().isHub(event.getTo())) {
			return;
		}
		Player player = event.getPlayer();
		ParkourManager parkour = plugin.parkour();
		if (parkour != null && parkour.running(player) && event.getTo().getY() < config.floorY() - 8) {
			parkour.onFall(player);
			return;
		}
		if (config.rescueVoid() && event.getTo().getY() < 0) {
			event.setTo(plugin.hubWorld().spawn(config));
			player.sendMessage(HubText.component("&7你掉出了主城，已送回大厅。"));
			return;
		}
		ParkourCourse course = parkour == null ? null : parkour.course();
		if (course == null) {
			return;
		}
		Block from = event.getFrom().getBlock();
		Block to = event.getTo().getBlock();
		if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) {
			return;
		}
		ParkourCourse.Pad pad = course.padAt(to.getX(), to.getY() - 1, to.getZ());
		if (pad != null) {
			parkour.onPad(player, pad);
		}
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onFoodLevelChange(FoodLevelChangeEvent event) {
		HubConfig config = plugin.settings();
		if (!config.lockFood() || !(event.getEntity() instanceof Player player)) {
			return;
		}
		if (!plugin.hubWorld().isHub(player.getLocation())) {
			return;
		}
		// 吃东西仍然允许，吃到的结果成为新的锁定值；其余（饥饿消耗等）全部冻结
		if (event.getItem() != null) {
			plugin.getServer().getScheduler().runTask(plugin, () -> {
				if (player.isOnline()) {
					plugin.vitals().updateFood(player);
				}
			});
			return;
		}
		event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onRegainHealth(EntityRegainHealthEvent event) {
		HubConfig config = plugin.settings();
		if (!config.noNaturalRegen() || !(event.getEntity() instanceof Player player)) {
			return;
		}
		if (!plugin.hubWorld().isHub(player.getLocation())) {
			return;
		}
		EntityRegainHealthEvent.RegainReason reason = event.getRegainReason();
		if (reason != EntityRegainHealthEvent.RegainReason.CUSTOM) {
			// 饥饿/饱和/和平难度/药水等一切回血都关闭，避免主城内被补满血量
			event.setCancelled(true);
		}
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onFallDamage(EntityDamageEvent event) {
		HubConfig config = plugin.settings();
		if (!config.noFallDamage() || !(event.getEntity() instanceof Player)) {
			return;
		}
		if (event.getCause() != EntityDamageEvent.DamageCause.FALL) {
			return;
		}
		if (!plugin.hubWorld().isHub(event.getEntity().getLocation())) {
			return;
		}
		event.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onTeleport(PlayerTeleportEvent event) {
		if (!plugin.hubWorld().ready()) {
			return;
		}
		boolean leftHub = plugin.hubWorld().isHub(event.getFrom()) && !plugin.hubWorld().isHub(event.getTo());
		if (leftHub && plugin.parkour() != null) {
			plugin.parkour().onLeaveHub(event.getPlayer());
		}
		if (leftHub) {
			plugin.vitals().release(event.getPlayer().getUniqueId());
		}
		if (plugin.hubWorld().isHub(event.getTo()) && !plugin.hubWorld().isHub(event.getFrom())) {
			// /mega back 这类跨插件返回传送不覆盖主城自己的返回点
			if (!HubManager.isReturnTeleport(event.getPlayer())) {
				plugin.hubManager().rememberOnEnter(event.getPlayer(), event.getFrom());
			}
			// 传送事件在位置变更前触发，此时记录的是真正的进入前状态
			plugin.vitals().capture(event.getPlayer());
		}
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		plugin.vitals().release(event.getPlayer().getUniqueId());
		if (plugin.parkour() != null) {
			plugin.parkour().onQuit(event.getPlayer());
		}
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		Player player = event.getPlayer();
		plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
			if (player.isOnline() && plugin.hubWorld().isHub(player.getLocation())) {
				if (plugin.city() != null) {
					var feet = player.getLocation().getBlock();
					if (!feet.isPassable() || !feet.getRelative(0, 1, 0).isPassable()
						|| !feet.getRelative(0, -1, 0).getType().isSolid()) {
						player.teleport(plugin.hubWorld().spawn(plugin.settings()));
					}
					GrandCity.guide(player);
				}
				plugin.vitals().capture(player);
			}
		}, 2L);
		if (!plugin.settings().joinAuto()) {
			return;
		}
		plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
			if (player.isOnline()) {
				plugin.hubManager().performEnter(player);
			}
		}, 1L);
	}
}
