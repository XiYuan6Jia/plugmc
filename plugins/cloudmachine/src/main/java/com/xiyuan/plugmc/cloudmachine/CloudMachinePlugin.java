package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.world.PlayerRoleService;
import com.xiyuan.plugmc.cloudmachine.world.WorkshopWorlds;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

/** 云端机器主插件：工坊维度/角色隔离、验证封存、专利档案与调用仓库。 */
public final class CloudMachinePlugin extends JavaPlugin implements Listener {
	private CloudStore store;
	private CloudService service;
	private RoleStateStore roles;
	private WorkshopWorlds worlds;
	private CloudGui gui;
	private CloudListener listener;
	private BukkitTask clockTask;
	private long lastClockWall;
	private long lastPeriodicSave;
	private String prefix = "cloudmachine_ws_";
	private String archivePrefix = "cloudmachine_archive_";
	private int radius = 128;
	private int floorY = 64;
	private int minHours = 3;

	@Override public void onEnable() {
		try {
			saveDefaultConfig();
			prefix = getConfig().getString("workshop.world-prefix", prefix);
			archivePrefix = getConfig().getString("workshop.archive-prefix", archivePrefix);
			radius = Math.max(32, getConfig().getInt("workshop.flat.size", radius));
			floorY = getConfig().getInt("workshop.flat.floor-y", floorY);
			minHours = Math.max(1, getConfig().getInt("verify.min-hours", minHours));
			this.store = new CloudStore(this);
			this.service = new CloudService(store, store.load());
			this.roles = new RoleStateStore(this);
			this.roles.load();
			this.worlds = new WorkshopWorlds(this, radius, floorY);
			this.gui = new CloudGui(this, service);
			this.listener = new CloudListener(this);
			getServer().getPluginManager().registerEvents(this.listener, this);
			getServer().getPluginManager().registerEvents(gui, this);
			CloudCommand cmd = new CloudCommand(this, service, gui);
			PluginCommand command = getCommand("cloudmachine");
			if (command != null) { command.setExecutor(cmd); command.setTabCompleter(cmd); }
			CloudMenuService menu = new CloudMenuService() {
				@Override public void openMain(Player p) { gui.openMain(p); }
			};
			getServer().getServicesManager().register(CloudMenuService.class, menu, this, ServicePriority.Normal);
			cleanupPendingDeletes();
			lastClockWall = System.currentTimeMillis();
			lastPeriodicSave = service.state().serverClockMillis;
			// 启动恢复：仍有验证中的机器时重新加载它的工坊世界，并只按服务器时钟续测；不按墙钟补发。
			for (Workshop w : service.state().workshops.values()) {
				if (w.status == WorkshopStatus.VERIFYING && w.verificationActive) {
					try {
						World wd = worlds.load(w.worldName);
						if (wd == null) { w.failReason = "启动时验证世界缺失"; getLogger().warning("验证世界缺失：" + w.worldName); }
						else if (wd.getName().startsWith(prefix)) addVerificationTickets(wd);
					} catch (RuntimeException ex) { getLogger().warning("恢复验证世界失败 " + w.worldName + "：" + ex.getMessage()); }
				}
			}
			saveState();
			clockTask = getServer().getScheduler().runTaskTimer(this, this::tickClock, 20L, 20L);
			getLogger().info("云端机器 已启用（工坊世界前缀 " + prefix + "，采样最小 " + minHours + " 小时）");
		} catch (RuntimeException e) {
			getLogger().severe("云端机器启动失败：" + e.getMessage());
			throw e;
		}
	}

