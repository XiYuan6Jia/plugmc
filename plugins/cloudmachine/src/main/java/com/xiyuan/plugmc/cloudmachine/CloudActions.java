package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.world.EntryGuard;
import com.xiyuan.plugmc.roles.PlayerRoleService;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 云端机器共享业务入口：旧命令与图形界面调用同一套流程，不在 GUI 复制业务规则。
 * 每个入口都按最新业务状态重新校验玩家身份/所有权/状态并持久化，返回可反馈给玩家的 Result。
 * 不在此层处理 Bukkit 背包界面或点击事件。
 */
public final class CloudActions {
	/** ok=是否成功；message=给玩家的反馈（可能为空，调用方自行决定是否发聊天栏）；refId=本次新建/定位的对象 ID。 */
	public record Result(boolean ok, String message, String refId) {
		public static Result ok(String message) { return new Result(true, message, null); }
		public static Result ok(String message, String refId) { return new Result(true, message, refId); }
		public static Result fail(String message) { return new Result(false, message, null); }
		public static Result failSilent() { return new Result(false, null, null); }
	}

	private final CloudMachinePlugin plugin;
	private final CloudService service;

	public CloudActions(CloudMachinePlugin plugin, CloudService service) {
		this.plugin = plugin;
		this.service = service;
	}

