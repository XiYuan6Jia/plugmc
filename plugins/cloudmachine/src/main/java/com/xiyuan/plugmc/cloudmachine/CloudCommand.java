package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.core.VerificationSchedule;
import com.xiyuan.plugmc.cloudmachine.world.EntryGuard;
import com.xiyuan.plugmc.cloudmachine.world.PlayerRoleService;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** 云端机器命令：设计、继续、确认、删除、专利调用与存档旁观。 */
public final class CloudCommand implements CommandExecutor, TabCompleter {
	private final CloudMachinePlugin plugin;
	private final CloudService service;
	private final CloudGui gui;

	public CloudCommand(CloudMachinePlugin plugin, CloudService service, CloudGui gui) {
		this.plugin = plugin; this.service = service; this.gui = gui;
	}

	@Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player p)) { sender.sendMessage("只有玩家可以使用此命令。"); return true; }
		return dispatch(p, args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT), Arrays.copyOfRange(args, Math.min(1, args.length), args.length));
	}

	private boolean dispatch(Player p, String sub, String[] args) {
		switch (sub) {
			case "help" -> { sendHelp(p); return true; }
			case "new" -> { return newDesign(p); }
			case "continue" -> { return continueDesign(p); }
			case "confirm" -> { return confirm(p); }
			case "verify" -> { return verifyStatus(p); }
			case "leave" -> { plugin.leaveToMain(p); return true; }
			case "abandon", "delete" -> { return abandon(p, args); }
			case "calls", "call" -> { return calls(p, args); }
			case "patents" -> { return patents(p); }
			case "view" -> { return view(p, args); }
			case "admin" -> { return admin(p, args); }
			default -> { sendHelp(p); return true; }
		}
	}

	private void sendHelp(Player p) {
		p.sendMessage("§6云端机器 §7命令：");
		p.sendMessage("§e/cloudmachine new §7- 开始新的设计（分配独立工坊维度）");
		p.sendMessage("§e/cloudmachine continue §7- 继续当前设计（同一维度）");
		p.sendMessage("§e/cloudmachine confirm §7- 确认完工并封存，强制旁观并开始验证");
		p.sendMessage("§e/cloudmachine verify §7- 查看当前验证已运行时长、剩余时间和最近测量");
		p.sendMessage("§e/cloudmachine leave §7- 退出工坊回到主服");
		p.sendMessage("§e/cloudmachine abandon §7- 放弃并删除当前设计");
		p.sendMessage("§e/cloudmachine patents §7- 查看已结案的专利");
		p.sendMessage("§e/cloudmachine calls §7- 管理专利调用与仓库");
		p.sendMessage("§e/cloudmachine view <专利ID> §7- 旁观查看专利档案");
		p.sendMessage("§e/cloudmachine admin status §7- 管理状态");
		p.sendMessage("§7也可以输入 /cloudmachine 打开图形菜单。");
	}

	private Workshop ownWorkshop(Player p, WorkshopStatus expected) {
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null) { p.sendMessage("你没有进行中的云端机器设计。"); return null; }
		if (expected != null && w.status != expected) { p.sendMessage("当前设计状态为 " + w.status + "，不是 " + expected); return null; }
		return w;
	}

	private boolean newDesign(Player p) {
		Workshop active = service.activeWorkshop(p.getUniqueId());
		if (active != null) { p.sendMessage("你已有未结案的设计 " + active.id + "（" + active.status + "），请先 continue 完成或 abandon 删除。"); return true; }
		if (!Bukkit.getWorlds().get(0).equals(p.getWorld()) && p.getWorld().getName().startsWith(plugin.worldPrefix())) { p.sendMessage("请先离开旧工坊。"); return true; }
		long now = System.currentTimeMillis();
		Workshop w = new Workshop();
		w.id = service.nextId("workshop_");
		w.owner = p.getUniqueId();
		w.name = "机器设计_" + w.id;
		w.worldName = plugin.worldPrefix() + w.id;
		w.status = WorkshopStatus.DESIGNING;
		w.createdAt = now;
		w.chunkSide = plugin.geometry().chunkSide();
		w.environment = "PLAINS_FLAT";
		service.state().workshops.put(w.id, w);
		service.markDirty();
		try {
			World world = plugin.worlds().create(w.worldName);
			if (world == null) throw new IllegalStateException("createWorld 返回 null");
			service.saveNow();
			plugin.enterWorkshop(p, w);
			service.markDirty();
			plugin.saveState();
			p.sendMessage("已分配独立工坊维度 " + w.worldName + "：" + plugin.geometry().chunkSide() + "×" + plugin.geometry().chunkSide() + " 区块（边界 " + plugin.geometry().blockSide() + "×" + plugin.geometry().blockSide() + " 格）。边界内创造模式自由搭建，完成后点下面的按钮。");
			plugin.prompts().afterNew(p, w);
		} catch (RuntimeException e) {
			w.status = WorkshopStatus.DELETED;
			service.markDirty(); plugin.saveState();
			plugin.getLogger().severe("创建工坊失败：" + e.getMessage());
			p.sendMessage("创建工坊失败：" + e.getMessage());
		}
		return true;
	}

	private boolean continueDesign(Player p) {
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null) { p.sendMessage("你没有未结案的设计，可使用 /cloudmachine new 开始。"); return true; }
		if (w.status == WorkshopStatus.DESIGNING) plugin.enterWorkshop(p, w);
		else if (w.status == WorkshopStatus.VERIFYING) {
			World world = plugin.worlds().load(w.worldName);
			if (world == null) { p.sendMessage("验证工坊维度丢失。"); return true; }
			RoleStateStore.Entry entry = plugin.roles().get(p.getUniqueId());
			if (entry == null) {
				PlayerRoleService.Snapshot main = PlayerRoleService.capture(p);
				PlayerRoleService.Snapshot ws = PlayerRoleService.fresh(plugin.worlds().spawn(world));
				ws.gameMode = GameMode.SPECTATOR;
				plugin.roles().put(p.getUniqueId(), new RoleStateStore.Entry(main, ws));
				plugin.roles().save();
				if (!plugin.switchToWorkshop(p, EntryGuard.SwitchKind.ENTER_VERIFY, world, () -> PlayerRoleService.apply(p, ws, world))) {
					p.sendMessage("工坊入口校验未通过，未传送。请返回主服后重试。");
					return true;
				}
			} else {
				PlayerRoleService.Snapshot ws = entry.workshopSnapshot;
				if (ws == null) { p.sendMessage("没有找到工坊角色快照，未传送。请重新登录或联系管理员。"); return true; }
				if (!plugin.switchToWorkshop(p, EntryGuard.SwitchKind.ENTER_VERIFY, world, () -> { ws.gameMode = GameMode.SPECTATOR; PlayerRoleService.apply(p, ws, world); })) {
					p.sendMessage("工坊入口校验未通过，未传送。请返回主服后重试。");
					return true;
				}
			}
			p.setGameMode(GameMode.SPECTATOR);
			p.sendMessage("你正在验证阶段：强制旁观，不能修改机器；验证后台继续。退出用 /cloudmachine leave。");
		}
		return true;
	}

	private boolean confirm(Player p) {
		Workshop w = ownWorkshop(p, WorkshopStatus.DESIGNING);
		if (w == null) return true;
		RoleStateStore.Entry entry = plugin.roles().get(p.getUniqueId());
		if (entry == null || !p.getWorld().getName().equals(w.worldName)) { p.sendMessage("请先在你自己的工坊维度内。"); return true; }
		return plugin.listener().confirmDesign(p, w);
	}

	/** 查看当前设计/验证的计时与失败原因；不打断后台验证。 */
	private boolean verifyStatus(Player p) {
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null) { p.sendMessage("你没有进行中的设计或验证。"); return true; }
		if (w.status != WorkshopStatus.VERIFYING || !w.verificationActive) {
			p.sendMessage("设计 " + w.id + " 状态=" + w.status + "，尚未提交验证。");
			return true;
		}
		int total = w.verifyTotalMinutes > 0 ? w.verifyTotalMinutes : plugin.schedule().totalMinutes();
		int interval = w.verifyIntervalMinutes > 0 ? w.verifyIntervalMinutes : plugin.schedule().intervalMinutes();
		VerificationSchedule schedule = VerificationSchedule.of(total, interval);
		int taken = w.hourlySnapshots == null ? 0 : w.hourlySnapshots.size();
		VerificationSchedule.Progress progress = schedule.progress(w.verificationStartClockMillis, service.state().serverClockMillis, taken);
		long elapsed = progress.elapsedMillis(), remain = progress.remainingMillis();
		p.sendMessage("设计 " + w.id + " 状态=" + w.status + " 已运行=" + (elapsed / 60_000L) + "分钟 剩余=" + (remain / 60_000L) + "分钟 进度 " + (elapsed * 100 / schedule.totalMillis()) + "%（总 " + total + " 分钟，每 " + interval + " 分钟采样）");
		p.sendMessage("§7采样进度：" + progress.samplesTaken() + "/" + schedule.sampleCount() + " 次" + (taken > 0 ? "；最近一次采样后净变化等待样本齐全后计算" : "；首次采样将在提交后 " + interval + " 分钟"));
		if (w.failReason != null && !w.failReason.isEmpty()) p.sendMessage("最近核算未通过原因：" + w.failReason);
		if (w.measuredMillis > 0) p.sendMessage("最近采样毫秒=" + w.measuredMillis + " 净变化=" + w.measuredNet);
		return true;
	}

	private boolean abandon(Player p, String[] args) {
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null) { p.sendMessage("没有可删除的进行中设计。"); return true; }
		if (args.length >= 1 && args[0].equalsIgnoreCase("confirm")) return performAbandon(p, w);
		// 交互默认：发聊天栏可点击的确认删除按钮（携带 workshopId 的服务端 callback），不再要求手输 confirm。
		plugin.prompts().askAbandon(p, w);
		return true;
	}

	/** 点击确认删除按钮（或 /cloudmachine abandon confirm）后的同一服务端删除逻辑；按最新状态重新校验所有权。 */
	boolean abandonConfirmed(Player p, String workshopId) {
		if (p == null || workshopId == null) return false;
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null || !w.id.equals(workshopId)) { p.sendMessage("该设计已删除或不属于你，未执行任何操作。"); return false; }
		return performAbandon(p, w);
	}

	private boolean performAbandon(Player p, Workshop w) {
		w.status = WorkshopStatus.DELETED;
		plugin.deleteWorkshop(w, false);
		p.sendMessage("已删除设计 " + w.id + " 及其维度，名额已释放。");
		return true;
	}

	private boolean calls(Player p, String[] args) {
		if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
			List<ProductionCall> calls = service.callsOf(p.getUniqueId());
			if (calls.isEmpty()) p.sendMessage("你还没有专利调用，请先 patents 查看专利并 /cloudmachine calls create <专利ID>。");
			for (ProductionCall c : calls) {
				Patent pat = service.patent(c.patentId);
				p.sendMessage("§e" + c.id + " §7专利=" + c.patentId + " 运行=" + c.running + " 输入=" + describeStock(c.inputStock) + " 输出=" + describeStock(c.outputStock) + " 状态=" + c.lastStatus + " 已结算小时=" + c.lastSettledHour);
			}
			return true;
		}
		String action = args[0].toLowerCase(Locale.ROOT);
		if (action.equals("create") || action.equals("申请")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls create <专利ID>"); return true; }
			Patent pat = service.patent(args[1]);
			if (pat == null) { p.sendMessage("专利不存在：" + args[1]); return true; }
			ProductionCall c = service.createCall(p.getUniqueId(), pat, service.state().serverHour);
			if (c == null) { p.sendMessage("每位玩家最多同时调用 " + CloudService.MAX_CALLS_PER_PLAYER + " 台机器，或专利不存在。"); return true; }
			plugin.saveState();
			p.sendMessage("已申请独立调用 " + c.id + "：独立消耗仓库/产出仓库。现在可使用 /cloudmachine calls stock/give 等管理。");
			return true;
		}
		if (action.equals("stop") || action.equals("pause") || action.equals("start") || action.equals("resume")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls " + action + " <调用ID>"); return true; }
			ProductionCall c = service.call(args[1]);
			if (c == null || !c.owner.equals(p.getUniqueId())) { p.sendMessage("调用不存在或不属于你。"); return true; }
			if (action.equals("stop")) service.stopCall(c);
			else { c.running = !action.equals("pause"); service.markDirty(); }
			plugin.saveState();
			p.sendMessage("调用 " + c.id + " 已设为 " + (c.running ? "运行" : "暂停") + "。");
			return true;
		}
		if (action.equals("stock") || action.equals("deposit") || action.equals("store") || action.equals("load")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls stock <调用ID>"); return true; }
			ProductionCall c = service.call(args[1]);
			if (c == null || !c.owner.equals(p.getUniqueId())) { p.sendMessage("调用不存在或不属于你。"); return true; }
			// 把背包内物品存入消耗仓库（只接受本调用允许的输入物），受容量限制。
			Patent pat = service.patent(c.patentId);
			if (pat == null) { p.sendMessage("用于调用的专利合约丢失。"); return true; }
			long stored = 0;
			ItemStack[] contents = p.getInventory().getContents();
			for (int i = 0; i < contents.length; i++) {
				ItemStack item = contents[i];
				if (item == null || item.getType().isAir()) continue;
				String key = item.getType().name();
				if (!pat.inputsPerHour.containsKey(key)) continue;
				long free = Math.max(0, c.inputCapacity - total(c.inputStock));
				if (free <= 0) break;
				int move = (int) Math.min(item.getAmount(), free);
				c.inputStock.merge(key, (long) move, Long::sum);
				item.setAmount(item.getAmount() - move);
				if (item.getAmount() <= 0) p.getInventory().setItem(i, null);
				stored += move;
			}
			service.markDirty(); plugin.saveState();
			p.sendMessage("已存入消耗仓库 " + stored + " 件。当前：" + describeStock(c.inputStock));
			return true;
		}
		if (action.equals("take") || action.equals("output")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls take <调用ID>"); return true; }
			ProductionCall c = service.call(args[1]);
			if (c == null || !c.owner.equals(p.getUniqueId())) { p.sendMessage("调用不存在或不属于你。"); return true; }
			List<String> keys = new ArrayList<>(c.outputStock.keySet());
			long moved = 0;
			for (String key : keys) {
				Material m = CloudItems.material(key);
				long amount = c.outputStock.getOrDefault(key, 0L);
				if (m == null || amount <= 0) continue;
				while (amount > 0) {
					int batch = (int) Math.min(amount, (long) m.getMaxStackSize());
					ItemStack stack = new ItemStack(m, batch);
					Map<Integer, ItemStack> overflow = p.getInventory().addItem(stack);
					int notGiven = 0;
					for (ItemStack over : overflow.values()) notGiven += over.getAmount();
					int given = batch - notGiven;
					if (given > 0) {
						amount -= given; moved += given;
						if (amount > 0) c.outputStock.put(key, amount); else c.outputStock.remove(key);
					}
					if (!overflow.isEmpty() || given == 0) break;
				}
			}
			boolean empty = c.outputStock.values().stream().allMatch(v -> v <= 0);
			if (empty) c.outputStock.clear();
			service.markDirty(); plugin.saveState();
			p.sendMessage("已从产出仓库领取 " + moved + " 件产物。剩余：" + describeStock(c.outputStock));
			return true;
		}
		if (action.equals("delete") || action.equals("remove")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls delete <调用ID>"); return true; }
			ProductionCall c = service.call(args[1]);
			if (c == null || !c.owner.equals(p.getUniqueId())) { p.sendMessage("调用不存在或不属于你。"); return true; }
			if (total(c.inputStock) > 0 || total(c.outputStock) > 0) { p.sendMessage("请先取出仓库内剩余物品，再删除调用。"); return true; }
			service.state().calls.remove(c.id);
			service.markDirty(); plugin.saveState();
			p.sendMessage("已删除调用 " + c.id + "。");
			return true;
		}
		p.sendMessage("用法：/cloudmachine calls [create|list|stop|start|stock|take|delete]");
		return true;
	}

	private static long total(Map<String, Long> stock) { long s = 0; for (long v : stock.values()) s += Math.max(0, v); return s; }
	private static String describeStock(Map<String, Long> stock) {
		if (stock == null || stock.isEmpty()) return "空";
		StringBuilder sb = new StringBuilder();
		for (var e : stock.entrySet()) if (e.getValue() > 0) { if (sb.length() > 0) sb.append(", "); sb.append(CloudItems.display(e.getKey())).append("×").append(e.getValue()); }
		return sb.length() == 0 ? "空" : sb.toString();
	}

	private boolean patents(Player p) {
		List<Patent> list = plugin.patentsOf(null);
		if (list.isEmpty()) { p.sendMessage("还没有已结案的专利。"); return true; }
		for (Patent pat : list) {
			p.sendMessage("§e" + pat.id + " §7" + pat.name + " 所有者=" + pat.owner + " 输入=" + pat.inputsPerHour + " 产出=" + pat.outputsPerHour + " 档案=" + pat.archiveWorld);
		}
		p.sendMessage("§7/cloudmachine calls create <专利ID> 申请独立调用；/cloudmachine view <专利ID> 旁观档案。");
		return true;
	}

	private boolean view(Player p, String[] args) {
		if (args.length < 1) { p.sendMessage("用法：/cloudmachine view <专利ID>"); return true; }
		if (service.activeWorkshop(p.getUniqueId()) != null) { p.sendMessage("你有进行中的设计，请先 /cloudmachine continue 完成，或 /cloudmachine abandon confirm 删除，再查看专利档案。"); return true; }
		Patent pat = service.patent(args[0]);
		if (pat == null) { p.sendMessage("专利不存在：" + args[0]); return true; }
		Workshop w = service.workshop(pat.workshopId);
		String worldName = pat.archiveWorld;
		World world = plugin.worlds().load(worldName);
		if (world == null) { p.sendMessage("专利档案维度不存在：" + worldName); return true; }
		if (p.getWorld() != null && p.getWorld().getName().startsWith(plugin.archivePrefix())) { p.sendMessage("你已在专利档案中，请先离开当前档案。"); return true; }
		// 档案查看使用独立临时档案角色快照：进入前的主服角色记在 archiveMainSnapshot，离开只恢复它，
		// 不修改/删除玩家已有工坊 Entry 的 mainSnapshot 与 workshopSnapshot（continue 仍能回原设计）。
		RoleStateStore.Entry entry = plugin.roles().get(p.getUniqueId());
		PlayerRoleService.Snapshot currentMain = PlayerRoleService.capture(p);
		if (entry == null) {
			entry = new RoleStateStore.Entry(currentMain, null);
			plugin.roles().put(p.getUniqueId(), entry);
		} else {
			entry.archiveMainSnapshot = currentMain;
		}
		PlayerRoleService.Snapshot archive = PlayerRoleService.fresh(plugin.worlds().spawn(world));
		archive.gameMode = GameMode.SPECTATOR;
		archive.worldName = worldName;
		entry.archiveSnapshot = archive;
		plugin.roles().save();
		if (!plugin.switchToArchive(p, world, () -> PlayerRoleService.apply(p, archive, world))) {
			p.sendMessage("专利档案入口校验未通过，未传送。请返回主服后重试。");
			return true;
		}
		p.setGameMode(GameMode.SPECTATOR);
		p.sendMessage("已进入专利 " + pat.id + " 的只读档案，仅旁观查看；点击下方按钮或输入 /cloudmachine leave 返回主服。");
		plugin.prompts().afterArchiveEnter(p);
		return true;
	}

	private boolean admin(Player p, String[] args) {
		if (!p.hasPermission("cloudmachine.admin")) { p.sendMessage("没有权限。"); return true; }
		if (args.length == 0 || args[0].equals("status")) {
			PluginState st = service.state();
			int pending = com.xiyuan.plugmc.cloudmachine.core.PatentReview.pending(st).size();
			p.sendMessage("云端机器状态：工坊=" + st.workshops.size() + " 专利=" + st.patents.size() + " 调用=" + st.calls.size() + " 全局小时=" + st.serverHour + " 待删除=" + st.pendingDeletes.size() + " 待人工审核=" + pending);
			return true;
		}
		if (args[0].equals("reload")) { p.sendMessage("本版本配置在重启后生效。"); return true; }
		if (args[0].equals("review") || args[0].equals("pending")) {
			if (args.length >= 2) return adminReview(p, args[1]);
			var pending = com.xiyuan.plugmc.cloudmachine.core.PatentReview.pending(service.state());
			if (pending.isEmpty()) { p.sendMessage("当前没有待人工审核的专利。"); return true; }
			for (Patent pat : pending) adminReview(p, pat.id);
			return true;
		}
		if (args[0].equals("approve") || args[0].equals("adjust") || args[0].equals("revoke")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine admin " + args[0] + " <专利ID> ..."); return true; }
			return adminApply(p, args[0], args);
		}
		p.sendMessage("用法：/cloudmachine admin status|review [专利ID]|approve <专利ID>|adjust <专利ID> <物品:每小时> ...|revoke <专利ID>");
		return true;
	}

	private boolean adminReview(Player p, String patentId) {
		Patent pat = service.patent(patentId);
		if (pat == null) { p.sendMessage("专利不存在：" + patentId); return true; }
		int interval = pat.verifyIntervalMinutes > 0 ? pat.verifyIntervalMinutes : 20;
		p.sendMessage("§e" + pat.id + " §f" + pat.name + " §7所有者=" + pat.owner + " 审核=" + pat.reviewStatus + " 采样=" + pat.hourlySampleCount + " 次（每 " + interval + " 分钟一次，总 " + (pat.verifyTotalMinutes > 0 ? pat.verifyTotalMinutes : 60) + " 分钟）");
		p.sendMessage("§7输入/小时=" + pat.inputsPerHour + " 产出/小时=" + pat.outputsPerHour);
		if (pat.manualReviewRequired) p.sendMessage("§c波动告警：" + pat.manualReviewReason);
		if (pat.intervalMean != null && !pat.intervalMean.isEmpty()) p.sendMessage("§7每间隔平均=" + pat.intervalMean + "（间隔 " + interval + " 分钟） 间隔方差=" + pat.hourlyVariance + " 每间隔变异系数=" + pat.hourlyCv);
		if (pat.hourlyMean != null && !pat.hourlyMean.isEmpty()) p.sendMessage("§7折合每小时平均=" + pat.hourlyMean);
		if (pat.intervalDeltas != null && !pat.intervalDeltas.isEmpty()) p.sendMessage("§7各间隔净变化=" + pat.intervalDeltas);
		else if (pat.hourlyDeltas != null && !pat.hourlyDeltas.isEmpty()) p.sendMessage("§7逐小时净变化=" + pat.hourlyDeltas);
		p.sendMessage("§7审核：/cloudmachine admin approve " + pat.id + " | adjust " + pat.id + " <输入/产出每小时 物品:速率...> | revoke " + pat.id);
		return true;
	}

	private boolean adminApply(Player p, String action, String[] args) {
		Patent pat = service.patent(args[1]);
		if (pat == null) { p.sendMessage("专利不存在：" + args[1]); return true; }
		if (action.equals("approve")) {
			var res = com.xiyuan.plugmc.cloudmachine.core.PatentReview.approve(pat, p.getName(), "manual approve");
			if (res != com.xiyuan.plugmc.cloudmachine.core.PatentReview.Result.APPROVED) { p.sendMessage("该专利不是待审核状态：" + pat.reviewStatus); return true; }
			service.markDirty(); plugin.saveState();
			p.sendMessage("已确认专利 " + pat.id + " 人工审核通过，产量合约维持不变。");
			if (pat.owner != null && Bukkit.getPlayer(pat.owner) != null) Bukkit.getPlayer(pat.owner).sendMessage("你的云端机器专利 " + pat.id + " 已通过人工审核。");
			return true;
		}
		if (action.equals("adjust")) {
			Map<String, String> in = new LinkedHashMap<>(); Map<String, String> out = new LinkedHashMap<>();
			for (int i = 2; i < args.length; i++) {
				String token = args[i];
				int sep = token.indexOf(':'); if (sep <= 0) sep = token.indexOf('=');
				if (sep <= 0) { p.sendMessage("格式：/cloudmachine admin adjust " + pat.id + " <输入物品:每小时> <产出物品:每小时> ...（示例 diamond:2 或 100:3 分子:分母）"); return true; }
				String item = token.substring(0, sep).toUpperCase(Locale.ROOT); String rate = token.substring(sep + 1);
				if (pat.outputsPerHour.containsKey(item) || pat.inputsPerHour.containsKey(item)) {
					if (pat.outputsPerHour.containsKey(item)) out.put(item, rate); else in.put(item, rate);
				} else out.put(item, rate);
			}
			if (in.isEmpty()) in.putAll(pat.inputsPerHour);
			if (out.isEmpty()) out.putAll(pat.outputsPerHour);
			var res = com.xiyuan.plugmc.cloudmachine.core.PatentReview.adjust(pat, in, out, p.getName(), "manual adjust");
			if (res != com.xiyuan.plugmc.cloudmachine.core.PatentReview.Result.ADJUSTED) { p.sendMessage("调整失败：状态=" + pat.reviewStatus + " 或速率格式错误（只允许非负整数或 分子/分母）"); return true; }
			service.markDirty(); plugin.saveState();
			p.sendMessage("已调整专利 " + pat.id + " 的每小时合约：" + pat.inputsPerHour + " -> " + pat.outputsPerHour + "。既有调用后续小时按新速率结算。");
			if (pat.owner != null && Bukkit.getPlayer(pat.owner) != null) Bukkit.getPlayer(pat.owner).sendMessage("你的云端机器专利 " + pat.id + " 已被管理员调整产量。");
			return true;
		}
		if (action.equals("revoke")) {
			var res = com.xiyuan.plugmc.cloudmachine.core.PatentReview.revoke(pat, service.state(), p.getName(), "manual revoke");
			if (res != com.xiyuan.plugmc.cloudmachine.core.PatentReview.Result.REVOKED) { p.sendMessage("撤销失败。"); return true; }
			service.markDirty(); plugin.saveState();
			p.sendMessage("已撤销专利 " + pat.id + "，所有相关调用已停止，不再结算。");
			if (pat.owner != null && Bukkit.getPlayer(pat.owner) != null) Bukkit.getPlayer(pat.owner).sendMessage("你的云端机器专利 " + pat.id + " 已被管理员撤销，后续生产停止。");
			return true;
		}
		return true;
	}

	@Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		if (args.length == 1) return Arrays.asList("help", "new", "continue", "confirm", "verify", "leave", "abandon", "calls", "patents", "view", "admin");
		if (args.length == 2 && args[0].equalsIgnoreCase("admin")) return Arrays.asList("status", "review", "approve", "adjust", "revoke");
		return Collections.emptyList();
	}
}
