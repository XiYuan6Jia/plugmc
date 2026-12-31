package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.WorkshopConfig;
import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
import com.xiyuan.plugmc.cloudmachine.core.VerificationSchedule;
import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.verify.WorkshopScanner;
import com.xiyuan.plugmc.cloudmachine.world.EntryGuard;
import com.xiyuan.plugmc.roles.PlayerRoleService;
import com.xiyuan.plugmc.cloudmachine.world.WorkshopDeletionPolicy;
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
	private CloudCommand commands;
	private CloudPrompts prompts;
	private BukkitTask clockTask;
	private long lastClockWall;
	private long lastPeriodicSave;
	private com.xiyuan.plugmc.roles.ProfileGroups groups;
	private final org.bukkit.NamespacedKey pending = new org.bukkit.NamespacedKey("cloudmachine", "pending_role");
	private String prefix = "cloudmachine_ws_";
	private String archivePrefix = "cloudmachine_archive_";
	private WorkshopGeometry geometry = WorkshopGeometry.defaults();
	/** 逐玩家的同步角色切换授权与代次：只有正在 apply 的玩家/目标世界被放行，其他玩家与后续传送一律拦截。 */
	private EntryGuard entryGuard;
	private int floorY = 64;
	private VerificationSchedule schedule = VerificationSchedule.defaults();
	private double maxCv = 0.35;
	/** 当前是否允许 Paper 空服自动暂停；null 表示尚未向服务器登记。 */
	private Boolean pausingAllowed;

	@Override public void onEnable() {
		try {
			saveDefaultConfig();
			prefix = getConfig().getString("workshop.world-prefix", prefix);
			archivePrefix = getConfig().getString("workshop.archive-prefix", archivePrefix);
			entryGuard = new EntryGuard(prefix, archivePrefix);
			// 先读排程再迁移几何：两者都会把 config-version 写到当前版本，若几何先改写会把旧版排程误判为已是新版而跳过迁移。
			schedule = loadSchedule();
			geometry = loadGeometry();
			floorY = getConfig().getInt("workshop.flat.floor-y", floorY);
			maxCv = Math.max(0.0, getConfig().getDouble("verify.max-cv", maxCv));
			this.store = new CloudStore(this);
			this.service = new CloudService(store, store.load());
			this.roles = new RoleStateStore(this);
			this.roles.load();
			groups = new com.xiyuan.plugmc.roles.ProfileGroups(this, prefix, archivePrefix);
			groups.install();
			this.worlds = new WorkshopWorlds(this, geometry, floorY);
			this.gui = new CloudGui(this, service);
			this.listener = new CloudListener(this);
			this.commands = new CloudCommand(this, service, gui);
			this.prompts = new CloudPrompts(this, (player, workshopId) -> commands.abandonConfirmed(player, workshopId));
			getServer().getPluginManager().registerEvents(this.listener, this);
			getServer().getPluginManager().registerEvents(gui, this);
			PluginCommand command = getCommand("cloudmachine");
			if (command != null) { command.setExecutor(commands); command.setTabCompleter(commands); }
			CloudMenuService menu = new CloudMenuService() {
				@Override public void openMain(Player p) { gui.openMain(p); }
			};
			getServer().getServicesManager().register(CloudMenuService.class, menu, this, ServicePriority.Normal);
			cleanupPendingDeletes();
			lastClockWall = System.currentTimeMillis();
			lastPeriodicSave = service.state().serverClockMillis;
			// 启动恢复：先统一收敛进行中/验证中工坊的几何口径，再重载仍有效的验证世界（只按服务器时钟续测）。
			for (Workshop w : service.state().workshops.values()) {
				if (w.status == WorkshopStatus.DESIGNING || w.status == WorkshopStatus.VERIFYING) adoptGeometryOnLoad(w);
				// 启动诊断：Paper 26.3 的工坊维度在 <level>/dimensions/minecraft/<world>，
				// 不再位于旧 world-container 直接子目录；明确记录找到的存档目录，避免重启后静默丢机器。
				if ((w.status == WorkshopStatus.DESIGNING || w.status == WorkshopStatus.VERIFYING) && w.worldName != null) {
					var dir = worlds.folders().existing(w.worldName);
					if (dir.isPresent()) getLogger().info("工坊 " + w.id + " 存档目录：" + dir.get());
					else getLogger().warning("工坊 " + w.id + " 的存档目录不存在：" + worlds.folders().targetDir(w.worldName));
				}
				try {
					if (w.status == WorkshopStatus.VERIFYING && w.verificationActive) {
						World wd = worlds.load(w.worldName);
						if (wd == null) { w.failReason = "启动时验证世界缺失"; getLogger().warning("验证世界缺失：" + w.worldName); }
						else if (!schedule.matches(w.verifyTotalMinutes, w.verifyIntervalMinutes)) {
							// 采样排程升级（旧：3 小时每整点 / 60 分钟每 20 分钟；新：默认 30 分钟每 10 分钟）后不能沿用旧基线；
							// 保留记录/建筑/世界，自动在当前服务器时钟重新采集基线并提交，无需玩家在线确认。
							resubmitVerification(w, wd, "验证排程升级为总 " + schedule.totalMinutes() + " 分钟、每 " + schedule.intervalMinutes() + " 分钟采样一次");
						} else if (wd.getName().startsWith(prefix)) addVerificationTickets(wd);
					}
				} catch (RuntimeException ex) { getLogger().warning("恢复验证世界失败 " + w.worldName + "：" + ex.getMessage()); }
			}
			saveState();
			syncPausePolicy();
			clockTask = getServer().getScheduler().runTaskTimer(this, this::tickClock, 20L, 20L);
			getLogger().info("云端机器 已启用（工坊世界前缀 " + prefix + "，验证 " + schedule.totalMinutes() + " 分钟、每 " + schedule.intervalMinutes() + " 分钟采样一次，共 " + schedule.sampleCount() + " 次）");
		} catch (RuntimeException e) {
			getLogger().severe("云端机器启动失败：" + e.getMessage());
			throw e;
		}
	}

	/** 读取验证排程配置；旧 verify.min-hours 与 config-version&lt;4 的旧默认 60/20 自动迁移为 30 分钟 / 10 分钟并写回。 */
	private VerificationSchedule loadSchedule() {
		// 必须用 contains(key, true) 只看磁盘配置（ignoreDefault=true 才会忽略 saveDefaultConfig 合并进来的内置默认值），
		// 否则旧 config.yml 会被误判为已经写了新键，永远不触发迁移写回。
		Object total = getConfig().contains(WorkshopConfig.VERIFY_TOTAL_KEY, true) ? getConfig().get(WorkshopConfig.VERIFY_TOTAL_KEY) : null;
		Object interval = getConfig().contains(WorkshopConfig.VERIFY_INTERVAL_KEY, true) ? getConfig().get(WorkshopConfig.VERIFY_INTERVAL_KEY) : null;
		Object legacy = getConfig().contains(WorkshopConfig.LEGACY_MIN_HOURS_KEY, true) ? getConfig().get(WorkshopConfig.LEGACY_MIN_HOURS_KEY) : null;
		Object version = getConfig().contains("config-version", true) ? getConfig().get("config-version") : null;
		WorkshopConfig.ScheduleResolution resolution = WorkshopConfig.resolveSchedule(total, interval, legacy, version);
		if (resolution.warning() != null) getLogger().warning(resolution.warning());
		if (resolution.notice() != null) getLogger().info(resolution.notice());
		if (resolution.rewriteConfig()) {
			getConfig().set(WorkshopConfig.VERIFY_TOTAL_KEY, resolution.schedule().totalMinutes());
			getConfig().set(WorkshopConfig.VERIFY_INTERVAL_KEY, resolution.schedule().intervalMinutes());
			getConfig().set(WorkshopConfig.LEGACY_MIN_HOURS_KEY, null);
			if (!getConfig().contains("verify.max-cv")) getConfig().set("verify.max-cv", maxCv);
			getConfig().set("config-version", WorkshopConfig.CONFIG_VERSION);
			saveConfig();
			if (resolution.legacyIgnored()) getLogger().info("旧配置 verify.min-hours=" + legacy + " 已迁移为验证总 " + resolution.schedule().totalMinutes() + " 分钟、每 " + resolution.schedule().intervalMinutes() + " 分钟采样");
		} else if (resolution.upgradeVersion()) {
			// 已是 30/10 或运维显式自定义（非旧默认 60/20）：不动排程值，只升版本，保证下次启动不再重复检查。
			getConfig().set("config-version", WorkshopConfig.CONFIG_VERSION);
			saveConfig();
		}
		return resolution.schedule();
	}

	/**
	 * 读取工坊几何：只认 workshop.flat.chunk-side（每边区块数）。
	 * 旧 config.yml 只有 workshop.flat.size（旧半径语义），无论其值大小都不会当成新边长；
	 * 统一迁移写回 chunk-side=4 并移除旧键，避免旧 128 继续制造 256 格边界。
	 */
	private WorkshopGeometry loadGeometry() {
		boolean has = getConfig().contains(WorkshopConfig.CHUNK_SIDE_KEY, true);
		Object raw = has ? getConfig().get(WorkshopConfig.CHUNK_SIDE_KEY) : null;
		Object legacy = getConfig().contains(WorkshopConfig.LEGACY_SIZE_KEY, true) ? getConfig().get(WorkshopConfig.LEGACY_SIZE_KEY) : null;
		WorkshopConfig.Resolution resolution = WorkshopConfig.resolve(has, raw, legacy);
		if (resolution.warning() != null) getLogger().warning(resolution.warning());
		if (resolution.rewriteConfig()) {
			getConfig().set(WorkshopConfig.CHUNK_SIDE_KEY, resolution.chunkSide());
			getConfig().set(WorkshopConfig.LEGACY_SIZE_KEY, null);
			getConfig().set("config-version", WorkshopConfig.CONFIG_VERSION);
			saveConfig();
			if (resolution.legacyIgnored()) getLogger().info("旧配置 workshop.flat.size=" + legacy + " 是旧半径语义，已忽略并迁移为 workshop.flat.chunk-side=" + resolution.chunkSide() + "（每边区块数）");
		} else if (legacy != null) {
			// 新键已存在时旧键不再读取；清掉残留旧键避免运维误解。
			getConfig().set(WorkshopConfig.LEGACY_SIZE_KEY, null);
			saveConfig();
		}
		return WorkshopGeometry.ofChunkSide(resolution.chunkSide());
	}

	/**
	 * 加载/继续已有工坊时统一套用当前几何。旧版本 Workshop 没有 chunkSide，或与当前配置不同：
	 * 设计中的直接约束到新边界；验证中的旧基线按旧边界采集，不能和 16 区块最终扫描混算，
	 * 因此退回设计状态等待玩家重新 confirm（保留 Workshop 记录、世界与界外存档，不删除建筑）。
	 */
	boolean adoptGeometryOnLoad(Workshop w) {
		if (w == null) return false;
		if (w.status != WorkshopStatus.DESIGNING && w.status != WorkshopStatus.VERIFYING) return false;
		if (w.chunkSide == geometry.chunkSide()) return false;
		int previous = w.chunkSide;
		if (w.status == WorkshopStatus.VERIFYING) {
			w.status = WorkshopStatus.DESIGNING;
			w.verificationActive = false;
			w.sealedAt = 0;
			w.verificationStartMs = 0;
			w.verificationStartClockMillis = 0;
			w.lastVerifiedHour = -1;
			w.initialItems = new LinkedHashMap<>();
			w.initialEntities = new LinkedHashMap<>();
			w.externalInput = new LinkedHashMap<>();
			w.externalOutput = new LinkedHashMap<>();
			w.baselineContainers = 0;
			w.baselineEntityCount = 0;
			w.measuredNet = new LinkedHashMap<>();
			w.measuredMillis = 0;
			w.hourlySnapshots = new ArrayList<>();
			w.hourlyDeltas = new ArrayList<>();
			w.failReason = "工坊尺寸已升级为 " + geometry.chunkSide() + "×" + geometry.chunkSide() + " 区块，旧验证基线作废；请检查后重新 confirm。";
			Player owner = w.owner == null ? null : Bukkit.getPlayer(w.owner);
			if (owner != null) owner.sendMessage("§e工坊尺寸已升级，原验证基线已作废，设计已退回可编辑状态；请检查后重新确认。旧边界外的存档不会被删除。");
		}
		w.chunkSide = geometry.chunkSide();
		service.markDirty();
		getLogger().info("工坊 " + w.id + " 几何从旧版 chunkSide=" + previous + " 收敛为 " + geometry + "；记录与旧外围存档保留");
		return true;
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
	CloudCommand commands() { return commands; }
	CloudPrompts prompts() { return prompts; }
	WorkshopGeometry geometry() { return geometry; }
	VerificationSchedule schedule() { return schedule; }
	double maxCv() { return maxCv; }
	String worldPrefix() { return prefix; }
	String archivePrefix() { return archivePrefix; }
	CloudStore store() { return store; }
	EntryGuard entryGuard() { return entryGuard; }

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
			saveState();
		}
		// 验证采样不走全局整点：每个工坊从自己的提交时刻起，按各自记录（默认 30/10）每 10 分钟到点采一次，30 分钟满窗结案。
		tickVerifications(st);
		if (st.serverClockMillis - lastPeriodicSave >= 30_000L) { lastPeriodicSave = st.serverClockMillis; saveState(); }
	}

	void saveIfDirty() { if (service.takeDirty()) saveState(); }

	/**
	 * 从提交时刻起按排程采样：默认第 10/20/30 分钟各一次，满 30 分钟且 3 个样本齐全才尝试结案。
	 * 每次到点只采一次，不补采、不跳采；服务器空服时由 syncPausePolicy 阻止 Paper 自动暂停。
	 */
	void tickVerifications(PluginState st) {
		for (Workshop w : new ArrayList<>(st.workshops.values())) {
			if (w.status != WorkshopStatus.VERIFYING || !w.verificationActive) continue;
			VerificationSchedule s;
			try { s = VerificationSchedule.of(validTotal(w), validInterval(w)); }
			catch (IllegalArgumentException ex) {
				// 磁盘上被手工改坏的排程不能让 tick 每 20 tick 抛异常：按当前配置排程重新提交一次。
				getLogger().warning("工坊 " + w.id + " 记录的验证排程无效（" + validTotal(w) + "/" + validInterval(w) + "）：" + ex.getMessage() + "，按当前配置 " + schedule.totalMinutes() + "/" + schedule.intervalMinutes() + " 重新提交");
				World invalidWorld = Bukkit.getWorld(w.worldName);
				if (invalidWorld == null) { w.failReason = "验证世界未加载"; continue; }
				resubmitVerification(w, invalidWorld, "验证排程配置无效");
				continue;
			}
			if (w.hourlySnapshots == null) w.hourlySnapshots = new ArrayList<>();
			VerificationSchedule.Progress p = s.progress(w.verificationStartClockMillis, st.serverClockMillis, w.hourlySnapshots.size());
			if (p.sampleDue()) {
				sampleVerification(w);
				if (w.status != WorkshopStatus.VERIFYING) continue;
				p = s.progress(w.verificationStartClockMillis, st.serverClockMillis, w.hourlySnapshots.size());
			}
			if (p.complete()) {
				try { listener.verifyHour(w); } catch (RuntimeException ex) { getLogger().warning("验证核算异常 " + w.id + "：" + ex.getMessage()); }
			}
		}
		syncPausePolicy();
	}
	private int validTotal(Workshop w) { return w.verifyTotalMinutes > 0 ? w.verifyTotalMinutes : schedule.totalMinutes(); }
	private int validInterval(Workshop w) { return w.verifyIntervalMinutes > 0 ? w.verifyIntervalMinutes : schedule.intervalMinutes(); }
	/** 取当前应采采样点的完整物品总量快照；失败只记原因，下个 tick 重试当前点。 */
	private void sampleVerification(Workshop w) {
		World world = Bukkit.getWorld(w.worldName);
		if (world == null) { w.failReason = "验证世界未加载"; return; }
		try {
			VerificationSchedule s = VerificationSchedule.of(validTotal(w), validInterval(w));
			Map<String, Long> sample = VerificationManager.takeHourlySnapshot(world, geometry);
			if (w.hourlySnapshots == null) w.hourlySnapshots = new ArrayList<>();
			if (w.hourlySnapshots.size() >= s.sampleCount()) return;
			w.hourlySnapshots.add(sample);
			w.lastVerifiedHour = w.hourlySnapshots.size();
			w.lastSampleClockMillis = service.state().serverClockMillis;
			w.failReason = "";
			service.markDirty();
			int interval = validInterval(w);
			getLogger().info("验证采样 " + w.id + " 第 " + w.hourlySnapshots.size() + "/" + s.sampleCount() + " 次（提交后 " + Math.round((w.lastSampleClockMillis - w.verificationStartClockMillis) / 60000.0) + " 分钟，计划每 " + interval + " 分钟，总 " + s.totalMinutes() + " 分钟）");
		} catch (RuntimeException ex) {
			w.failReason = "定时采样失败：" + ex.getMessage();
			getLogger().warning("验证定时采样异常 " + w.id + "：" + ex.getMessage());
		}
	}
	/**
	 * 让验证可以按真实时间推进：有 VERIFYING/verificationActive 的工坊时向 Paper 登记不允许空服暂停；
	 * 全部结案/无验证时恢复允许暂停。只在状态变化时调用，避免每 tick 打服务器配置。
	 */
	void syncPausePolicy() {
		boolean hasActive = false;
		for (Workshop w : service.state().workshops.values()) {
			if (w.status == WorkshopStatus.VERIFYING && w.verificationActive) { hasActive = true; break; }
		}
		boolean allow = !hasActive;
		if (pausingAllowed != null && pausingAllowed == allow) return;
		try {
			getServer().allowPausing(this, allow);
			pausingAllowed = allow;
			getLogger().info(allow ? "当前无验证中的工坊，恢复允许 Paper 空服自动暂停" : "存在验证中的工坊：已向 Paper 登记验证期间不允许空服自动暂停");
		} catch (RuntimeException ex) {
			pausingAllowed = allow; // 记下本次尝试，避免每 tick 重复刷警告
			getLogger().warning("同步 Paper 空服暂停策略失败：" + ex.getMessage());
		}
	}
	/**
	 * 排程升级/重新提交：保留设计记录、世界和建筑，按当前服务器时钟重新采集初始基线，清空旧样本并立即进入新排程。
	 * 只允许由启动恢复或工坊所有人确认提交时调用，不采信玩家传入的时间。
	 */
	void resubmitVerification(Workshop w, World world, String reason) {
		if (w == null || world == null) return;
		WorkshopScanner.Scan scan = WorkshopScanner.scan(world, geometry);
		w.status = WorkshopStatus.VERIFYING;
		w.verificationActive = true;
		w.approved = false;
		w.initialItems = new LinkedHashMap<>(scan.items());
		w.initialEntities = new LinkedHashMap<>(scan.entities());
		w.baselineContainers = scan.containers();
		w.baselineEntityCount = scan.entitiesScanned();
		w.externalInput = new LinkedHashMap<>();
		w.externalOutput = new LinkedHashMap<>();
		w.hourlySnapshots = new ArrayList<>();
		w.hourlyDeltas = new ArrayList<>();
		w.measuredNet = new LinkedHashMap<>();
		w.measuredMillis = 0;
		w.verifiedAtMs = 0;
		w.failReason = "";
		w.sealedAt = System.currentTimeMillis();
		w.verificationStartMs = w.sealedAt;
		w.verificationStartClockMillis = service.state().serverClockMillis;
		w.verificationStartHour = service.state().serverHour;
		w.lastVerifiedHour = 0;
		w.lastSampleClockMillis = 0;
		w.verifyTotalMinutes = schedule.totalMinutes();
		w.verifyIntervalMinutes = schedule.intervalMinutes();
		addVerificationTickets(world);
		service.markDirty();
		getLogger().info("工坊 " + w.id + " 自动重新提交验证（" + reason + "）：基线 " + w.initialItems + "，从服务器时钟 " + w.verificationStartClockMillis + " 起算，总 " + schedule.totalMinutes() + " 分钟 / 每 " + schedule.intervalMinutes() + " 分钟采样");
		Player owner = w.owner == null ? null : Bukkit.getPlayer(w.owner);
		if (owner != null) owner.sendMessage("§e" + reason + "；已自动重新提交验证，保留你的机器与建筑，重新计时 " + schedule.totalMinutes() + " 分钟（每 " + schedule.intervalMinutes() + " 分钟采样一次）。");
	}

	void unloadWorkshop(String worldName) {
		if (worldName != null && Bukkit.getWorld(worldName) != null) worlds.unload(worldName, true);
	}

	/** 保存主服快照，切到独立工坊创造角色；如果仍是同一工坊，直接恢复其工坊快照。 */
	boolean enterWorkshop(Player player, Workshop w) {
		World world = worlds.load(w.worldName);
		if (world == null) { player.sendMessage("工坊维度不存在：" + w.id); return false; }
		adoptGeometryOnLoad(w);
		RoleStateStore.Entry existing = roles.get(player.getUniqueId());
		String currentWorld = player.getWorld() == null ? "" : player.getWorld().getName();
		boolean currentlyInWorkshop = currentWorld.startsWith(prefix);
		if (currentWorld.startsWith(archivePrefix)) { player.sendMessage("你正在查看专利档案，请先返回主服再进行设计。"); return false; }
		if (currentlyInWorkshop) {
			// 已在工坊世界内重复 continue：幂等，不把工坊角色误当主服快照保存。
			if (existing != null && existing.mainSnapshot != null && w.worldName.equals(currentWorld)) {
				player.setGameMode(GameMode.CREATIVE);
				player.sendMessage("你已在工坊 " + w.id + " 中。");
				return true;
			}
			player.sendMessage("你当前在其他工坊世界内，请先 /cloudmachine leave 返回主服。");
			return false;
		}
		if (existing == null || existing.mainSnapshot == null) {
			PlayerRoleService.Snapshot main = PlayerRoleService.capture(player);
			PlayerRoleService.Snapshot ws = existing != null && existing.workshopSnapshot != null && w.worldName.equals(existing.workshopSnapshot.worldName)
				? existing.workshopSnapshot : PlayerRoleService.fresh(worlds.spawn(world));
		existing = new RoleStateStore.Entry(main, ws);
		roles.put(player.getUniqueId(), existing);
		roles.save();
		RoleStateStore.Entry fresh = existing;
		if (!switchToWorkshop(player, EntryGuard.SwitchKind.ENTER_DESIGN, world, () -> PlayerRoleService.apply(player, fresh.workshopSnapshot, world))) {
			player.sendMessage("工坊入口校验未通过，未传送。请返回主服后重试。");
			return false;
		}
		player.sendMessage("已进入云端工坊 " + w.id + "（独立创造角色，主服状态已保存）");
			return true;
		}
		// 玩家当前在主服角色（包括 /hub 跨世界恢复后的状态）：只刷新权威 mainSnapshot。
		// 同一设计的 workshopSnapshot 原样保留，continue 仍回到同一进度；只有全新工坊才重置工坊角色快照。
		existing.mainSnapshot = PlayerRoleService.capture(player);
		if (existing.workshopSnapshot == null || !w.worldName.equals(existing.workshopSnapshot.worldName)) {
			existing.workshopSnapshot = PlayerRoleService.fresh(worlds.spawn(world));
		}
		roles.save();
		RoleStateStore.Entry target = existing;
		if (!switchToWorkshop(player, EntryGuard.SwitchKind.ENTER_DESIGN, world, () -> PlayerRoleService.apply(player, target.workshopSnapshot, world))) {
			player.sendMessage("工坊入口校验未通过，未传送。请返回主服后重试。");
			return false;
		}
		player.setGameMode(GameMode.CREATIVE);
		player.sendMessage("已继续设计 " + w.id);
		return true;
	}

	/**
	 * 角色切换（apply 会 teleport 触发 PlayerTeleportEvent/PlayerChangedWorldEvent）：
	 * 守卫是逐玩家的 frame：只给这一名玩家、这一个目标世界在本段同步 apply 内放行；
	 * 不会因为别的玩家/别的世界正在切换而误放行，退出 finally 即失效（/hub back 随后一律拒绝）。
	 */
	boolean switchToWorkshop(Player player, EntryGuard.SwitchKind kind, World world, Runnable action) {
		if (player == null || world == null) return false;
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		String snapshotWorld = entry == null || entry.workshopSnapshot == null ? null : entry.workshopSnapshot.worldName;
		EntryGuard.Frame frame = entryGuard.beginWorkshopSwitch(player.getUniqueId(), kind, world.getName(), snapshotWorld);
		if (frame == null) return false;
		return transfer(player, world, "workshop", action, frame);
	}

	boolean switchToArchive(Player player, World world, Runnable action) {
		if (player == null || world == null) return false;
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		String snapshotWorld = entry == null || entry.archiveSnapshot == null ? null : entry.archiveSnapshot.worldName;
		EntryGuard.Frame frame = entryGuard.beginArchiveSwitch(player.getUniqueId(), world.getName(), snapshotWorld);
		if (frame == null) return false;
		return transfer(player, world, "archive", action, frame);
	}

	private boolean transfer(Player player, World target, String type, Runnable action, EntryGuard.Frame frame) {
		try {
			if (!groups.matches(target, type) || !groups.matches(player.getWorld(), "default")
					|| !player.getItemOnCursor().isEmpty() || player.isInsideVehicle() || player.isDead()
					|| player.getPersistentDataContainer().has(pending)) {
				player.sendMessage("请先回到生存区域、收起光标物品并确认多世界分组正常");
				return false;
			}
			player.getPersistentDataContainer().set(pending, org.bukkit.persistence.PersistentDataType.STRING, type);
			player.saveData();
			action.run();
			player.saveData();
			return true;
		} catch (RuntimeException ex) {
			getLogger().warning("角色切换中止 " + ex.getMessage());
			if (!target.equals(player.getWorld())) finishTransfer(player);
			else player.kick(net.kyori.adventure.text.Component.text("角色恢复保护，请重新连接"));
			return false;
		} finally { entryGuard.endSwitch(frame); }
	}

	private void finishTransfer(Player player) {
		player.getPersistentDataContainer().remove(pending);
		player.saveData();
	}

	/** 只对正在切换的这个玩家成立；其他玩家的开关/恢复不会影响本玩家的保护或延迟恢复。 */
	boolean isSwitchingRole(Player player) { return player != null && entryGuard.isSwitching(player.getUniqueId()); }

	/**
	 * 恢复目标必须是未受管的主服世界。正常主服记录原样使用；若旧版本污染把主服快照记在
	 * 工坊/档案世界，不能借恢复再次进入受管世界，改为第一个非受管世界（而不是丢弃玩家快照）。
	 */
	private World restoreTargetWorld(Player player, String recordedWorldName) {
		World recorded = recordedWorldName == null ? null : Bukkit.getWorld(recordedWorldName);
		if (recorded == null) return nonManagedFallback();
		if (!entryGuard.isManagedWorld(recorded.getName())) return recorded;
		World fallback = nonManagedFallback();
		getLogger().warning("主服恢复目标 " + recorded.getName() + " 是受管世界，改用 " + fallback.getName() + " 恢复角色 " + player.getName());
		return fallback;
	}

	private World nonManagedFallback() {
		for (World candidate : Bukkit.getWorlds()) {
			if (candidate != null && !entryGuard.isManagedWorld(candidate.getName())) return candidate;
		}
		return Bukkit.getWorlds().get(0);
	}

	void restoreMain(Player player, RoleStateStore.Entry entry) {
		if (player == null || entry == null || isSwitchingRole(player)) return;
		PlayerRoleService.Snapshot main = entry.mainSnapshot;
		if (main == null) { roles.remove(player.getUniqueId()); roles.save(); return; }
		World world = restoreTargetWorld(player, main.worldName);
		EntryGuard.Frame frame = entryGuard.beginRestoreSwitch(player.getUniqueId(), EntryGuard.SwitchKind.RESTORE_MAIN, world.getName());
		if (frame == null) {
			getLogger().warning("拒绝把 " + player.getName() + " 恢复到受管工坊/档案世界 " + world.getName());
			player.sendMessage("§c无法恢复主服角色：记录的目标世界属于云端工坊/档案，未传送。请联系管理员处理角色记录。");
			return;
		}
		try {
			PlayerRoleService.apply(player, main, world);
			finishTransfer(player);
			// 保留 Entry（和 workshopSnapshot），这样断线/退出后再 continue 仍能回到同一台设计。
			// 同时刷新主服快照为恢复后的实际状态，玩家在主服继续活动后下一次进入工坊会保存最新主服状态。
			entry.mainSnapshot = PlayerRoleService.capture(player);
			roles.save();
			player.sendMessage("已退出工坊，主服角色状态已恢复");
			if (prompts != null) prompts.afterLeave(player);
		} finally {
			entryGuard.endSwitch(frame);
		}
	}

	/** 从档案只读查看返回主服：使用独立档案返回快照，绝不覆盖或删除玩家的工坊角色 Entry。 */
	void restoreFromArchive(Player player, RoleStateStore.Entry entry) {
		if (player == null || entry == null || isSwitchingRole(player)) return;
		PlayerRoleService.Snapshot back = entry.archiveMainSnapshot != null ? entry.archiveMainSnapshot : entry.mainSnapshot;
		if (back == null) return;
		World world = restoreTargetWorld(player, back.worldName);
		EntryGuard.Frame frame = entryGuard.beginRestoreSwitch(player.getUniqueId(), EntryGuard.SwitchKind.RESTORE_ARCHIVE, world.getName());
		if (frame == null) {
			getLogger().warning("拒绝把 " + player.getName() + " 从档案恢复到受管工坊/档案世界 " + world.getName());
			player.sendMessage("§c无法恢复主服角色：记录的目标世界属于云端工坊/档案，未传送。请联系管理员处理角色记录。");
			return;
		}
		try {
			PlayerRoleService.apply(player, back, world);
			finishTransfer(player);
			// 回到主服后，把档案返回快照刷新为玩家当前主服状态；若已经没有工坊快照（纯旁观者），直接清理临时 Entry。
			if (entry.workshopSnapshot == null) {
				roles.remove(player.getUniqueId());
			} else {
				entry.mainSnapshot = PlayerRoleService.capture(player);
				entry.archiveMainSnapshot = null;
				entry.archiveSnapshot = null;
			}
			roles.save();
			player.sendMessage("已退出专利档案，主服角色状态已恢复");
			if (prompts != null) prompts.afterLeave(player);
		} finally {
			entryGuard.endSwitch(frame);
		}
	}

	/**
	 * 传送事件触发时玩家仍在原世界：在离开工坊/档案世界之前先记录工坊角色快照（含位置），
	 * 这样被 /hub 等外部传送带走后，continue 仍能回到同一设计；真正的恢复在 PlayerChangedWorldEvent。
	 */
	void onPlayerPreLeaveWorkshop(Player player, World from, World to) {
		if (player == null || from == null || to == null || isSwitchingRole(player)) return;
		String fromName = from.getName(), toName = to.getName();
		boolean fromWorkshop = fromName.startsWith(prefix), fromArchive = fromName.startsWith(archivePrefix);
		if (!fromWorkshop && !fromArchive) return;
		if (toName.startsWith(prefix) || toName.startsWith(archivePrefix)) return;
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry == null) return;
		if (fromWorkshop && entry.mainSnapshot != null && (entry.workshopSnapshot == null || entry.workshopSnapshot.worldName == null || fromName.equals(entry.workshopSnapshot.worldName))) {
			PlayerRoleService.Snapshot ws = PlayerRoleService.capture(player);
			ws.worldName = fromName;
			entry.workshopSnapshot = ws;
			roles.save();
		}
	}

	/** 跨世界传送（/hub、传送门等）离开插件维度后，在落地的那一 tick 立即恢复主服角色，不依赖 /cloudmachine leave。 */
	void onPlayerChangedWorld(Player player, String fromName) {
		if (player == null || fromName == null) return;
		UUID playerId = player.getUniqueId();
		if (entryGuard.isSwitching(playerId)) return; // 插件自身进入/恢复的同步切换：由 switchToWorkshop/restoreMain 处理
		boolean fromWorkshop = fromName.startsWith(prefix), fromArchive = fromName.startsWith(archivePrefix);
		if (!fromWorkshop && !fromArchive) return;
		String toName = player.getWorld() == null ? "" : player.getWorld().getName();
		if (toName.startsWith(prefix) || toName.startsWith(archivePrefix)) return;
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry == null) return;
		if (fromWorkshop && entry.mainSnapshot == null) return;
		if (fromArchive && entry.archiveMainSnapshot == null && entry.mainSnapshot == null) return;
		// 不在事件回调里同步传送递归：延迟到下一 tick 并核对玩家自己的代次/最新世界/Entry 仍一致。
		// 代次逐玩家独立：别的玩家 switchRole/restoreMain 不会让本玩家的离开恢复被漏掉。
		long generation = entryGuard.generation(playerId);
		Bukkit.getScheduler().runTask(this, () -> {
			Player online = Bukkit.getPlayer(playerId);
			if (online == null || !online.isOnline()) return;
			if (entryGuard.isSwitching(playerId) || generation != entryGuard.generation(playerId)) return;
			if (roles.get(playerId) != entry) return;
			World current = online.getWorld();
			if (current == null) return;
			String currentName = current.getName();
			if (currentName.startsWith(prefix) || currentName.startsWith(archivePrefix)) return;
			if (fromArchive) {
				restoreFromArchive(online, entry);
				unloadArchiveIfEmpty(fromName);
			} else {
				restoreMain(online, entry);
			}
		});
	}

	void dropRole(Player player) {
		roles.remove(player.getUniqueId());
		roles.save();
	}

	/** 加载验证世界周围的插件区块票据，保证玩家下线后机器仍被服务器 tick；注销时移除。 */
	void addVerificationTickets(World world) {
		if (world == null) return;
		for (WorkshopGeometry.ChunkPos pos : geometry.chunks()) world.addPluginChunkTicket(pos.x(), pos.z(), this);
	}

	void removeVerificationTickets(World world) {
		if (world == null) return;
		for (WorkshopGeometry.ChunkPos pos : geometry.chunks()) world.removePluginChunkTicket(pos.x(), pos.z(), this);
	}

	void leaveToMain(Player player) {
		String leftWorld = player.getWorld() == null ? null : player.getWorld().getName();
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (leftWorld != null && leftWorld.startsWith(archivePrefix)) {
			if (entry != null) restoreFromArchive(player, entry);
			else player.sendMessage("没有找到档案返回角色，请重新登录。");
			return;
		}
		if (leftWorld == null || !leftWorld.startsWith(prefix)) {
			player.sendMessage("当前不在工坊，无需恢复");
			return;
		}
		if (entry == null || entry.mainSnapshot == null) {
			player.sendMessage("主服角色记录缺失，已拒绝传送，请联系管理员");
			return;
		}
		saveWorkshopRole(player);
		restoreMain(player, entry);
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
			// 角色切换只发生在进出工坊维度时。玩家此时若在工坊维度内，先恢复进工坊前的主服快照再清 Entry；
			// 若人已经在主服/其他世界（例如已正常生存很久后回来点删除），绝不能把旧 mainSnapshot 套回当前人物，
			// 只清掉这个已废弃设计的旧 Entry，保留当前模式、背包和主世界进度。
			RoleStateStore.Entry entry = roles.get(online.getUniqueId());
			WorkshopDeletionPolicy.Action action = WorkshopDeletionPolicy.decide(
				online.getWorld() == null ? null : online.getWorld().getName(), w.worldName, entry != null);
			switch (action) {
				case RESTORE_MAIN_THEN_DROP -> { restoreMain(online, entry); dropRole(online); }
				case TELEPORT_FALLBACK_TO_MAIN -> online.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
				case DROP_STALE_ENTRY_ONLY -> dropRole(online);
				case NONE -> { }
			}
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
		// 断线只是退出工坊：保留主服与工坊两份快照；只有在插件世界内退出时才立即恢复主服角色，防止把工坊状态写回主服。
		String leftWorld = player.getWorld() == null ? null : player.getWorld().getName();
		if (leftWorld == null) return;
		if (leftWorld.startsWith(archivePrefix)) {
			RoleStateStore.Entry entry = roles.get(player.getUniqueId());
			if (entry != null) restoreFromArchive(player, entry);
			Bukkit.getScheduler().runTask(this, () -> unloadArchiveIfEmpty(leftWorld));
			return;
		}
		if (!leftWorld.startsWith(prefix)) return; // 主服或其他世界断线：不得 rollback 玩家新进度
		saveWorkshopRole(player);
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		if (entry != null && entry.mainSnapshot != null) restoreMain(player, entry);
	}

	void unloadArchiveIfEmpty(String worldName) {
		if (worldName == null || !worldName.startsWith(archivePrefix)) return;
		for (Player online : Bukkit.getOnlinePlayers()) if (online.getWorld() != null && worldName.equals(online.getWorld().getName())) return;
		World w = Bukkit.getWorld(worldName);
		if (w != null) worlds.unload(worldName, false);
	}

	void onPlayerJoin(Player player) {
		RoleStateStore.Entry entry = roles.get(player.getUniqueId());
		String recovery = player.getPersistentDataContainer().get(pending, org.bukkit.persistence.PersistentDataType.STRING);
		if (recovery != null) {
			try {
				if (entry != null && recovery.equals("archive")) restoreFromArchive(player, entry);
				else if (entry != null && entry.mainSnapshot != null) restoreMain(player, entry);
			} catch (RuntimeException ex) { getLogger().warning("云端角色待核对 " + ex.getMessage()); }
			if (player.getPersistentDataContainer().has(pending))
				player.kick(net.kyori.adventure.text.Component.text("云端角色恢复未完成，请联系管理员"));
			return;
		}
		if (entry == null || player.getWorld() == null) return;
		String current = player.getWorld().getName();
		if (current.startsWith(archivePrefix)) {
			restoreFromArchive(player, entry);
			return;
		}
		// 只有确实位于工坊世界时才恢复主服；主服玩家登录不能回滚其新进度。
		if (!current.startsWith(prefix)) return;
		// 断线/崩溃/重启后 Bukkit 可能从世界存档把角色加载为工坊创造角色；上线事件立即恢复主服，避免主服被盗刷。
		if (entry.mainSnapshot != null) restoreMain(player, entry);
	}

	public List<Patent> patentsOf(UUID owner) {
		List<Patent> out = new ArrayList<>();
		for (Patent p : service.state().patents.values()) if (owner == null || owner.equals(p.owner)) out.add(p);
		return out;
	}

}