	/** 开始新设计：分配独立工坊维度并进入创造模式。成功时 refId 为新工坊 ID，调用方可继续发引导按钮。 */
	public Result newDesign(Player p) {
		Workshop active = service.activeWorkshop(p.getUniqueId());
		if (active != null) return Result.fail("你已有未结案的设计 " + active.id + "（" + active.status + "），请先 continue 完成或 abandon 删除。");
		if (!Bukkit.getWorlds().get(0).equals(p.getWorld()) && p.getWorld().getName().startsWith(plugin.worldPrefix())) return Result.fail("请先离开旧工坊。");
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
			if (!plugin.enterWorkshop(p, w)) return Result.fail("工坊已保存，请稍后继续设计");
			service.markDirty();
			plugin.saveState();
			String message = "已分配独立工坊维度 " + w.worldName + "：" + plugin.geometry().chunkSide() + "×" + plugin.geometry().chunkSide() + " 区块（边界 " + plugin.geometry().blockSide() + "×" + plugin.geometry().blockSide() + " 格）。边界内创造模式自由搭建，完成后点下面的按钮。";
			// 无论从旧命令还是 GUI 进入，成功后都在聊天栏补一份可点击引导（与之前 /cloudmachine new 行为一致）。
			plugin.prompts().afterNew(p, w);
			return Result.ok(message, w.id);
		} catch (RuntimeException e) {
			w.status = WorkshopStatus.DELETED;
			service.markDirty(); plugin.saveState();
			plugin.getLogger().severe("创建工坊失败：" + e.getMessage());
			return Result.fail("创建工坊失败：" + e.getMessage());
		}
	}

	/** 继续当前设计（设计中的进入创造工坊；验证中的只读旁观进入，不中断验证）。 */
	public Result continueDesign(Player p) {
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null) return Result.fail("你没有未结案的设计，可使用 /cloudmachine new 或图形界面「新建设计」开始。");
		if (w.status == WorkshopStatus.DESIGNING) {
			boolean entered = plugin.enterWorkshop(p, w);
			return entered ? Result.ok("") : Result.failSilent();
		}
		if (w.status == WorkshopStatus.VERIFYING) {
			World world = plugin.worlds().load(w.worldName);
			if (world == null) return Result.fail("验证工坊维度丢失。");
			RoleStateStore.Entry entry = plugin.roles().get(p.getUniqueId());
			if (entry == null) {
				PlayerRoleService.Snapshot main = PlayerRoleService.capture(p);
				PlayerRoleService.Snapshot ws = PlayerRoleService.fresh(plugin.worlds().spawn(world));
				ws.gameMode = GameMode.SPECTATOR;
				plugin.roles().put(p.getUniqueId(), new RoleStateStore.Entry(main, ws));
				plugin.roles().save();
				if (!plugin.switchToWorkshop(p, EntryGuard.SwitchKind.ENTER_VERIFY, world, () -> PlayerRoleService.apply(p, ws, world))) {
					return Result.fail("工坊入口校验未通过，未传送。请返回主服后重试。");
				}
			} else {
				if (plugin.entryGuard().isManagedWorld(p.getWorld().getName())) return Result.fail("请先退出工坊");
				entry.mainSnapshot = PlayerRoleService.capture(p);
				plugin.roles().save();
				PlayerRoleService.Snapshot ws = entry.workshopSnapshot;
				if (ws == null) return Result.fail("没有找到工坊角色快照，未传送。请重新登录或联系管理员。");
				if (!plugin.switchToWorkshop(p, EntryGuard.SwitchKind.ENTER_VERIFY, world, () -> { ws.gameMode = GameMode.SPECTATOR; PlayerRoleService.apply(p, ws, world); })) {
					return Result.fail("工坊入口校验未通过，未传送。请返回主服后重试。");
				}
			}
			p.setGameMode(GameMode.SPECTATOR);
			return Result.ok("你正在验证阶段：强制旁观，不能修改机器；验证后台继续。退出用 /cloudmachine leave。");
		}
		return Result.fail("当前设计状态为 " + w.status + "，不可继续。");
	}

	/** 确认完工并开始验证：必须在自己的工坊维度内、设计仍为 DESIGNING；复用 CloudListener.confirmDesign。 */
	public Result confirmOwnedDesign(Player p, String workshopId) {
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null) return Result.fail("你没有进行中的云端机器设计。");
		if (workshopId != null && !workshopId.isEmpty() && !w.id.equals(workshopId)) return Result.fail("设计已变化，请刷新界面后重试。");
		if (w.status != WorkshopStatus.DESIGNING) return Result.fail("当前设计状态为 " + w.status + "，不是 DESIGNING");
		RoleStateStore.Entry entry = plugin.roles().get(p.getUniqueId());
		if (entry == null || p.getWorld() == null || !p.getWorld().getName().equals(w.worldName)) return Result.fail("请先在你自己的工坊维度内。");
		boolean ok = plugin.listener().confirmDesign(p, w);
		return ok ? Result.ok("") : Result.failSilent();
	}

	/** 放弃当前设计（聊天栏确认按钮与 GUI 二次确认共用）；按最新状态重新校验所有权与活动设计 ID。 */
	public Result abandonConfirmed(Player p, String workshopId) {
		if (p == null || workshopId == null) return Result.fail("该设计已删除或不属于你，未执行任何操作。");
		Workshop w = service.activeWorkshop(p.getUniqueId());
		if (w == null || !w.id.equals(workshopId)) return Result.fail("该设计已删除或不属于你，未执行任何操作。");
		w.status = WorkshopStatus.DELETED;
		plugin.deleteWorkshop(w, false);
		return Result.ok("已删除设计 " + w.id + " 及其维度，名额已释放。");
	}

	/** 为专利申请一台独立调用（受每玩家上限与专利撤销状态限制）；成功时 refId 为新调用 ID。 */
	public Result createCall(Player p, String patentId) {
		Patent pat = service.patent(patentId);
		if (pat == null) return Result.fail("专利不存在：" + patentId);
		if ("REVOKED".equals(pat.reviewStatus)) return Result.fail("该专利已被撤销，不能申请调用。");
		if (!service.ownerHasRoomForNewCall(p.getUniqueId())) return Result.fail("每位玩家最多同时调用 " + CloudService.MAX_CALLS_PER_PLAYER + " 台机器，已达上限。");
		ProductionCall c = service.createCall(p.getUniqueId(), pat, service.state().serverHour);
		if (c == null) return Result.fail("每位玩家最多同时调用 " + CloudService.MAX_CALLS_PER_PLAYER + " 台机器，或专利不存在。");
		plugin.saveState();
		return Result.ok("已申请独立调用 " + c.id + "：独立消耗仓库/产出仓库。可在调用详情里投入库存、取出产物、暂停/继续。", c.id);
	}

	/** 暂停/继续；返回不可归属的调用为失败。旧命令的 pause/resume/start 与 GUI 按钮共用。 */
	public Result setCallRunning(Player p, String callId, boolean running) {
		ProductionCall c = service.call(callId);
		if (c == null || c.owner == null || !c.owner.equals(p.getUniqueId())) return Result.fail("调用不存在或不属于你。");
		c.running = running;
		service.markDirty();
		plugin.saveState();
		return Result.ok("调用 " + c.id + " 已设为 " + (running ? "运行" : "暂停") + "。");
	}

	/** 永久停止调用（running=false 且状态 STOPPED）；不清仓库，物品仍可取出。 */
	public Result stopCall(Player p, String callId) {
		ProductionCall c = service.call(callId);
		if (c == null || c.owner == null || !c.owner.equals(p.getUniqueId())) return Result.fail("调用不存在或不属于你。");
		service.stopCall(c);
		plugin.saveState();
		return Result.ok("调用 " + c.id + " 已永久停止。仓库内物品仍可取出。");
	}

	/** 把背包内本合约允许的输入物品存入消耗仓库（受总容量限制，只存本专利 inputsPerHour 的物品种类）。 */
	public Result stockCall(Player p, String callId) {
		ProductionCall c = service.call(callId);
		if (c == null || c.owner == null || !c.owner.equals(p.getUniqueId())) return Result.fail("调用不存在或不属于你。");
		Patent pat = service.patent(c.patentId);
		if (pat == null) return Result.fail("用于调用的专利合约丢失。");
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
		if (stored == 0) return Result.ok("已存入消耗仓库 0 件（背包内没有本合约允许的输入物，或输入仓库已满）。当前：" + describeStock(c.inputStock));
		return Result.ok("已存入消耗仓库 " + stored + " 件。当前：" + describeStock(c.inputStock));
	}

	/** 从产出仓库取出产物到背包；背包放不下的部分保留在仓库，不丢物品。 */
	public Result takeCall(Player p, String callId) {
		ProductionCall c = service.call(callId);
		if (c == null || c.owner == null || !c.owner.equals(p.getUniqueId())) return Result.fail("调用不存在或不属于你。");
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
		if (moved == 0) return Result.ok("没有领取到产物：产出仓库为空，或背包已满。剩余：" + describeStock(c.outputStock));
		return Result.ok("已从产出仓库领取 " + moved + " 件产物。剩余：" + describeStock(c.outputStock));
	}

	/** 永久删除调用：只有输入仓与产出仓都为空才允许，按最新状态重新校验所有权。 */
	public Result deleteCall(Player p, String callId) {
		ProductionCall c = service.call(callId);
		if (c == null || c.owner == null || !c.owner.equals(p.getUniqueId())) return Result.fail("调用不存在或不属于你。");
		if (total(c.inputStock) > 0 || total(c.outputStock) > 0) return Result.fail("请先取出仓库内剩余物品，再删除调用。");
		service.state().calls.remove(c.id);
		service.markDirty(); plugin.saveState();
		return Result.ok("已删除调用 " + c.id + "。");
	}

	/** 只读旁观查看专利档案：先校验没有进行中设计、档案世界存在且当前不在档案世界；复用原 /view 的全部入口校验。 */
	public Result viewArchive(Player p, String patentId) {
		if (service.activeWorkshop(p.getUniqueId()) != null) return Result.fail("你有进行中的设计，请先 /cloudmachine continue 完成，或 /cloudmachine abandon confirm 删除，再查看专利档案。");
		Patent pat = service.patent(patentId);
		if (pat == null) return Result.fail("专利不存在：" + patentId);
		String worldName = pat.archiveWorld;
		World world = worldName == null ? null : plugin.worlds().load(worldName);
		if (world == null) return Result.fail("专利档案维度不存在：" + worldName);
		if (p.getWorld() != null && p.getWorld().getName().startsWith(plugin.archivePrefix())) return Result.fail("你已在专利档案中，请先离开当前档案。");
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
			return Result.fail("专利档案入口校验未通过，未传送。请返回主服后重试。");
		}
		p.setGameMode(GameMode.SPECTATOR);
		plugin.prompts().afterArchiveEnter(p);
		return Result.ok("已进入专利 " + pat.id + " 的只读档案，仅旁观查看；点击下方按钮或输入 /cloudmachine leave 返回主服。");
	}

	public static long total(Map<String, Long> stock) { long s = 0; if (stock != null) for (long v : stock.values()) s += Math.max(0, v); return s; }
	public static String describeStock(Map<String, Long> stock) {
		if (stock == null || stock.isEmpty()) return "空";
		StringBuilder sb = new StringBuilder();
		for (var e : stock.entrySet()) if (e.getValue() != null && e.getValue() > 0) { if (sb.length() > 0) sb.append(", "); sb.append(CloudItems.display(e.getKey())).append("×").append(e.getValue()); }
		return sb.length() == 0 ? "空" : sb.toString();
	}
}
