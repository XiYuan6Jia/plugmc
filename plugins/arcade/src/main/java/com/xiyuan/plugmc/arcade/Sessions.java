package com.xiyuan.plugmc.arcade;

import com.xiyuan.plugmc.roles.PlayerRoleService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.io.IOException;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.stream.Stream;

/** One immutable before-image per entry. Paper's player data and our ticket commit together. */
final class Sessions {
	private final Arcade plugin;
	final Path root;
	private final NamespacedKey ticket;
	private final Set<UUID> frozen = new HashSet<>();
	private final Map<UUID, Location> permits = new HashMap<>();
	private boolean broken;

	record Point(UUID world, double x, double y, double z, float yaw, float pitch) {
		static Point of(Location loc) {
			return loc == null ? null : new Point(loc.getWorld().getUID(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
		}
		Location resolve() {
			return new Location(Objects.requireNonNull(Bukkit.getWorld(world), "原维度未加载"), x, y, z, yaw, pitch);
		}
	}

	record Before(UUID player, UUID room, String game, long created, Point origin, Point death,
			PlayerRoleService.Snapshot profile, Map<String,Integer> stats,
			int freeze, int arrows, boolean invulnerable, boolean gliding, float walk, float fly) {}

	Sessions(Arcade plugin) {
		this.plugin = plugin;
		root = plugin.getDataFolder().toPath().resolve("sessions");
		ticket = new NamespacedKey(plugin, "session");
		try {
			Files.createDirectories(root);
			try (Stream<Path> paths = Files.list(root)) {
				paths.filter(f -> f.toString().endsWith(".pending")).forEach(path ->
					frozen.add(UUID.fromString(path.getFileName().toString().split("[.]")[0])));
			}
		} catch (Exception e) { broken = true; plugin.worlds.fail(e); }
	}

	boolean locked(UUID id) { return frozen.contains(id); }
	boolean busy() { return broken || !frozen.isEmpty(); }
	Set<UUID> pending() { return Set.copyOf(frozen); }
	Path pending(UUID id) { return root.resolve(id + ".pending"); }
	String ticket(Player p) { return p.getPersistentDataContainer().get(ticket, PersistentDataType.STRING); }

	void check(Player p) {
		if (!p.isOnline() || p.isDead() || !p.isValid() || p.isSleeping() || p.isInsideVehicle()
				|| !p.getPassengers().isEmpty() || Worlds.game(p.getWorld()) || Worlds.cloud(p.getWorld())
				|| !p.getItemOnCursor().isEmpty() || ticket(p) != null || locked(p.getUniqueId())
				|| p.isGliding() || p.getGameMode() == GameMode.SPECTATOR
				|| p.getPersistentDataContainer().has(new NamespacedKey("cloudmachine", "pending_role")))
			throw new IllegalStateException("请先退出特殊角色、交通工具或飞行，收起光标物品");
	}

	private static String checksum(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
				.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		} catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
	}

	void save(Player p, UUID room, String game) throws IOException {
		check(p);
		p.closeInventory();
		check(p);
		UUID id = p.getUniqueId();
		Map<String,Integer> stats = new HashMap<>();
		for (Statistic s : Statistic.values()) {
			if (s.getType() == Statistic.Type.UNTYPED) stats.put(s.name(), p.getStatistic(s));
		}
		Before b = new Before(id, room, game, System.currentTimeMillis(), Point.of(p.getLocation()),
			Point.of(p.getLastDeathLocation()), PlayerRoleService.capture(p), stats, p.getFreezeTicks(), p.getArrowsInBody(),
			p.isInvulnerable(), p.isGliding(), p.getWalkSpeed(), p.getFlySpeed());
		String raw = Disk.JSON.toJson(b);
		String receipt = room + "/" + id;
		Path image = root.resolve(receipt + ".json");
		if (Files.exists(image) || Files.exists(pending(id))) throw new IOException("存在未核对会话");
		Disk.write(image, raw);
		String token = receipt + "/" + checksum(raw);
		read(id, token);
		Disk.write(pending(id), token);
		frozen.add(id);
		p.getPersistentDataContainer().set(ticket, PersistentDataType.STRING, token);
		p.saveData();
		note(id, token, "SAVED");
	}

	private Before read(UUID id, String token) throws IOException {
		String[] parts = token.split("/");
		if (parts.length != 3 || !parts[1].equals(id.toString())) throw new IOException("会话身份不一致");
		UUID room = UUID.fromString(parts[0]);
		String raw = Files.readString(root.resolve(room.toString()).resolve(id + ".json"));
		if (!checksum(raw).equals(parts[2])) throw new IOException("快照校验失败");
		Before b = Disk.JSON.fromJson(raw, Before.class);
		if (!b.player.equals(id) || !room.equals(b.room)) throw new IOException("快照归属不一致");
		return b;
	}