	@Override public void onDisable() {
		if (clockTask != null) { clockTask.cancel(); clockTask = null; }
		// 停服只保存工坊快照，不切换玩家状态；再次上线时由登录恢复统一还原主服。
		for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
			try { saveWorkshopRole(p); } catch (RuntimeException ex) { getLogger().warning("停用时保存工坊角色失败：" + ex.getMessage()); }
		}
		if (service != null) { try { saveState(); } catch (RuntimeException e) { getLogger().warning("停用保存失败：" + e.getMessage()); } }
	}

	CloudService service() { return service; }
	RoleStateStore roles() { return roles; }
	WorkshopWorlds worlds() { return worlds; }
	CloudGui gui() { return gui; }
	CloudListener listener() { return listener; }
	int radius() { return radius; }
	int minHours() { return minHours; }
	String worldPrefix() { return prefix; }
	String archivePrefix() { return archivePrefix; }
	CloudStore store() { return store; }

	void saveState() { if (store != null && service != null) { store.save(service.state()); service.takeDirty(); } }

	/** 每 tick 按单调墙钟推进共享服务器时钟；所有调用以同一个全局小时结算，停服不补。 */
	private void tickClock() {
		long now = System.currentTimeMillis();
		long delta = Math.min(Math.max(0L, now - lastClockWall), 1000L);
		lastClockWall = now;
		PluginState st = service.state();
		st.serverClockMillis += delta;
		long dueHour = st.serverClockMillis / 3_600_000L;
		while (st.serverHour < dueHour) {
			st.serverHour++;
			int settled = service.settleAllCalls(st.serverHour);
			if (settled > 0) getLogger().info("全局小时 " + st.serverHour + " 已结算 " + settled + " 个云端调用");
			for (Workshop w : new ArrayList<>(st.workshops.values())) {
				if (w.status == WorkshopStatus.VERIFYING && w.verificationActive && w.lastVerifiedHour != st.serverHour) {
					try { listener.verifyHour(w); } catch (RuntimeException ex) { getLogger().warning("验证小时采样异常 " + w.id + "：" + ex.getMessage()); }
				}
			}
			saveState();
		}
		if (st.serverClockMillis - lastPeriodicSave >= 30_000L) { lastPeriodicSave = st.serverClockMillis; saveState(); }
	}

	void saveIfDirty() { if (service.takeDirty()) saveState(); }

	void unloadWorkshop(String worldName) {
		if (worldName != null && Bukkit.getWorld(worldName) != null) worlds.unload(worldName, true);
	}

	/** 保存主服快照，切到独立工坊创造角色；如果仍是同一工坊，直接恢复其工坊快照。 */
	boolean enterWorkshop(Player player, Workshop w) {
		World world = worlds.load(w.worldName);
		if (world == null) { player.sendMessage("工坊维度不存在：" + w.id); return false; }
		RoleStateStore.Entry existing = roles.get(player.getUniqueId());
		if (existing != null && existing.mainSnapshot != null && player.getWorld() != null
			&& !player.getWorld().getName().startsWith(prefix) && !player.getWorld().getName().startsWith(archivePrefix)) {
			// 玩家此时在主服角色。丢弃旧设计的工坊快照，只用当前主服状态作为新快照，
			// 否则 abandon 后再 new 会被旧 workshopSnapshot 卡住。
			existing = null;
			roles.remove(player.getUniqueId());
		}
		if (existing == null) {
			PlayerRoleService.Snapshot main = PlayerRoleService.capture(player);
			PlayerRoleService.Snapshot ws = PlayerRoleService.fresh(worlds.spawn(world));
			roles.put(player.getUniqueId(), new RoleStateStore.Entry(main, ws));
			roles.save();
			PlayerRoleService.apply(player, ws, world);
			player.sendMessage("已进入云端工坊 " + w.id + "（独立创造角色，主服状态已保存）");
			return true;
		}
		if (existing.workshopSnapshot != null && w.worldName.equals(existing.workshopSnapshot.worldName)) {
			existing.mainSnapshot = PlayerRoleService.capture(player);
			roles.save();
			PlayerRoleService.apply(player, existing.workshopSnapshot, world);
			player.setGameMode(GameMode.CREATIVE);
			player.sendMessage("已继续设计 " + w.id);
			return true;
		}
		player.sendMessage("现在的角色状态与这个工坊不匹配，请联系管理员检查角色快照。");
		return false;
	}

	void restoreMain(Player player, RoleStateStore.Entry entry) {
		PlayerRoleService.Snapshot main = entry.mainSnapshot;
		if (main == null) { roles.remove(player.getUniqueId()); roles.save(); return; }
		World world = Bukkit.getWorld(main.worldName == null ? "" : main.worldName);
		if (world == null) world = Bukkit.getWorlds().get(0);
		PlayerRoleService.apply(player, main, world);
		// 保留 Entry（和 workshopSnapshot），这样断线/退出后再 continue 仍能回到同一台设计。
		// 同时刷新主服快照为恢复后的实际状态，玩家在主服继续活动后下一次进入工坊会保存最新主服状态。
		entry.mainSnapshot = PlayerRoleService.capture(player);
		roles.save();
		player.sendMessage("已退出工坊，主服角色状态已恢复");
	}

	void dropRole(Player player) {
		roles.remove(player.getUniqueId());
		roles.save();
	}

	/** 加载验证世界周围的插件区块票据，保证玩家下线后机器仍被服务器 tick；注销时移除。 */
	void addVerificationTickets(World world) {
		if (world == null) return;
		int minCx = Math.floorDiv(-radius, 16), maxCx = Math.floorDiv(radius, 16);
		int minCz = Math.floorDiv(-radius, 16), maxCz = Math.floorDiv(radius, 16);
		for (int cx = minCx; cx <= maxCx; cx++) for (int cz = minCz; cz <= maxCz; cz++) world.addPluginChunkTicket(cx, cz, this);
	}

	void removeVerificationTickets(World world) {
		if (world == null) return;
		int minCx = Math.floorDiv(-radius, 16), maxCx = Math.floorDiv(radius, 16);
		int minCz = Math.floorDiv(-radius, 16), maxCz = Math.floorDiv(radius, 16);
		for (int cx = minCx; cx <= maxCx; cx++) for (int cz = minCz; cz <= maxCz; cz++) world.removePluginChunkTicket(cx, cz, this);
	}

	void leaveToMain(Player player) {
		String leftWorld = player.getWorld() == null ? null : player.getWorld().getName();
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry == null) { player.teleport(Bukkit.getWorlds().get(0).getSpawnLocation()); return; }
		saveWorkshopRole(player);
		restoreMain(player, entry);
		if (leftWorld != null && leftWorld.startsWith(archivePrefix)) {
			// 专利档案只是临时只读查看，清掉临时工坊快照，避免占用玩家下一次设计名额。
			dropRole(player);
			boolean anyLeft = false;
			for (Player online : Bukkit.getOnlinePlayers()) if (online.getWorld() != null && leftWorld.equals(online.getWorld().getName())) { anyLeft = true; break; }
			if (!anyLeft) worlds.unload(leftWorld, false);
		}
	}

	void saveWorkshopRole(Player player) {
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry == null || entry.mainSnapshot == null) return;
		if (player.getWorld() != null && player.getWorld().getName().startsWith(prefix)) {
			entry.workshopSnapshot = PlayerRoleService.capture(player);
			roles.save();
		}
	}

	/** 清理未通过/放弃设计的工坊世界（带 pending 标记，先卸载再删；失败下次启动续删）。 */
	private void cleanupPendingDeletes() {
		PluginState st = service.state();
		Iterator<PendingDelete> it = st.pendingDeletes.iterator();
		boolean changed = false;
		while (it.hasNext()) {
			PendingDelete d = it.next();
			try {
				if (d.archive) { it.remove(); changed = true; continue; }
				if (Bukkit.getWorld(d.worldName) != null) worlds.unload(d.worldName, true);
				boolean deleted = worlds.delete(d.worldName, prefix);
				if (!deleted) { continue; }
				Workshop w = st.workshops.get(d.workshopId);
				if (w != null && w.status == WorkshopStatus.DELETED) { w.worldName = d.worldName; w.archiveWorld = null; }
				it.remove();
				changed = true;
			} catch (RuntimeException e) { getLogger().warning("待删除维度清理失败 " + d.worldName + "：" + e.getMessage()); }
		}
		if (changed) { service.markDirty(); saveState(); }
	}

	boolean deleteWorkshop(Workshop w, boolean archive) {
		if (archive) {
			removeVerificationTickets(Bukkit.getWorld(w.worldName));
			// 档案已复制到独立的 cloudmachine_archive_<id> 世界；专利档案不删除。
			// 原工坊世界在通过验证前已卸载，删除它使旧机器不再运行，也不会作为普通存档残留。
			if (w.worldName != null && Bukkit.getWorld(w.worldName) != null) worlds.unload(w.worldName, true);
			worlds.delete(w.worldName, prefix);
			return true;
		}
		PendingDelete d = new PendingDelete();
		d.workshopId = w.id; d.owner = w.owner; d.archive = false; d.requestedAt = System.currentTimeMillis();
		d.worldName = w.worldName;
		service.state().pendingDeletes.add(d);
		saveState();
		Player online = w.owner == null ? null : Bukkit.getPlayer(w.owner);
		if (online != null) {
			RoleStateStore.Entry entry = roles.get(online.getUniqueId());
			if (entry != null) { restoreMain(online, entry); dropRole(online); }
			else if (online.getWorld() != null && online.getWorld().getName().equals(w.worldName)) online.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
		}
		if (w.worldName != null) {
			removeVerificationTickets(Bukkit.getWorld(w.worldName));
			worlds.unload(w.worldName, true);
			worlds.delete(w.worldName, prefix);
		}
		cleanupPendingDeletes();
		return true;
	}

	void onPlayerQuit(Player player) {
		// 断线只是退出工坊：保留主服与工坊两份快照；在退出事件里立即把主服角色写回玩家对象，防止服务器保存创造模式/工坊物品到主服。
		String leftWorld = player.getWorld() == null ? null : player.getWorld().getName();
		saveWorkshopRole(player);
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry != null && entry.mainSnapshot != null) restoreMain(player, entry);
		if (leftWorld != null && leftWorld.startsWith(archivePrefix)) {
			dropRole(player);
			Bukkit.getScheduler().runTask(this, () -> unloadArchiveIfEmpty(leftWorld));
		}
	}

	void unloadArchiveIfEmpty(String worldName) {
		if (worldName == null || !worldName.startsWith(archivePrefix)) return;
		for (Player online : Bukkit.getOnlinePlayers()) if (online.getWorld() != null && worldName.equals(online.getWorld().getName())) return;
		World w = Bukkit.getWorld(worldName);
		if (w != null) worlds.unload(worldName, false);
	}

	void onPlayerJoin(Player player) {
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry == null) return;
		// 断线/崩溃/重启后 Bukkit 可能从世界存档把角色加载为工坊创造角色；上线事件立即恢复主服，避免主服被盗刷。
		if (entry.mainSnapshot != null) restoreMain(player, entry);
	}

	public List<Patent> patentsOf(UUID owner) {
		List<Patent> out = new ArrayList<>();
		for (Patent p : service.state().patents.values()) if (owner == null || owner.equals(p.owner)) out.add(p);
		return out;
	}

}
