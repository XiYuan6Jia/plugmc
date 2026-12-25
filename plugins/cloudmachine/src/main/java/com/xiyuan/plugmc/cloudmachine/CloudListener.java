package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.verify.WorkshopScanner;
import com.xiyuan.plugmc.cloudmachine.world.PlayerRoleService;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 工坊/档案世界事件保护与确认、验证结案。 */
public final class CloudListener implements Listener {
	private static final Set<String> BLOCKED_COMMANDS = Set.of("gamemode", "gm", "tp", "teleport", "give", "setblock", "fill", "clone", "summon", "kill", "data", "execute", "setworldspawn", "spawnpoint", "place", "loot", "item", "worldborder");
	private final CloudMachinePlugin plugin;

	public CloudListener(CloudMachinePlugin plugin) { this.plugin = plugin; }

	private Workshop workshopAt(Location loc, boolean includeApproved) {
		if (loc == null || loc.getWorld() == null) return null;
		String name = loc.getWorld().getName();
		for (Workshop w : plugin.service().state().workshops.values()) {
			if (name.equals(w.worldName) || (w.archiveWorld != null && name.equals(w.archiveWorld))) {
				if (includeApproved || w.status == WorkshopStatus.DESIGNING || w.status == WorkshopStatus.VERIFYING) return w;
			}
		}
		return null;
	}

	private boolean isProtected(Location loc) {
		Workshop w = workshopAt(loc, true);
		return w != null && (w.status == WorkshopStatus.VERIFYING || w.status == WorkshopStatus.APPROVED);
	}

	private boolean editable(Player p) {
		Workshop w = workshopAt(p.getLocation(), false);
		return w != null && w.status == WorkshopStatus.DESIGNING && p.getGameMode() == GameMode.CREATIVE;
	}

	private boolean cancelIfProtected(Location loc) {
		if (loc != null && loc.getWorld() != null) {
			Workshop w = workshopAt(loc, true);
			if (w != null && w.status != WorkshopStatus.DESIGNING) return true;
		}
		return false;
	}

