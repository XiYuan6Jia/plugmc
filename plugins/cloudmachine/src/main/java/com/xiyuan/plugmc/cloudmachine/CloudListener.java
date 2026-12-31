package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.core.VerificationSchedule;
import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.verify.WorkshopScanner;
import com.xiyuan.plugmc.roles.PlayerRoleService;
import com.xiyuan.plugmc.cloudmachine.world.EntryGuard;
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
import org.bukkit.event.EventPriority;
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
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;

import java.math.BigDecimal;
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
			if (name.equals(w.worldName)) {
				// 进行中的工坊只在当前几何的 16 个区块内受插件事件保护；旧版留存的界外残余不算工坊范围。
				if (!plugin.geometry().containsBlock(loc.getBlockX(), loc.getBlockZ())) continue;
				if (includeApproved || w.status == WorkshopStatus.DESIGNING || w.status == WorkshopStatus.VERIFYING) return w;
			} else if (w.archiveWorld != null && name.equals(w.archiveWorld)) {
				// 历史专利档案保留建立时的边界，不按当前工坊尺寸裁剪只读保护。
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
		if (plugin.isSwitchingRole(e.getPlayer())) return; // 仅本玩家正在由插件切换角色时不做封存拦截（不是全局开关）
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
	@EventHandler(priority = EventPriority.LOWEST) public void onJoin(PlayerJoinEvent e) { plugin.onPlayerJoin(e.getPlayer()); }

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
		if (plugin.isSwitchingRole(e.getPlayer())) return;
		Player p = e.getPlayer();
		Workshop w = workshopAt(p.getLocation(), true);
		if (w != null && w.status == WorkshopStatus.APPROVED && p.getGameMode() != GameMode.SPECTATOR) p.setGameMode(GameMode.SPECTATOR);
	}

	/**
	 * 入口守卫（早于其他插件的 MONITOR 处理）：
	 * 目标世界是 cloudmachine_ws_* / cloudmachine_archive_* 时，只有本插件正在为该玩家、该目标世界执行同步 apply 的 frame 才放行；
	 * 玩家当前是 MAIN、无 Entry、快照指向别世界、或 /hub back 指向旧工坊/档案 都拒绝，且不主动帮玩家换位置/清物品。
	 * Hub 的 /hub back 已在 teleport 前先 take 返回点，这里取消后该旧返回点自然被消费；不反射改 hub 数据。
	 */
	@EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
	public void onPlayerTeleportGuard(PlayerTeleportEvent e) {
		if (e.getFrom().getWorld() == null || e.getTo() == null || e.getTo().getWorld() == null) return;
		Player p = e.getPlayer();
		String targetWorld = e.getTo().getWorld().getName();
		if (plugin.entryGuard().isManagedWorld(e.getFrom().getWorld().getName())
				&& !plugin.entryGuard().isManagedWorld(targetWorld) && !plugin.isSwitchingRole(p)) {
			e.setCancelled(true);
			p.sendMessage(net.kyori.adventure.text.Component.text("请先点击这里退出工坊，恢复生存角色")
				.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/cloudmachine leave")));
			return;
		}
		EntryGuard.Decision decision = plugin.entryGuard().checkTeleport(p.getUniqueId(), targetWorld);
		if (decision != EntryGuard.Decision.DENY_UNAUTHORIZED) return;
		e.setCancelled(true);
		String fromWorld = e.getFrom().getWorld().getName();
		if (plugin.entryGuard().isArchiveWorld(targetWorld)) {
			p.sendMessage("§c不能直接进入他人的专利档案世界。查看档案请用 /cloudmachine view <专利ID>；当前位置不变。");
		} else {
			p.sendMessage("§c这个工坊入口已失效，未进行传送。请留在当前世界；需要继续设计请用 /cloudmachine continue，开始新设计用 /cloudmachine new。");
		}
		plugin.getLogger().info("拦截未授权传送：" + p.getName() + " " + fromWorld + " -> " + targetWorld);
	}

	/** 传送前（玩家仍在原世界）：离开工坊/档案世界时先保存工坊角色快照（含位置）；不改世界、不递归。 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onPlayerTeleport(PlayerTeleportEvent e) {
		if (e.getFrom().getWorld() == null || e.getTo() == null || e.getTo().getWorld() == null) return;
		plugin.onPlayerPreLeaveWorkshop(e.getPlayer(), e.getFrom().getWorld(), e.getTo().getWorld());
	}

	/** 跨世界传送（/hub、传送门、其他插件传送）成功后：离开工坊/档案世界立即恢复主服角色。 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerChangedWorld(PlayerChangedWorldEvent e) {
		plugin.onPlayerChangedWorld(e.getPlayer(), e.getFrom().getName());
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
		plugin.adoptGeometryOnLoad(w);
		WorkshopGeometry geometry = plugin.geometry();
		// 确认时把几何内的全部区块（恰好 4×4=16 个）加载，保证扫描覆盖边界内所有容器与实体。
		for (WorkshopGeometry.ChunkPos pos : geometry.chunks()) world.getChunkAt(pos.x(), pos.z());
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, geometry);
		if (scan.entitiesScanned() > 2000 || scan.containers() > 2000) { player.sendMessage("机器内实体/容器数量超过验证上限（2000）。"); return false; }
		if (scan.items().isEmpty() && scan.entities().isEmpty()) { player.sendMessage("工坊是空的，没有可验证的机器。你仍可继续编辑或放弃设计。"); return false; }
		w.chunkSide = geometry.chunkSide();
		w.status = WorkshopStatus.VERIFYING;
		w.sealedAt = System.currentTimeMillis();
		w.verificationStartMs = w.sealedAt;
		// 从提交这一刻开始计时：总时长与采样间隔都取自配置（默认 30 分钟 / 10 分钟），
		// 不把起点设为尚未到达的下一个整点，否则已运行时间会是负数。
		VerificationSchedule schedule = plugin.schedule();
		w.verificationStartClockMillis = plugin.service().state().serverClockMillis;
		w.verificationStartHour = plugin.service().state().serverHour;
		w.verifyTotalMinutes = schedule.totalMinutes();
		w.verifyIntervalMinutes = schedule.intervalMinutes();
		w.lastVerifiedHour = 0;
		w.lastSampleClockMillis = 0;
		w.verificationActive = true;
		w.approved = false;
		w.failReason = "";
		w.initialItems = new LinkedHashMap<>(scan.items());
		w.initialEntities = new LinkedHashMap<>(scan.entities());
		w.baselineContainers = scan.containers();
		w.baselineEntityCount = scan.entitiesScanned();
		w.externalInput = new LinkedHashMap<>();
		w.externalOutput = new LinkedHashMap<>();
		w.hourlySnapshots = new java.util.ArrayList<>();
		w.hourlyDeltas = new java.util.ArrayList<>();
		plugin.addVerificationTickets(world);
		plugin.service().markDirty();
		plugin.saveState();
		plugin.syncPausePolicy();
		RoleStateStore.Entry entry = plugin.roles().get(player.getUniqueId());
		if (entry != null && entry.workshopSnapshot != null) {
			entry.workshopSnapshot = PlayerRoleService.capture(player);
			entry.workshopSnapshot.gameMode = GameMode.SPECTATOR;
			plugin.roles().save();
		}
		player.setGameMode(GameMode.SPECTATOR);
		player.sendMessage("已封存并强制旁观。验证总时长 " + schedule.totalMinutes() + " 分钟，每 " + schedule.intervalMinutes() + " 分钟采集一次工坊物品总量（共 " + schedule.sampleCount() + " 次），按各间隔差值平均折算每小时速率；你可以下线，验证继续。");
		plugin.prompts().afterConfirm(player, w);
		return true;
	}

	/** 完整验证窗口结束且所有采样点齐全后核算；波动大只标记人工审核并照常上线。 */
	public void verifyHour(Workshop w) {
		if (w.status != WorkshopStatus.VERIFYING || !w.verificationActive) return;
		World world = Bukkit.getWorld(w.worldName);
		if (world == null) { w.failReason = "验证世界未加载"; return; }
		long now = System.currentTimeMillis();
		long clock = plugin.service().state().serverClockMillis;
		int totalMinutes = w.verifyTotalMinutes > 0 ? w.verifyTotalMinutes : plugin.schedule().totalMinutes();
		int intervalMinutes = w.verifyIntervalMinutes > 0 ? w.verifyIntervalMinutes : plugin.schedule().intervalMinutes();
		VerificationSchedule schedule = VerificationSchedule.of(totalMinutes, intervalMinutes);
		VerificationSchedule.Progress progress = schedule.progress(w.verificationStartClockMillis, clock,
			w.hourlySnapshots == null ? 0 : w.hourlySnapshots.size());
		if (!progress.complete()) {
			w.failReason = "验证未满 " + totalMinutes + " 分钟或采样未齐全（已有 " + progress.samplesTaken() + "/" + schedule.sampleCount() + " 次）";
			return;
		}
		VerificationManager.Report report = VerificationManager.compute(w, world, plugin.geometry(), clock, schedule,
			BigDecimal.valueOf(plugin.maxCv()));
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
		p.verifiedHours = w.hourlySnapshots.size();
		p.verifyTotalMinutes = totalMinutes;
		p.verifyIntervalMinutes = intervalMinutes;
		p.createdAt = now;
		p.fingerprint = w.fingerprint;
		p.hourlySampleCount = w.hourlySnapshots.size();
		p.hourlyDeltas = new java.util.ArrayList<>(w.hourlyDeltas == null ? java.util.List.of() : w.hourlyDeltas);
		p.intervalDeltas = new java.util.ArrayList<>(w.hourlyDeltas == null ? java.util.List.of() : w.hourlyDeltas);
		for (var e : report.inputs().entrySet()) p.inputsPerHour.put(e.getKey(), e.getValue().toString());
		for (var e : report.outputs().entrySet()) p.outputsPerHour.put(e.getKey(), e.getValue().toString());
		for (var e : report.meanPerHour().entrySet()) p.hourlyMean.put(e.getKey(), e.getValue().toPlainString());
		for (var e : report.variance().entrySet()) p.hourlyVariance.put(e.getKey(), e.getValue().toPlainString());
		for (var e : report.cv().entrySet()) p.hourlyCv.put(e.getKey(), e.getValue().toPlainString());
		for (var e : report.series().entrySet()) p.hourlySeries.put(e.getKey(), new java.util.ArrayList<>(e.getValue()));
		for (var e : report.intervalMean().entrySet()) p.intervalMean.put(e.getKey(), e.getValue().toPlainString());
		p.manualReviewRequired = report.manualReviewRequired();
		p.manualReviewReason = report.reviewReason();
		p.reviewStatus = p.manualReviewRequired ? "PENDING" : "NONE";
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
			if (p.manualReviewRequired) owner.sendMessage("§e云端机器专利已结案：" + p.id + "（已上线，待人工审核：" + p.manualReviewReason + "）。档案只读保存、不再运行；点下方按钮或 /cloudmachine calls create " + p.id);
			else owner.sendMessage("云端机器专利已结案：" + p.id + "。档案只读保存、不再运行；点下方按钮或 /cloudmachine calls create " + p.id);
		}
		if (p.manualReviewRequired) {
			plugin.getLogger().warning("待人工审核专利 " + p.id + "（" + p.name + "）：" + p.manualReviewReason + "；已上线，请管理员 /cloudmachine admin review " + p.id + " 处理");
			for (Player admin : Bukkit.getOnlinePlayers()) if (admin.hasPermission("cloudmachine.admin")) admin.sendMessage("§c[云端机器] 待人工审核专利 " + p.id + "（" + p.name + "）：" + p.manualReviewReason + "。已照常上线；请用 /cloudmachine admin review " + p.id + " 查看，并 approve/adjust/revoke。");
		}
		plugin.deleteWorkshop(w, true);
		plugin.syncPausePolicy();
	}

}
