package com.xiyuan.plugmc.hub;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.*;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 直接监听按键边沿，绝不写入玩家的飞行能力或跨世界角色数据。 */
final class SightseeingJump implements Listener {
	private final HubPlugin plugin;
	private final Map<UUID, Integer> takeoffs = new HashMap<>();

	SightseeingJump(HubPlugin plugin) {
		this.plugin = plugin;
	}

	static boolean inside(int x, int z, int edge) {
		return x >= -edge && x <= edge && z >= -edge && z <= edge;
	}

	static boolean doubleTap(Integer first, int tick) {
		return first != null && tick - first >= 0 && tick - first <= 8;
	}

	static Vector impulse(Location at, int edge) {
		double up = Math.max(0, Math.min(1, -at.getPitch() / 75.0));
		double yaw = Math.toRadians(at.getYaw());
		double speed = 1.28 * (1 - up);
		return new Vector(limit(-Math.sin(yaw) * speed, at.getX(), edge),
			1.55 + .78 * up, limit(Math.cos(yaw) * speed, at.getZ(), edge));
	}

	// 给边缘留出减速余量，贴边往城外看时仍可原地向上跳。
	private static double limit(double speed, double pos, int edge) {
		double room = speed > 0 ? edge + 1 - pos : pos + edge;
		return Math.copySign(Math.min(Math.abs(speed), Math.max(0, room - 3) / 13), speed);
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void input(PlayerInputEvent event) {
		Player p = event.getPlayer();
		if (!event.getInput().isJump() || p.getCurrentInput().isJump()) return;
		UUID id = p.getUniqueId();
		Integer first = takeoffs.remove(id);
		Location at = p.getLocation();
		if (!plugin.hubWorld().isHub(at)) return;
		int edge = plugin.city() == null ? plugin.settings().radius() : CityPlan.EDGE;
		if (!inside(at.getBlockX(), at.getBlockZ(), edge) || at.getY() < plugin.settings().floorY() - 3
			|| plugin.parkour().running(p) || p.isDead() || p.isInsideVehicle() || p.isGliding()
			|| p.isInWater() || p.isSwimming() || p.isFlying() || p.getAllowFlight()
			|| (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE)) return;
		int now = Bukkit.getCurrentTick();
		if (p.isOnGround()) {
			takeoffs.put(id, now);
		} else if (doubleTap(first, now)) {
			p.setVelocity(impulse(at, edge));
			p.getWorld().spawnParticle(Particle.CLOUD, at, 9, .28, .07, .28, .025);
			p.playSound(at, Sound.ENTITY_BREEZE_SHOOT, .48f, 1.35f);
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void teleport(PlayerTeleportEvent e) { reset(e); }
	@EventHandler public void quit(PlayerQuitEvent e) { reset(e); }
	@EventHandler public void respawn(PlayerRespawnEvent e) { reset(e); }
	@EventHandler public void changeWorld(PlayerChangedWorldEvent e) { reset(e); }
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void gameMode(PlayerGameModeChangeEvent e) { reset(e); }
	private void reset(PlayerEvent e) { takeoffs.remove(e.getPlayer().getUniqueId()); }
}
