package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.model.*;
import com.xiyuan.plugmc.cloudmachine.core.VerificationSchedule;
import com.xiyuan.plugmc.cloudmachine.core.PatentReview;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

import java.util.*;

/** 云端机器命令：保留旧命令兼容；日常入口 /cloudmachine 直接打开图形界面，业务全部委托 CloudActions 与 GUI 共用。 */
public final class CloudCommand implements CommandExecutor, TabCompleter {
	private final CloudMachinePlugin plugin;
	private final CloudService service;
	private final CloudGui gui;
	private final CloudActions actions;

	public CloudCommand(CloudMachinePlugin plugin, CloudService service, CloudGui gui) {
		this.plugin = plugin; this.service = service; this.gui = gui;
		this.actions = new CloudActions(plugin, service);
	}

	@Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!(sender instanceof Player p)) { sender.sendMessage("只有玩家可以使用此命令。"); return true; }
		if (args.length == 0) { gui.openMain(p); return true; }
		return dispatch(p, args[0].toLowerCase(Locale.ROOT), Arrays.copyOfRange(args, 1, args.length));
	}

	private boolean dispatch(Player p, String sub, String[] args) {
		switch (sub) {
			case "help" -> { sendHelp(p); return true; }
			case "gui", "menu" -> {
				if (!p.hasPermission("cloudmachine.use")) { p.sendMessage("没有使用云端机器的权限。"); return true; }
				var view = switch (args.length == 1 ? args[0] : "") {
					case "calls" -> CloudViewModel.View.CALLS;
					case "patents" -> CloudViewModel.View.PATENTS;
					case "workshop" -> CloudViewModel.View.WORKSHOP;
					default -> CloudViewModel.View.MAIN;
				};
				gui.open(p, view, null, 0);
				return true;
			}
			case "new" -> { say(p, actions.newDesign(p)); return true; }
			case "continue" -> { say(p, actions.continueDesign(p)); return true; }
			case "confirm" -> { say(p, actions.confirmOwnedDesign(p, null)); return true; }
			case "verify" -> { return verifyStatus(p); }
			case "leave" -> { plugin.leaveToMain(p); return true; }
			case "abandon", "delete" -> { return abandon(p, args); }
			case "calls", "call" -> { return calls(p, args); }
			case "patents" -> { return patents(p); }
			case "view" -> { view(p, args); return true; }
			case "admin" -> { return admin(p, args); }
			default -> { sendHelp(p); return true; }
		}
	}

	private static void say(Player p, CloudActions.Result r) { if (r != null && r.message() != null && !r.message().isEmpty()) p.sendMessage(r.message()); }

	private void sendHelp(Player p) {
		p.sendMessage("§6云端机器 §7命令（也可以在箱子里直接点击完成）：");
		p.sendMessage("§e/cloudmachine §7- 打开图形界面（主页面）");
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
		p.sendMessage("§7图形界面覆盖：新建设计、继续设计、验证进度、我的专利与详情、我的调用与详情（投入库存/取出产物/暂停/继续/停止/删除）。");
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
		if (args.length >= 1 && args[0].equalsIgnoreCase("confirm")) { say(p, actions.abandonConfirmed(p, w.id)); return true; }
		// 交互默认：发聊天栏可点击的确认删除按钮（携带 workshopId 的服务端 callback），不再要求手输 confirm。
		plugin.prompts().askAbandon(p, w);
		return true;
	}

	/** 点击确认删除按钮（或 /cloudmachine abandon confirm）后的同一服务端删除逻辑；按最新状态重新校验所有权。 */
	boolean abandonConfirmed(Player p, String workshopId) {
		CloudActions.Result r = actions.abandonConfirmed(p, workshopId);
		say(p, r);
		return r.ok();
	}

	private boolean calls(Player p, String[] args) {
		if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
			List<ProductionCall> calls = service.callsOf(p.getUniqueId());
			if (calls.isEmpty()) p.sendMessage("你还没有专利调用，请先 /cloudmachine 打开图形界面查看专利并申请，或 /cloudmachine calls create <专利ID>。");
			for (ProductionCall c : calls) {
				p.sendMessage("§e" + c.id + " §7专利=" + c.patentId + " 运行=" + c.running + " 输入=" + CloudActions.describeStock(c.inputStock) + " 输出=" + CloudActions.describeStock(c.outputStock) + " 状态=" + c.lastStatus + " 已结算小时=" + c.lastSettledHour);
			}
			return true;
		}
		String action = args[0].toLowerCase(Locale.ROOT);
		if (action.equals("create") || action.equals("申请")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls create <专利ID>"); return true; }
			say(p, actions.createCall(p, args[1]));
			return true;
		}
		if (action.equals("stop") || action.equals("pause") || action.equals("start") || action.equals("resume")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls " + action + " <调用ID>"); return true; }
			if (action.equals("stop")) say(p, actions.stopCall(p, args[1]));
			else say(p, actions.setCallRunning(p, args[1], !action.equals("pause")));
			return true;
		}
		if (action.equals("stock") || action.equals("deposit") || action.equals("store") || action.equals("load")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls stock <调用ID>"); return true; }
			say(p, actions.stockCall(p, args[1]));
			return true;
		}
		if (action.equals("take") || action.equals("output")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls take <调用ID>"); return true; }
			say(p, actions.takeCall(p, args[1]));
			return true;
		}
		if (action.equals("delete") || action.equals("remove")) {
			if (args.length < 2) { p.sendMessage("用法：/cloudmachine calls delete <调用ID>"); return true; }
			say(p, actions.deleteCall(p, args[1]));
			return true;
		}
		p.sendMessage("用法：/cloudmachine calls [create|list|stop|start|stock|take|delete]");
		return true;
	}

	private boolean patents(Player p) {
		List<Patent> list = plugin.patentsOf(null);
		if (list.isEmpty()) { p.sendMessage("还没有已结案的专利。"); return true; }
		for (Patent pat : list) {
			p.sendMessage("§e" + pat.id + " §7" + pat.name + " 所有者=" + pat.owner + " 输入=" + pat.inputsPerHour + " 产出=" + pat.outputsPerHour + " 审核=" + pat.reviewStatus + " 档案=" + pat.archiveWorld);
		}
		p.sendMessage("§7/cloudmachine calls create <专利ID> 申请独立调用；/cloudmachine view <专利ID> 旁观档案；或输入 /cloudmachine 在图形界面里点击。");
		return true;
	}

	private void view(Player p, String[] args) {
		if (args.length < 1) { p.sendMessage("用法：/cloudmachine view <专利ID>"); return; }
		say(p, actions.viewArchive(p, args[0]));
	}

	private boolean admin(Player p, String[] args) {
		if (!p.hasPermission("cloudmachine.admin")) { p.sendMessage("没有权限。"); return true; }
		if (args.length == 0 || args[0].equals("status")) {
			PluginState st = service.state();
			int pending = PatentReview.pending(st).size();
			p.sendMessage("云端机器状态：工坊=" + st.workshops.size() + " 专利=" + st.patents.size() + " 调用=" + st.calls.size() + " 全局小时=" + st.serverHour + " 待删除=" + st.pendingDeletes.size() + " 待人工审核=" + pending + " 当前验证排程=" + plugin.schedule().totalMinutes() + "/" + plugin.schedule().intervalMinutes());
			return true;
		}
		if (args[0].equals("reload")) { p.sendMessage("本版本配置在重启后生效（config-version<4 的旧默认 60/20 在启动时自动迁移为 30/10）。"); return true; }
		if (args[0].equals("review") || args[0].equals("pending")) {
			if (args.length >= 2) return adminReview(p, args[1]);
			var pending = PatentReview.pending(service.state());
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

	private static Map<String, Long> sumDeltas(List<Map<String, Long>> deltas) {
		Map<String, Long> total = new LinkedHashMap<>();
		if (deltas == null) return total;
		for (Map<String, Long> d : deltas) if (d != null) d.forEach((k, v) -> { if (v != null) total.merge(k, v, Long::sum); });
		return total;
	}

	private boolean adminReview(Player p, String patentId) {
		Patent pat = service.patent(patentId);
		if (pat == null) { p.sendMessage("专利不存在：" + patentId); return true; }
		int interval = pat.verifyIntervalMinutes > 0 ? pat.verifyIntervalMinutes : plugin.schedule().intervalMinutes();
		int totalMinutes = pat.verifyTotalMinutes > 0 ? pat.verifyTotalMinutes : plugin.schedule().totalMinutes();
		p.sendMessage("§e" + pat.id + " §f" + pat.name + " §7所有者=" + pat.owner + " 审核=" + pat.reviewStatus + " 采样=" + pat.hourlySampleCount + " 次（每 " + interval + " 分钟一次，总 " + totalMinutes + " 分钟）");
		p.sendMessage("§7输入/小时=" + pat.inputsPerHour + " 产出/小时=" + pat.outputsPerHour);
		if (pat.manualReviewRequired) p.sendMessage("§c波动告警：" + pat.manualReviewReason);
		if (pat.intervalMean != null && !pat.intervalMean.isEmpty()) p.sendMessage("§7每个 " + interval + " 分钟间隔平均=" + pat.intervalMean + " 间隔方差=" + pat.hourlyVariance + " 每间隔变异系数=" + pat.hourlyCv);
		if (pat.hourlyMean != null && !pat.hourlyMean.isEmpty()) p.sendMessage("§7折合每小时平均=" + pat.hourlyMean);
		if (pat.intervalDeltas != null && !pat.intervalDeltas.isEmpty()) p.sendMessage("§7各 " + interval + " 分钟间隔净变化=" + pat.intervalDeltas + "（总 " + totalMinutes + " 分钟窗口合计 " + sumDeltas(pat.intervalDeltas) + "）");
		else if (pat.hourlyDeltas != null && !pat.hourlyDeltas.isEmpty()) p.sendMessage("§7各间隔净变化=" + pat.hourlyDeltas);
		p.sendMessage("§7审核：/cloudmachine admin approve " + pat.id + " | adjust " + pat.id + " <输入/产出每小时 物品:速率...> | revoke " + pat.id);
		return true;
	}

	private boolean adminApply(Player p, String action, String[] args) {
		Patent pat = service.patent(args[1]);
		if (pat == null) { p.sendMessage("专利不存在：" + args[1]); return true; }
		if (action.equals("approve")) {
			var res = PatentReview.approve(pat, p.getName(), "manual approve");
			if (res != PatentReview.Result.APPROVED) { p.sendMessage("该专利不是待审核状态：" + pat.reviewStatus); return true; }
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
			var res = PatentReview.adjust(pat, in, out, p.getName(), "manual adjust");
			if (res != PatentReview.Result.ADJUSTED) { p.sendMessage("调整失败：状态=" + pat.reviewStatus + " 或速率格式错误（只允许非负整数或 分子/分母）"); return true; }
			service.markDirty(); plugin.saveState();
			p.sendMessage("已调整专利 " + pat.id + " 的每小时合约：" + pat.inputsPerHour + " -> " + pat.outputsPerHour + "。既有调用后续小时按新速率结算。");
			if (pat.owner != null && Bukkit.getPlayer(pat.owner) != null) Bukkit.getPlayer(pat.owner).sendMessage("你的云端机器专利 " + pat.id + " 已被管理员调整产量。");
			return true;
		}
		if (action.equals("revoke")) {
			var res = PatentReview.revoke(pat, service.state(), p.getName(), "manual revoke");
			if (res != PatentReview.Result.REVOKED) { p.sendMessage("撤销失败。"); return true; }
			service.markDirty(); plugin.saveState();
			p.sendMessage("已撤销专利 " + pat.id + "，所有相关调用已停止，不再结算。");
			if (pat.owner != null && Bukkit.getPlayer(pat.owner) != null) Bukkit.getPlayer(pat.owner).sendMessage("你的云端机器专利 " + pat.id + " 已被管理员撤销，后续生产停止。");
			return true;
		}
		return true;
	}

	@Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		if (args.length == 1) return Arrays.asList("help", "gui", "new", "continue", "confirm", "verify", "leave", "abandon", "calls", "patents", "view", "admin");
		if (args.length == 2 && args[0].equalsIgnoreCase("admin")) return Arrays.asList("status", "review", "approve", "adjust", "revoke");
		return Collections.emptyList();
	}
}