	@EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) { if (!editable(e.getPlayer()) && workshopAt(e.getPlayer().getLocation(), false) != null) e.setCancelled(true); if (cancelIfProtected(e.getBlock().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) { if (!editable(e.getPlayer()) && workshopAt(e.getPlayer().getLocation(), false) != null) e.setCancelled(true); if (cancelIfProtected(e.getBlock().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onInteract(PlayerInteractEvent e) {
		Workshop w = workshopAt(e.getPlayer().getLocation(), true);
		if (w == null) return;
		if (w.status != WorkshopStatus.DESIGNING || e.getPlayer().getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
	}
	@EventHandler(ignoreCancelled = true) public void onInteractEntity(PlayerInteractEntityEvent e) { Workshop w = workshopAt(e.getPlayer().getLocation(), true); if (w != null && (w.status != WorkshopStatus.DESIGNING || e.getPlayer().getGameMode() != GameMode.CREATIVE)) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onInventoryClick(InventoryClickEvent e) { if (e.getWhoClicked() instanceof Player p) { Workshop w = workshopAt(p.getLocation(), true); if (w != null && w.status != WorkshopStatus.DESIGNING) e.setCancelled(true); } }
	@EventHandler(ignoreCancelled = true) public void onDrop(PlayerDropItemEvent e) { if (cancelIfProtected(e.getPlayer().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onDamage(EntityDamageEvent e) { if (e.getEntity() instanceof Player p && workshopAt(p.getLocation(), true) != null) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onDamageBy(EntityDamageByEntityEvent e) { if (e.getDamager() instanceof Player p && workshopAt(p.getLocation(), true) != null) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onExplode(EntityExplodeEvent e) { if (cancelIfProtected(e.getEntity().getLocation())) e.blockList().clear(); }
	@EventHandler(ignoreCancelled = true) public void onBlockExplode(BlockExplodeEvent e) { if (cancelIfProtected(e.getBlock().getLocation())) e.blockList().clear(); }
	@EventHandler(ignoreCancelled = true) public void onSpread(BlockSpreadEvent e) { if (cancelIfProtected(e.getBlock().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onLeavesDecay(LeavesDecayEvent e) { if (cancelIfProtected(e.getBlock().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onEntityChangeBlock(EntityChangeBlockEvent e) { if (cancelIfProtected(e.getBlock().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onHangingBreak(HangingBreakByEntityEvent e) { if (cancelIfProtected(e.getEntity().getLocation())) e.setCancelled(true); }
	@EventHandler(ignoreCancelled = true) public void onHangingPlace(HangingPlaceEvent e) { if (cancelIfProtected(e.getEntity().getLocation())) e.setCancelled(true); }

	@EventHandler
	public void onGameModeChange(PlayerGameModeChangeEvent e) {
		Player p = e.getPlayer();
		Workshop w = workshopAt(p.getLocation(), true);
		if (w == null) return;
		if (w.status == WorkshopStatus.VERIFYING && e.getNewGameMode() != GameMode.SPECTATOR) {
			e.setCancelled(true);
			Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) p.setGameMode(GameMode.SPECTATOR); });
			p.sendMessage("验证阶段只能旁观，不能影响机器。");
		}
		if (w.status == WorkshopStatus.APPROVED && e.getNewGameMode() != GameMode.SPECTATOR) e.setCancelled(true);
	}

	@EventHandler public void onQuit(PlayerQuitEvent e) { plugin.onPlayerQuit(e.getPlayer()); }
	@EventHandler public void onJoin(PlayerJoinEvent e) { plugin.onPlayerJoin(e.getPlayer()); }

	@EventHandler
	public void onCommand(PlayerCommandPreprocessEvent e) {
		Player p = e.getPlayer();
		if (!isProtected(p.getLocation())) return;
		String msg = e.getMessage().trim();
		if (!msg.startsWith("/")) return;
		String first = msg.substring(1).toLowerCase(Locale.ROOT).split(" ")[0];
		int colon = first.indexOf(':');
		if (colon >= 0) first = first.substring(colon + 1);
		if (BLOCKED_COMMANDS.contains(first)) {
			e.setCancelled(true);
			p.sendMessage("已封存的机器/专利档案不能用该命令修改或干预验证。");
		}
	}

	@EventHandler
	public void onPlayerMove(PlayerMoveEvent e) {
		Player p = e.getPlayer();
		Workshop w = workshopAt(p.getLocation(), true);
		if (w != null && w.status == WorkshopStatus.APPROVED && p.getGameMode() != GameMode.SPECTATOR) p.setGameMode(GameMode.SPECTATOR);
	}

	/** 在工坊世界首次加载时强制已确认机器的玩家旁观（用于服务器重启恢复）。 */
	@EventHandler
	public void onChunkLoad(ChunkLoadEvent e) {
		for (Player p : e.getWorld().getPlayers()) {
			Workshop w = workshopAt(p.getLocation(), true);
			if (w != null && w.status != WorkshopStatus.DESIGNING && p.getGameMode() != GameMode.SPECTATOR) p.setGameMode(GameMode.SPECTATOR);
		}
	}

	/** 确认完工：先把封存记录与初始快照原子保存，再强制旁观；此后拒绝所有改动机器的操作。 */
	public boolean confirmDesign(Player player, Workshop w) {
		if (!w.owner.equals(player.getUniqueId())) { player.sendMessage("这不是你的设计。"); return false; }
		if (w.status != WorkshopStatus.DESIGNING) { player.sendMessage("只有设计中的机器可以确认完工。"); return false; }
		World world = plugin.worlds().load(w.worldName);
		if (world == null) { player.sendMessage("工坊维度丢失。"); return false; }
		// 确认时把所有区块（工坊边界内）加载，保证扫描覆盖之前未加载区块的容器与实体。
		int minCx = Math.floorDiv(-plugin.radius(), 16), maxCx = Math.floorDiv(plugin.radius(), 16);
		int minCz = Math.floorDiv(-plugin.radius(), 16), maxCz = Math.floorDiv(plugin.radius(), 16);
		for (int cx = minCx; cx <= maxCx; cx++) for (int cz = minCz; cz <= maxCz; cz++) world.getChunkAt(cx, cz);
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, 0, 0, plugin.radius());
		if (scan.entitiesScanned() > 2000 || scan.containers() > 2000) { player.sendMessage("机器内实体/容器数量超过验证上限（2000）。"); return false; }
		if (scan.items().isEmpty() && scan.entities().isEmpty()) { player.sendMessage("工坊是空的，没有可验证的机器。你仍可继续编辑或放弃设计。"); return false; }
		w.status = WorkshopStatus.VERIFYING;
		w.sealedAt = System.currentTimeMillis();
		w.verificationStartMs = w.sealedAt;
		w.verificationStartClockMillis = plugin.service().state().serverClockMillis;
		w.lastVerifiedHour = plugin.service().state().serverHour;
		w.verificationStartHour = plugin.service().state().serverHour;
		w.verificationActive = true;
		w.approved = false;
		w.failReason = "";
		w.initialItems = new LinkedHashMap<>(scan.items());
		w.initialEntities = new LinkedHashMap<>(scan.entities());
		w.baselineContainers = scan.containers();
		w.baselineEntityCount = scan.entitiesScanned();
		w.externalInput = new LinkedHashMap<>();
		w.externalOutput = new LinkedHashMap<>();
		plugin.addVerificationTickets(world);
		plugin.service().markDirty();
		plugin.saveState();
		RoleStateStore.Entry entry = plugin.roles().get(player.getUniqueId());
		if (entry != null && entry.workshopSnapshot != null) {
			entry.workshopSnapshot = PlayerRoleService.capture(player);
			entry.workshopSnapshot.gameMode = GameMode.SPECTATOR;
			plugin.roles().save();
		}
		player.setGameMode(GameMode.SPECTATOR);
		player.sendMessage("已封存并强制旁观。验证程序在后台按服务器全局小时采样，不少于 " + plugin.minHours() + " 小时；你可以下线，验证继续。");
		return true;
	}

	/** 验证到下一个全局小时且满窗口后核算；只有全部通过才把当前结构转成独立专利档案。 */
	public void verifyHour(Workshop w) {
		if (w.status != WorkshopStatus.VERIFYING || !w.verificationActive) return;
		World world = Bukkit.getWorld(w.worldName);
		if (world == null) { w.failReason = "验证世界未加载"; return; }
		long now = System.currentTimeMillis();
		long clock = plugin.service().state().serverClockMillis;
		w.lastVerifiedHour = plugin.service().state().serverHour;
		if (clock - w.verificationStartClockMillis < plugin.minHours() * 3_600_000L) return;
		VerificationManager.Report report = VerificationManager.compute(w, world, plugin.radius(), clock, plugin.minHours());
		if (!report.ready()) { w.failReason = report.reason(); return; }
		if (report.outputs().isEmpty()) { w.failReason = "未测得净产出"; return; }
		String archiveWorld = plugin.archivePrefix() + w.id;
		plugin.worlds().unload(w.worldName, true);
		if (!plugin.worlds().copyDirectory(w.worldName, archiveWorld)) {
			plugin.worlds().load(w.worldName);
			w.failReason = "无法创建专利档案副本";
			plugin.getLogger().warning("专利结案复制档案失败 " + w.id);
			return;
		}
		Patent p = new Patent();
		p.id = plugin.service().nextId("patent_");
		p.owner = w.owner;
		p.workshopId = w.id;
		p.sourceWorkshopId = w.id;
		p.name = w.name;
		p.environment = w.environment;
		p.archiveWorld = archiveWorld;
		p.verifiedHours = Math.max(1L, (clock - w.verificationStartClockMillis) / 3_600_000L);
		p.createdAt = now;
		p.fingerprint = w.fingerprint;
		for (var e : report.inputs().entrySet()) p.inputsPerHour.put(e.getKey(), e.getValue().toString());
		for (var e : report.outputs().entrySet()) p.outputsPerHour.put(e.getKey(), e.getValue().toString());
		w.status = WorkshopStatus.APPROVED;
		w.approved = true;
		w.verificationActive = false;
		w.archiveWorld = archiveWorld;
		w.failReason = "";
		w.verifiedAtMs = now;
		plugin.service().state().patents.put(p.id, p);
		plugin.service().markDirty();
		plugin.saveState();
		Player owner = w.owner == null ? null : Bukkit.getPlayer(w.owner);
		if (owner != null) {
			if (owner.getWorld() != null && owner.getWorld().getName().equals(w.worldName)) plugin.leaveToMain(owner);
			owner.sendMessage("云端机器专利已结案：" + p.id + "。档案只读保存、不再运行；调用请 /cloudmachine calls create " + p.id);
		}
		// 结案后旧的工坊角色快照失效：玩家下次进入新建设计时会丢弃旧快照并重新保存主服状态。
		plugin.deleteWorkshop(w, true);
	}
}