	private void note(UUID id, String token, String msg) throws IOException {
		UUID room = UUID.fromString(token.split("/")[0]);
		Files.writeString(root.resolve(room.toString()).resolve(id + ".log"), Instant.now() + " " + msg + "\n",
			StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}

	void enter(Player p, Location location) throws IOException {
		if (!locked(p.getUniqueId()) || location.getWorld() != plugin.worlds.active()) throw new IOException("入场无效");
		warp(p, location);
		var fresh = PlayerRoleService.fresh(location);
		fresh.gameMode = GameMode.SURVIVAL;
		fresh.flight = false;
		fresh.slot = 0;
		PlayerRoleService.install(p, fresh);
		p.setInvulnerable(false);
		p.setFreezeTicks(0);
		p.setArrowsInBody(0);
		p.setWalkSpeed(.2f);
		p.setFlySpeed(.1f);
		p.setNoDamageTicks(20);
		note(p.getUniqueId(), ticket(p), "RUNNING");
	}

	void relocate(Player p, Location dest) {
		if (!locked(p.getUniqueId()) || dest.getWorld() != plugin.worlds.active() || p.getWorld() != dest.getWorld())
			throw new IllegalStateException("非本局传送");
		try { warp(p, dest); } catch (IOException e) { throw new IllegalStateException(e); }
	}

	private void warp(Player p, Location dest) throws IOException {
		if (!p.isOnline() || p.isDead()) throw new IOException("等待重新登录");
		permits.put(p.getUniqueId(), dest.clone());
		try {
			if (!p.teleport(dest) || p.getWorld() != dest.getWorld() || p.getLocation().distanceSquared(dest) > .01)
				throw new IOException("传送未完成");
		} finally { permits.remove(p.getUniqueId()); }
	}

	boolean permits(Player p, Location dest) {
		// Paper normalizes yaw and signed zero pitch before firing the event.
		Location expected = permits.get(p.getUniqueId());
		return expected != null && expected.getWorld() == dest.getWorld() && expected.distanceSquared(dest) < 1e-10;
	}

	boolean recover(Player p) {
		UUID id = p.getUniqueId();
		String token = ticket(p);
		if (!locked(id) && token == null && !Worlds.game(p.getWorld())) return true;
		frozen.add(id);
		try {
			if (token != null) {
				if (Files.exists(pending(id)) && !token.equals(Files.readString(pending(id))))
					throw new IOException("会话凭据冲突");
				Before b = read(id, token);
				note(id, token, "RESTORING");
				p.closeInventory();
				Location dest = b.origin.resolve();
				if (Worlds.game(dest.getWorld()) || Worlds.cloud(dest.getWorld())) throw new IOException("非法返回点");
				warp(p, dest);
				PlayerRoleService.install(p, b.profile);
				p.setFreezeTicks(b.freeze);
				p.setArrowsInBody(b.arrows);
				p.setInvulnerable(b.invulnerable);
				p.setWalkSpeed(b.walk);
				p.setFlySpeed(b.fly);
				if (!Objects.equals(Point.of(p.getLastDeathLocation()), b.death))
					p.setLastDeathLocation(b.death == null ? null : b.death.resolve());
				b.stats.forEach((key, value) -> {
					Statistic stat = Statistic.valueOf(key);
					if (p.getStatistic(stat) != value) p.setStatistic(stat, value);
				});
				p.getPersistentDataContainer().remove(ticket);
				try { p.saveData(); }
				catch (RuntimeException ex) { p.getPersistentDataContainer().set(ticket, PersistentDataType.STRING, token); throw ex; }
				note(id, token, "RESTORED");
			} else if (Worlds.game(p.getWorld()) || hasGameItems(p)) {
				throw new IOException("缺少会话凭据，拒绝覆盖");
			}
			// A pending file without the player ticket is a crash before entry or after the save.
			Files.deleteIfExists(pending(id));
			frozen.remove(id);
			return true;
		} catch (Exception ex) {
			plugin.worlds.fail(ex);
			if (token != null) try { note(id, token, "ERROR " + ex); } catch (Exception ignored) {}
			if (p.isOnline() && !p.isDead()) p.kick(Component.text("已保留原始角色，请重新登录恢复，仍异常请联系管理员"));
			return false;
		}
	}

	boolean hasGameItems(Player p) {
		for (ItemStack item : p.getInventory().getContents())
			if (item != null && item.getPersistentDataContainer().has(new NamespacedKey(plugin, "temporary"))) return true;
		return false;
	}
}
