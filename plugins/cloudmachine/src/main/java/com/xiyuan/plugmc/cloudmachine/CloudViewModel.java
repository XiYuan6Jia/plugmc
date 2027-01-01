package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.core.Rate;
import com.xiyuan.plugmc.cloudmachine.core.VerificationSchedule;
import com.xiyuan.plugmc.cloudmachine.model.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 云端机器图形界面的纯逻辑模型（不引用任何 Bukkit 类，便于单测）。
 * 每个页面都由当前 PluginState 实时计算得出：按钮是否可点、库存与容量、进度与倒计时、分页边界都在这里决定。
 * CloudGui 只负责渲染图标/文字、校验 Holder 与玩家身份、并把点击委托给 CloudActions。
 */
public final class CloudViewModel {
	public static final int SIZE = 54;
	/** 列表页每页条数：槽 0..44 放条目，槽 45..53 是底部导航，不混放可点条目。 */
	public static final int PER_PAGE = 45;
	public static final int HEADER_SLOT = 4;
	public static final int MAX_STOCK_ICONS = 6;

	public enum View { MAIN, WORKSHOP, CONFIRM_ASK, ABANDON_ASK, HELP, PATENTS, PATENT, CALLS, CALL, CALL_STOP_ASK, CALL_DELETE_ASK }

	public enum Action {
		NONE, CLOSE, BACK, REFRESH, NEW_DESIGN, CONTINUE_DESIGN, OPEN_VERIFY, OPEN_PATENTS, OPEN_CALLS, OPEN_HELP,
		CONFIRM_ASK, CONFIRM_YES, ABANDON_ASK, ABANDON_YES, PATENT_PREV, PATENT_NEXT, PATENT_DETAIL, PATENT_CALL, PATENT_VIEW,
		CALL_PREV, CALL_NEXT, CALL_DETAIL, CALL_STOCK, CALL_TAKE, CALL_PAUSE, CALL_RESUME, CALL_STOP_ASK, CALL_STOP_YES,
		CALL_DELETE_ASK, CALL_DELETE_YES
	}

	public record Button(int slot, String icon, String title, List<String> lore, Action action, String targetId, int page, boolean enabled) {
		public Button { lore = List.copyOf(lore); }
		public boolean actionable() { return enabled && action != null && action != Action.NONE; }
	}

	/** 仓库里一个可展示的物品图标：真实存量或合约期望的种类（存量可能为 0）。 */
	public record Stock(boolean input, int slot, String itemKey, long amount) {}

	/** 仓库容量条（槽 10 = 输入仓库，槽 28 = 产出仓库）。 */
	public record Capacity(boolean input, int slot, long used, long capacity) {}

	public record Page(View view, String title, String targetId, int page, String headerIcon, String headerTitle,
		List<String> headerLore, List<Capacity> capacities, List<Stock> stocks, List<Button> buttons,
		View backView, int backPage) {
		public Page {
			headerLore = List.copyOf(headerLore);
			capacities = List.copyOf(capacities);
			stocks = List.copyOf(stocks);
			buttons = List.copyOf(buttons);
		}

		/** 当前页上可执行的按钮；被禁用/纯展示的按钮不会出现在结果里。 */
		public List<Button> actionable() { return buttons.stream().filter(Button::actionable).toList(); }

		public Button button(Action action) {
			for (Button b : buttons) if (b.action() == action && b.enabled()) return b;
			return null;
		}

		public Button at(int slot) {
			for (Button b : buttons) if (b.slot() == slot) return b;
			return null;
		}
	}

	private CloudViewModel() {}

	/** 与 CloudService.activeWorkshop 相同的判定，但保持纯函数。 */
	public static Workshop activeWorkshop(PluginState state, UUID viewer) {
		if (state == null || state.workshops == null || viewer == null) return null;
		for (Workshop w : state.workshops.values()) {
			if (w != null && viewer.equals(w.owner) && (w.status == WorkshopStatus.DESIGNING || w.status == WorkshopStatus.VERIFYING)) return w;
		}
		return null;
	}

	public static String keyDisplay(String key) {
		if (key == null) return "?";
		return key.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
	}

	/** 精确有理数每小时速率显示：不把 10 分钟增量当每小时。 */
	public static String formatRate(String raw) {
		if (raw == null || raw.isBlank()) return "未记录";
		try {
			Rate r = Rate.parse(raw);
			return r.toString() + " 个/小时";
		} catch (RuntimeException ex) {
			return raw + " 个/小时";
		}
	}

	public static String formatRates(Map<String, String> rates) {
		if (rates == null || rates.isEmpty()) return "无";
		StringBuilder sb = new StringBuilder();
		for (var e : rates.entrySet()) {
			if (e.getValue() == null || e.getValue().isBlank()) continue;
			if (sb.length() > 0) sb.append("、");
			sb.append(keyDisplay(e.getKey())).append(" ").append(formatRate(e.getValue()));
		}
		return sb.length() == 0 ? "无" : sb.toString();
	}

	public static String formatAmounts(Map<String, Long> amounts) {
		if (amounts == null || amounts.isEmpty()) return "空";
		StringBuilder sb = new StringBuilder();
		for (var e : amounts.entrySet()) {
			if (e.getValue() == null || e.getValue() == 0) continue;
			if (sb.length() > 0) sb.append("、");
			sb.append(keyDisplay(e.getKey())).append(" × ").append(e.getValue());
		}
		return sb.length() == 0 ? "空" : sb.toString();
	}

	public static long total(Map<String, Long> stock) {
		long sum = 0;
		if (stock != null) for (Long v : stock.values()) if (v != null && v > 0) sum += v;
		return sum;
	}

	public static long get(Map<String, Long> stock, String key) {
		if (stock == null || key == null) return 0;
		Long v = stock.get(key);
		return v == null ? 0 : Math.max(0, v);
	}

	/** 10 格容量条 + 百分比：0 件也显示空条，超出容量按 100% 封顶，绝不显示负剩余。 */
	public static String capacityBar(long used, long capacity) {
		int blocks = 10;
		long safeUsed = Math.max(0, used);
		long safeCap = Math.max(1, capacity);
		int filled = (int) Math.min(blocks, safeUsed * blocks / safeCap);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < blocks; i++) sb.append(i < filled ? '■' : '□');
		long percent = Math.min(100, safeUsed * 100 / safeCap);
		sb.append(' ').append(percent).append('%');
		return sb.toString();
	}

	public static String capacityLine(String label, long used, long capacity) {
		long safeCap = Math.max(0, capacity);
		long safeUsed = Math.max(0, used);
		return label + "：" + safeUsed + " / " + safeCap + " 件 · 剩余 " + Math.max(0, safeCap - safeUsed) + " 件 · " + capacityBar(safeUsed, safeCap);
	}

	public static String reviewLabel(String status, boolean manualRequired) {
		String code = status == null || status.isBlank() ? "NONE" : status;
		String text = switch (code) {
			case "NONE" -> "无（自动通过）";
			case "PENDING" -> "待人工审核（PENDING）";
			case "APPROVED" -> "人工审核通过（APPROVED）";
			case "ADJUSTED" -> "人工已调整速率（ADJUSTED）";
			case "REVOKED" -> "已撤销（REVOKED），不能申请调用";
			default -> code;
		};
		if (manualRequired && "NONE".equals(code)) return text + " · 曾触发波动告警";
		return text;
	}

	public static String callState(ProductionCall c) {
		if (c == null) return "不存在";
		if (c.running) return "运行中";
		return "STOPPED".equals(c.lastStatus) ? "已停止" : "已暂停";
	}

	/** 工坊实际采用的排程：优先使用记录值（含历史 60/20），无效或未记录时回退当前配置。 */
	public static VerificationSchedule scheduleOf(Workshop w, VerificationSchedule configured) {
		VerificationSchedule fallback = configured == null ? VerificationSchedule.defaults() : configured;
		if (w == null) return fallback;
		if (w.verifyTotalMinutes <= 0 || w.verifyIntervalMinutes <= 0) return fallback;
		try { return VerificationSchedule.of(w.verifyTotalMinutes, w.verifyIntervalMinutes); }
		catch (IllegalArgumentException ex) { return fallback; }
	}

	public static String scheduleText(VerificationSchedule s) {
		return "总 " + s.totalMinutes() + " 分钟 · 每 " + s.intervalMinutes() + " 分钟采样一次 · 共 " + s.sampleCount() + " 次（" + sampleTimes(s) + "）";
	}

	public static String sampleTimes(VerificationSchedule s) {
		StringBuilder sb = new StringBuilder();
		for (int i = 1; i <= s.sampleCount(); i++) {
			if (i > 1) sb.append('/');
			sb.append((long) i * s.intervalMinutes()).append(i == s.sampleCount() ? " 分钟" : "");
		}
		return sb.toString();
	}

	public static String progressClock(long elapsedMillis, long remainingMillis) {
		long elapsed = Math.max(0L, elapsedMillis) / 60_000L;
		long remaining = Math.max(0L, remainingMillis);
		long remainMinutes = remaining == 0 ? 0 : (remaining + 59_999L) / 60_000L;
		return "已运行 " + elapsed + " 分钟 · 剩余 " + remainMinutes + " 分钟";
	}

	/** 验证页的下一采样提示：永不出现负倒计时；到点未采会提示等待服务器采样。 */
	public static String nextSampleText(Workshop w, VerificationSchedule s, VerificationSchedule.Progress p, long nowClockMillis) {
		int taken = p.samplesTaken();
		if (taken >= s.sampleCount()) return "采样已齐全" + (p.elapsedMillis() >= s.totalMillis() ? "，等待自动结案" : "");
		if (p.sampleDue()) return "已到采样点，等待服务器下一次采样（不补采）";
		int dueOrTaken = Math.max(taken, p.samplesDue());
		long dueAt = w.verificationStartClockMillis + (dueOrTaken + 1L) * s.intervalMillis();
		long wait = Math.max(0L, dueAt - nowClockMillis);
		long waitMinutes = wait == 0 ? 0 : (wait + 59_999L) / 60_000L;
		return waitMinutes <= 0 ? "下一次采样：即将到点" : "下一次采样：约 " + waitMinutes + " 分钟后";
	}

	/** 把物品键当作 Material 名（仅字符串，纯逻辑不加载 Bukkit）。 */
	public static String iconForItem(String key) {
		if (key == null) return "PAPER";
		String up = key.toUpperCase(java.util.Locale.ROOT);
		if (up.isEmpty() || up.length() > 64) return "PAPER";
		for (int i = 0; i < up.length(); i++) { char ch = up.charAt(i); if (!(ch == '_' || (ch >= 'A' && ch <= 'Z'))) return "PAPER"; }
		return up;
	}

	private static String firstOutputIcon(Map<String, String> outputs) {
		if (outputs != null) for (String key : outputs.keySet()) return iconForItem(key);
		return "PAPER";
	}

	public static Page build(PluginState state, VerificationSchedule configured, UUID viewer, String viewerName, View view, String targetId, int page) {
		VerificationSchedule cfg = configured == null ? VerificationSchedule.defaults() : configured;
		String name = viewerName == null || viewerName.isBlank() ? "玩家" : viewerName;
		if (state == null) state = new PluginState();
		if (view == null) view = View.MAIN;
		if (viewer == null) viewer = new UUID(0L, 0L);
		try {
			return switch (view) {
				case MAIN -> main(state, cfg, viewer, name);
				case WORKSHOP -> workshop(state, cfg, viewer, name);
				case CONFIRM_ASK -> confirmAsk(state, cfg, viewer, name, targetId);
				case ABANDON_ASK -> abandonAsk(state, cfg, viewer, name, targetId);
				case HELP -> help(cfg);
				case PATENTS -> patents(state, cfg, viewer, name, page);
				case PATENT -> patentDetail(state, cfg, viewer, name, targetId, page);
				case CALLS -> calls(state, cfg, viewer, name, page);
				case CALL -> callDetail(state, cfg, viewer, name, targetId, page);
				case CALL_STOP_ASK -> callStopAsk(state, cfg, viewer, name, targetId, page);
				case CALL_DELETE_ASK -> callDeleteAsk(state, cfg, viewer, name, targetId, page);
			};
		} catch (RuntimeException ex) {
			// 存档字段异常不能把界面打崩：返回可返回/关闭的兜底页。
			List<String> lore = new ArrayList<>();
			lore.add("状态读取异常：" + ex.getMessage());
			lore.add("请点击刷新；仍失败请联系管理员查看服务器日志。");
			return new Page(view, "云端机器", targetId, 0, "BARRIER", "§c界面暂时无法显示", lore, List.of(), List.of(),
				List.of(btn(45, "ARROW", "§7返回", Action.BACK, view != View.MAIN, "返回"), btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面")),
				view == View.MAIN ? null : View.MAIN, 0);
		}
	}

	private static Button btn(int slot, String icon, String title, Action action, boolean enabled, String... lore) {
		return new Button(slot, icon, title, List.of(lore), action, null, 0, enabled);
	}

	private static List<Capacity> capacities(Capacity... c) { return List.of(c); }

	private static Page main(PluginState state, VerificationSchedule cfg, UUID viewer, String name) {
		Workshop active = activeWorkshop(state, viewer);
		int patents = state.patents == null ? 0 : state.patents.size();
		int ownPatents = 0;
		if (state.patents != null) for (Patent p : state.patents.values()) if (p != null && viewer.equals(p.owner)) ownPatents++;
		int myCalls = 0;
		if (state.calls != null) for (ProductionCall c : state.calls.values()) if (c != null && viewer.equals(c.owner)) myCalls++;
		List<String> lore = new ArrayList<>();
		lore.add("玩家：" + name);
		lore.add(active == null ? "未结案设计：无" : "未结案设计：" + active.id + "（" + statusText(active.status) + "）");
		lore.add("已结案专利：" + patents + " 项（其中我的 " + ownPatents + " 项）");
		lore.add("我的机器：" + myCalls + " / " + CloudService.MAX_CALLS_PER_PLAYER + " 台");
		lore.add("验证排程：" + scheduleText(cfg));
		lore.add("服务器全局小时：" + state.serverHour + " · 已运行 " + (Math.max(0L, state.serverClockMillis) / 3_600_000L) + " 小时");
		lore.add("§8所有按钮都在箱子里点击完成；旧命令仍然兼容");
		List<Button> buttons = new ArrayList<>();
		boolean canNew = active == null;
		buttons.add(btn(20, "LIME_CONCRETE", "§a新建设计", Action.NEW_DESIGN, canNew,
			canNew ? "分配一个独立平坦工坊维度（64×64 格）" : "已有未结案设计 " + active.id + "（" + statusText(active.status) + "）",
			canNew ? "以创造角色进入工坊，随时退出后继续" : "请先继续完成或放弃删除后再新建"));
		buttons.add(btn(21, "OAK_DOOR", "§b继续设计", Action.CONTINUE_DESIGN, active != null,
			active == null ? "当前没有进行中的设计" : active.status == WorkshopStatus.DESIGNING ? "回到 " + active.id + " 的工坊继续搭建" : "只读旁观已封存的 " + active.id + "，验证在后台继续"));
		buttons.add(btn(22, "CLOCK", "§6工坊 / 验证进度", Action.OPEN_VERIFY, true,
			active == null ? "当前没有进行中的设计或验证" : "查看 " + active.id + " 的实时验证进度",
			"已运行时长、剩余时间、采样点与最近一次测量"));
		buttons.add(btn(23, "PAPER", "§e我的专利", Action.OPEN_PATENTS, true,
			"已结案专利列表与详情（共 " + patents + " 项）",
			"人工审核信息、申请独立调用、查看只读档案"));
		buttons.add(btn(24, "CHEST", "§e我的机器", Action.OPEN_CALLS, true,
			"我的独立机器调用与仓库（" + myCalls + " / " + CloudService.MAX_CALLS_PER_PLAYER + " 台）",
			"投入库存、取出产物、暂停/继续、停止、删除"));
		buttons.add(btn(30, "BOOK", "§f帮助与说明", Action.OPEN_HELP, true, "图形界面各页面能做什么、如何操作，", "以及保留的旧命令对照"));
		buttons.add(btn(32, "COMPASS", "§7刷新状态", Action.REFRESH, true, "按当前服务器时钟重新读取最新状态"));
		buttons.add(btn(45, "ARROW", "§e返回交易与生产", Action.BACK, true, "返回服务器分类菜单"));
		buttons.add(btn(53, "BARRIER", "§c关闭", Action.CLOSE, true, "关闭界面，不执行其他操作"));
		return new Page(View.MAIN, "云端机器", null, 0, "NETHER_STAR", "§6云端机器 §7· §f" + name, lore, List.of(), List.of(), buttons, null, 0);
	}

	private static String statusText(WorkshopStatus status) {
		if (status == null) return "未知";
		return switch (status) {
			case DESIGNING -> "DESIGNING 设计中 · 可编辑";
			case VERIFYING -> "VERIFYING 验证中 · 只读旁观";
			case APPROVED -> "APPROVED 已结案";
			case DELETED -> "DELETED 已删除";
		};
	}

	private static List<String> workshopLore(PluginState state, VerificationSchedule cfg, Workshop w) {
		List<String> lore = new ArrayList<>();
		lore.add("工坊编号：" + w.id);
		lore.add("工坊维度：" + (w.worldName == null ? "未分配" : w.worldName));
		lore.add("状态：" + statusText(w.status));
		lore.add("所有者：你自己");
		if (w.status == WorkshopStatus.DESIGNING) {
			lore.add("验证排程：" + scheduleText(cfg));
			lore.add("验证尚未开始：点击「确认完工并验证」提交并封存");
			lore.add("设计阶段可以在工坊边界内以创造模式自由搭建");
			return lore;
		}
		VerificationSchedule s = scheduleOf(w, cfg);
		int taken = w.hourlySnapshots == null ? 0 : w.hourlySnapshots.size();
		try {
			VerificationSchedule.Progress p = s.progress(w.verificationStartClockMillis, state.serverClockMillis, taken);
			lore.add("验证排程：" + scheduleText(s));
			lore.add(progressClock(p.elapsedMillis(), p.remainingMillis()) + "（总 " + s.totalMinutes() + " 分钟）");
			lore.add("采样进度：" + p.samplesTaken() + "/" + p.requiredSamples() + " 次 · 到点应采 " + p.samplesDue() + " 次");
			lore.add(nextSampleText(w, s, p, state.serverClockMillis));
			lore.add(p.complete() ? "§a验证窗口与样本已齐全，等待自动结案" : "§7满 " + s.totalMinutes() + " 分钟且 " + s.sampleCount() + " 个样本齐全才自动结案");
			if (p.elapsedMillis() == 0 && state.serverClockMillis < w.verificationStartClockMillis) lore.add("§8时钟回退/起点在未来：已运行按 0 分钟显示，不出现负数");
		} catch (RuntimeException ex) {
			lore.add("§c验证进度读取失败：" + ex.getMessage());
		}
		lore.add(taken > 0 && w.hourlySnapshots != null ? "最近一次采样：" + formatAmounts(w.hourlySnapshots.get(taken - 1)) : "最近一次采样：尚未采样");
		if (w.measuredMillis > 0) lore.add("最近核算净变化（整个窗口）：" + formatAmounts(w.measuredNet));
		if (w.failReason != null && !w.failReason.isBlank()) lore.add("§c最近未通过/提示：" + w.failReason);
		return lore;
	}

	private static Page workshop(PluginState state, VerificationSchedule cfg, UUID viewer, String name) {
		Workshop active = activeWorkshop(state, viewer);
		if (active == null) {
			List<Button> buttons = new ArrayList<>();
			buttons.add(btn(20, "LIME_CONCRETE", "§a新建设计", Action.NEW_DESIGN, true, "当前没有设计在编辑或验证中", "点击后分配独立工坊维度开始"));
			buttons.add(btn(22, "PAPER", "§e查看已结案专利", Action.OPEN_PATENTS, true, "查看专利列表与详情"));
			buttons.add(btn(24, "CHEST", "§e我的机器", Action.OPEN_CALLS, true, "管理已有调用与仓库"));
			buttons.add(btn(45, "ARROW", "§7返回主页面", Action.BACK, true, "返回云端机器主页面"));
			buttons.add(btn(49, "COMPASS", "§7刷新状态", Action.REFRESH, true, "重新读取最新业务状态"));
			buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
			List<String> lore = List.of("当前没有进行中的设计或验证。", "点「新建设计」分配一个独立工坊维度开始。", "验证规则：" + scheduleText(cfg));
			return new Page(View.WORKSHOP, "工坊 / 验证进度", null, 0, "BARRIER", "§7当前没有进行中的设计或验证", lore, List.of(), List.of(), buttons, View.MAIN, 0);
		}
		List<String> lore = workshopLore(state, cfg, active);
		List<Button> buttons = new ArrayList<>();
		boolean designing = active.status == WorkshopStatus.DESIGNING;
		buttons.add(btn(19, "OAK_DOOR", designing ? "§b进入工坊继续设计" : "§b进入工坊旁观验证", Action.CONTINUE_DESIGN, true,
			designing ? "以创造角色回到 " + active.id + " 的工坊" : "以旁观角色进入已封存的 " + active.id + "，验证不中断"));
		buttons.add(btn(21, "ANVIL", designing ? "§6确认完工并验证" : "§8确认完工并验证（已提交）", Action.CONFIRM_ASK, designing,
			designing ? "打开二次确认：封存后强制旁观、不可再编辑" : "当前状态 " + active.status + "，验证已提交，不能重复确认",
			designing ? "验证排程：" + scheduleText(cfg) : "如需重新开始请先放弃设计再新建"));
		buttons.add(btn(23, "LAVA_BUCKET", "§c放弃并删除设计", Action.ABANDON_ASK, true,
			"打开二次确认，不会立即删除", "确认后删除 " + active.id + " 的工坊维度并释放名额"));
		buttons.add(btn(25, "PAPER", "§e查看已结案专利", Action.OPEN_PATENTS, true, "查看我的专利与人工审核信息"));
		buttons.add(btn(32, "COMPASS", "§7刷新状态", Action.REFRESH, true, "按当前服务器时钟重新计算进度与倒计时"));
		buttons.add(btn(45, "ARROW", "§7返回主页面", Action.BACK, true, "返回云端机器主页面"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面，验证继续后台进行"));
		String title = designing ? "§6" + active.id + " §7· §f设计进行中" : "§6" + active.id + " §7· §f验证进行中";
		return new Page(View.WORKSHOP, "工坊 / 验证进度", active.id, 0, designing ? "CRAFTING_TABLE" : "CLOCK", title, lore, List.of(), List.of(), buttons, View.MAIN, 0);
	}

	private static Page confirmAsk(PluginState state, VerificationSchedule cfg, UUID viewer, String name, String targetId) {
		Workshop active = activeWorkshop(state, viewer);
		boolean sameDesign = active == null || targetId == null || targetId.isEmpty() || targetId.equals(active.id);
		boolean can = active != null && active.status == WorkshopStatus.DESIGNING && sameDesign;
		List<String> lore = new ArrayList<>();
		if (active == null) lore.add("当前没有可确认完工的设计。");
		else if (!sameDesign) lore.add("进行中的设计已变为 " + active.id + "，原来要确认的 " + targetId + " 已不是当前设计；请返回刷新后重新确认。");
		else if (active.status != WorkshopStatus.DESIGNING) lore.add("当前设计状态为 " + statusText(active.status) + "，只有设计中的机器可以确认完工。");
		lore.add("确认对象：" + (active == null ? "无" : active.id));
		lore.add("§c提交后立即封存当前工坊并强制你旁观，机器不能再修改。");
		lore.add("验证排程：" + scheduleText(cfg));
		lore.add("验证满 " + cfg.totalMinutes() + " 分钟且 " + cfg.sampleCount() + " 个采样点齐全后自动结案，速率按整个验证窗口的总净变化折合每小时。");
		lore.add("§e你可以下线，验证继续在后台进行；需先回到自己的工坊维度内才能确认。");
		lore.add("§7确认前会重新校验你仍是所有者、设计仍是 DESIGNING。");
		List<Button> buttons = new ArrayList<>();
		buttons.add(new Button(20, "ANVIL", "§c确认完工并验证", List.of(
			can ? "立即封存并强制旁观，开始 " + cfg.totalMinutes() + " 分钟验证" : active == null ? "当前没有可确认的设计" : !sameDesign ? "设计已变化，请返回刷新后重新确认" : "当前设计状态不可确认（" + active.status + "）"),
			Action.CONFIRM_YES, active == null ? null : active.id, 0, can));
		buttons.add(btn(24, "BARRIER", "§a取消，返回", Action.BACK, true, "不封存设计，返回工坊/验证页面"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面，不执行确认"));
		return new Page(View.CONFIRM_ASK, "确认完工并验证", active == null ? null : active.id, 0, "ANVIL", "§6确认完工并验证？", lore, List.of(), List.of(), buttons, View.WORKSHOP, 0);
	}

	private static Page abandonAsk(PluginState state, VerificationSchedule cfg, UUID viewer, String name, String targetId) {
		Workshop active = activeWorkshop(state, viewer);
		boolean sameDesign = active == null || targetId == null || targetId.isEmpty() || targetId.equals(active.id);
		boolean can = active != null && sameDesign;
		List<String> lore = new ArrayList<>();
		if (active == null) lore.add("当前没有可放弃的进行中设计。");
		else if (!sameDesign) lore.add("进行中的设计已变为 " + active.id + "，原来要放弃的 " + targetId + " 已不是当前设计；请返回刷新后重新确认。");
		else lore.add("将要删除：" + active.id + "（" + statusText(active.status) + "）及工坊维度 " + active.worldName);
		lore.add("§c删除不可恢复：工坊建筑、世界与验证进度都会一起删除。");
		lore.add("删除后释放设计名额；已结案专利与既有调用不受影响。");
		lore.add("§7点击确认前会再次校验该设计仍属于你且仍是进行中状态。");
		List<Button> buttons = new ArrayList<>();
		buttons.add(new Button(20, "LAVA_BUCKET", "§c确认放弃并删除", List.of(
			can ? "立即卸载并删除工坊 " + active.id + "，恢复主服角色" : active == null ? "没有可删除的进行中设计" : !sameDesign ? "设计已变化，请返回刷新后重新确认" : "当前设计不可删除"),
			Action.ABANDON_YES, active == null ? null : active.id, 0, can));
		buttons.add(btn(24, "BARRIER", "§a取消，保留设计", Action.BACK, true, "不删除，返回工坊/验证页面"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面，不执行删除"));
		return new Page(View.ABANDON_ASK, "放弃并删除设计", active == null ? null : active.id, 0, "LAVA_BUCKET", "§c放弃并删除设计？", lore, List.of(), List.of(), buttons, View.WORKSHOP, 0);
	}

	private static Page help(VerificationSchedule cfg) {
		List<String> lore = List.of(
			"§6主页面：显示当前设计、专利与调用数量。",
			"§e新建设计：分配独立工坊维度，以创造角色进入。",
			"§e继续设计：回到自己的工坊；验证中则只读旁观。",
			"§e工坊 / 验证进度：实时显示已运行、剩余、采样进度与下次采样倒计时；可确认完工、放弃设计。",
			"§e确认完工并验证：需要二次确认，封存后强制旁观、不可再改，满窗自动结案。",
			"§e我的专利：分页列表 → 详情查看输入/产出每小时速率、人工审核状态与间隔统计；可申请独立调用、查看只读档案。",
			"§e我的机器：分页列表 → 详情展示输入/产出仓库（图标、容量条、剩余容量）；可投入库存、取出产物、暂停/继续、停止、永久删除。",
			"§7危险操作（确认完工、放弃设计、停止、删除）都有二次确认，确认时按最新状态重新校验。",
			"§7验证规则：" + scheduleText(cfg) + "；速率 = 整个窗口总净变化 ÷ " + cfg.totalMinutes() + " 分钟 × 60，折合每小时。",
			"§8旧命令仍然兼容：/cloudmachine new|continue|confirm|verify|abandon|patents|calls|view|admin。",
			"§8直接输入 /cloudmachine 随时打开本界面。");
		List<Button> buttons = new ArrayList<>();
		buttons.add(btn(45, "ARROW", "§7返回主页面", Action.BACK, true, "返回云端机器主页面"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
		return new Page(View.HELP, "帮助与说明", null, 0, "BOOK", "§6云端机器 · 操作说明", lore, List.of(), List.of(), buttons, View.MAIN, 0);
	}

	private static int clampPage(int page, int total) {
		int pages = Math.max(1, (total + PER_PAGE - 1) / PER_PAGE);
		return Math.max(0, Math.min(pages - 1, page));
	}

	private static List<Patent> sortedPatents(PluginState state, UUID viewer) {
		List<Patent> list = new ArrayList<>();
		if (state.patents != null) for (Patent p : state.patents.values()) if (p != null) list.add(p);
		list.sort(Comparator.<Patent, Boolean>comparing(p -> !viewer.equals(p.owner)).thenComparing(p -> p.id == null ? "" : p.id));
		return list;
	}

	private static List<ProductionCall> sortedCalls(PluginState state, UUID viewer) {
		List<ProductionCall> list = new ArrayList<>();
		if (state.calls != null) for (ProductionCall c : state.calls.values()) if (c != null && viewer.equals(c.owner)) list.add(c);
		list.sort(Comparator.comparing(c -> c.id == null ? "" : c.id));
		return list;
	}

	private static List<Button> listNav(String prevActionName, String nextActionName, View view, int curPage, int pages, int total, String itemLabel) {
		List<Button> buttons = new ArrayList<>();
		Action prev = "PATENT".equals(prevActionName) ? Action.PATENT_PREV : Action.CALL_PREV;
		Action next = "PATENT".equals(prevActionName) ? Action.PATENT_NEXT : Action.CALL_NEXT;
		buttons.add(btn(45, "ARROW", "§7返回主页面", Action.BACK, true, "返回云端机器主页面"));
		buttons.add(btn(47, "SPECTRAL_ARROW", "§b上一页", prev, curPage > 0, curPage > 0 ? "查看第 " + curPage + " 页" : "已经是第一页"));
		Button indicator = new Button(49, "BOOK", "§7第 " + (curPage + 1) + " / " + pages + " 页", List.of("共 " + total + " 项" + itemLabel, "每页最多 " + PER_PAGE + " 项"), Action.NONE, null, curPage, false);
		buttons.add(indicator);
		buttons.add(btn(51, "SPECTRAL_ARROW", "§b下一页", next, curPage + 1 < pages, curPage + 1 < pages ? "查看第 " + (curPage + 2) + " 页" : "已经是最后一页"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
		return buttons;
	}

	private static Page patents(PluginState state, VerificationSchedule cfg, UUID viewer, String name, int page) {
		List<Patent> patents = sortedPatents(state, viewer);
		int total = patents.size();
		if (total == 0) {
			List<String> lore = List.of("还没有已结案的专利。", "完成设计并确认完工，满 " + cfg.totalMinutes() + " 分钟验证窗口后会自动结案。", "验证规则：" + scheduleText(cfg));
			List<Button> buttons = new ArrayList<>();
			buttons.add(btn(45, "ARROW", "§7返回主页面", Action.BACK, true, "返回云端机器主页面"));
			buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
			return new Page(View.PATENTS, "我的专利", null, 0, "BARRIER", "§7还没有已结案的专利", lore, List.of(), List.of(), buttons, View.MAIN, 0);
		}
		int pages = (total + PER_PAGE - 1) / PER_PAGE;
		int cur = clampPage(page, total);
		List<Button> buttons = new ArrayList<>();
		int start = cur * PER_PAGE;
		for (int i = start; i < Math.min(total, start + PER_PAGE); i++) {
			Patent pat = patents.get(i);
			List<String> lore = new ArrayList<>();
			lore.add("专利编号：" + pat.id + (viewer.equals(pat.owner) ? " · 你的专利" : ""));
			lore.add(viewer.equals(pat.owner) ? "所有者：你自己" : "所有者：" + pat.owner);
			lore.add("产出：" + formatRates(pat.outputsPerHour));
			lore.add("输入：" + formatRates(pat.inputsPerHour));
			lore.add("人工审核：" + reviewLabel(pat.reviewStatus, pat.manualReviewRequired));
			int vt = pat.verifyTotalMinutes > 0 ? pat.verifyTotalMinutes : cfg.totalMinutes();
			int vi = pat.verifyIntervalMinutes > 0 ? pat.verifyIntervalMinutes : cfg.intervalMinutes();
			lore.add("验证记录：总 " + vt + " 分钟 · 每 " + vi + " 分钟采样 · 采样 " + pat.hourlySampleCount + " 次");
			lore.add("§e点击查看专利详情与可用操作 →");
			buttons.add(new Button(i - start, firstOutputIcon(pat.outputsPerHour), "§b" + pat.id + " §f" + (pat.name == null ? "" : pat.name), lore, Action.PATENT_DETAIL, pat.id, cur, true));
		}
		buttons.addAll(listNav("PATENT", "PATENT", View.PATENTS, cur, pages, total, "专利"));
		return new Page(View.PATENTS, "我的专利", null, cur, "PAPER", "§6我的专利", List.of(), List.of(), List.of(), buttons, View.MAIN, 0);
	}

	private static Page patentDetail(PluginState state, VerificationSchedule cfg, UUID viewer, String name, String patentId, int page) {
		Patent pat = patentId == null || state.patents == null ? null : state.patents.get(patentId);
		if (pat == null) {
			List<Button> buttons = new ArrayList<>();
			buttons.add(btn(45, "ARROW", "§7返回我的专利", Action.BACK, true, "返回专利列表"));
			buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
			return new Page(View.PATENT, "专利详情", patentId, page, "BARRIER", "§7专利不存在或已移除", List.of("该专利可能已被移除。", "点击返回查看最新专利列表。"), List.of(), List.of(), buttons, View.PATENTS, page);
		}
		List<ProductionCall> mine = sortedCalls(state, viewer);
		int myCalls = mine.size();
		boolean revoked = "REVOKED".equals(pat.reviewStatus);
		boolean canCall = !revoked && myCalls < CloudService.MAX_CALLS_PER_PLAYER;
		Workshop active = activeWorkshop(state, viewer);
		boolean canView = active == null;
		List<String> lore = new ArrayList<>();
		lore.add("专利编号：" + pat.id + (viewer.equals(pat.owner) ? " · 你的专利" : ""));
		lore.add("名称：" + (pat.name == null ? "未命名" : pat.name));
		lore.add(viewer.equals(pat.owner) ? "所有者：你自己" : "所有者：" + pat.owner);
		lore.add("来源工坊：" + (pat.sourceWorkshopId != null ? pat.sourceWorkshopId : pat.workshopId));
		lore.add("只读档案：" + (pat.archiveWorld == null ? "无" : pat.archiveWorld));
		lore.add("人工审核：" + reviewLabel(pat.reviewStatus, pat.manualReviewRequired));
		if (pat.manualReviewRequired && pat.manualReviewReason != null && !pat.manualReviewReason.isBlank()) lore.add("§c告警原因：" + pat.manualReviewReason);
		if (pat.reviewedBy != null && !pat.reviewedBy.isBlank()) lore.add("审核人：" + pat.reviewedBy + (pat.reviewNote == null || pat.reviewNote.isBlank() ? "" : " · 备注：" + pat.reviewNote) + (pat.reviewedAtMs > 0 ? " · 时间戳 " + pat.reviewedAtMs : ""));
		int vt = pat.verifyTotalMinutes;
		int vi = pat.verifyIntervalMinutes;
		if (vt > 0 && vi > 0) lore.add("验证记录：总 " + vt + " 分钟 · 每 " + vi + " 分钟采样 · 采样 " + pat.hourlySampleCount + " 次");
		else lore.add("验证记录：历史数据未记录总时长/间隔 · 采样 " + pat.hourlySampleCount + " 次");
		lore.add("§6产出速率（每小时）：§f" + formatRates(pat.outputsPerHour));
		lore.add("§6输入速率（每小时）：§f" + formatRates(pat.inputsPerHour));
		lore.add("§7速率口径：整个验证窗口总净变化折合每小时，不是每 " + (vi > 0 ? vi : cfg.intervalMinutes()) + " 分钟的增量");
		if (pat.hourlyMean != null && !pat.hourlyMean.isEmpty()) lore.add("折合每小时均值：" + pat.hourlyMean);
		if (pat.intervalMean != null) {
			for (var e : pat.intervalMean.entrySet()) {
				String key = e.getKey();
				String detail = keyDisplay(key) + "：每 " + (vi > 0 ? vi : cfg.intervalMinutes()) + " 分钟均值 " + e.getValue();
				if (pat.hourlyVariance != null && pat.hourlyVariance.containsKey(key)) detail += " · 方差 " + pat.hourlyVariance.get(key);
				if (pat.hourlyCv != null && pat.hourlyCv.containsKey(key)) detail += " · CV " + pat.hourlyCv.get(key);
				lore.add("间隔统计 " + detail);
			}
		}
		if (pat.intervalDeltas != null && !pat.intervalDeltas.isEmpty()) lore.add("各间隔净变化：" + pat.intervalDeltas);
		List<Button> buttons = new ArrayList<>();
		buttons.add(btn(20, "LIME_CONCRETE", "§a申请独立调用", Action.PATENT_CALL, canCall,
			canCall ? "占用一个调用名额（当前 " + myCalls + " / " + CloudService.MAX_CALLS_PER_PLAYER + " 台）" : revoked ? "该专利已被撤销（REVOKED），不能申请调用" : "调用名额已满（" + CloudService.MAX_CALLS_PER_PLAYER + " 台），请先删除不用的调用",
			canCall ? "生成独立的输入仓库与产出仓库，按全局小时结算" : "需要先处理已有调用后才能再申请",
			canCall ? "点击后立即创建；可在「我的机器」里投入库存与取出产物" : "点击不会执行任何操作"));
		buttons.add(btn(22, "ENDER_PEARL", "§b查看只读档案", Action.PATENT_VIEW, canView,
			canView ? "只读旁观工坊档案，不运行真实机器" : "你有进行中的设计 " + active.id + "，完成或放弃后才能查看档案",
			canView ? "使用独立临时档案角色，返回时恢复主服角色" : "此限制与原 /cloudmachine view 相同"));
		buttons.add(btn(45, "ARROW", "§7返回我的专利", Action.BACK, true, "返回专利列表"));
		buttons.add(btn(49, "COMPASS", "§7刷新状态", Action.REFRESH, true, "按最新业务状态刷新详情"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
		return new Page(View.PATENT, "专利详情", pat.id, page, firstOutputIcon(pat.outputsPerHour), "§b" + pat.id + " §7· §f" + (pat.name == null ? "" : pat.name), lore, List.of(), List.of(), buttons, View.PATENTS, page);
	}

	private static List<Button> callListButtons(List<ProductionCall> calls, UUID viewer, int cur, int pages) {
		List<Button> buttons = new ArrayList<>();
		int start = cur * PER_PAGE;
		for (int i = start; i < Math.min(calls.size(), start + PER_PAGE); i++) {
			ProductionCall c = calls.get(i);
			List<String> lore = new ArrayList<>();
			lore.add("调用编号：" + c.id + " · 专利：" + c.patentId);
			lore.add("状态：" + callState(c) + " · 上次结果：" + (c.lastStatus == null ? "NEW" : c.lastStatus));
			lore.add(capacityLine("输入仓库", total(c.inputStock), c.inputCapacity));
			lore.add(capacityLine("产出仓库", total(c.outputStock), c.outputCapacity));
			lore.add("已结算到全局小时：" + c.lastSettledHour);
			lore.add("§e点击管理调用与仓库 →");
			String icon = c.outputStock != null ? firstKeyIcon(c.outputStock) : firstKeyIcon(null);
			if ("PAPER".equals(icon)) icon = "CHEST";
			buttons.add(new Button(i - start, icon, "§e" + c.id + " §7· §f" + (c.name == null || c.name.isBlank() ? c.patentId : c.name), lore, Action.CALL_DETAIL, c.id, cur, true));
		}
		buttons.addAll(listNav("CALL", "CALL", View.CALLS, cur, pages, calls.size(), "调用"));
		return buttons;
	}

	private static String firstKeyIcon(Map<String, Long> stock) {
		if (stock != null) for (String key : stock.keySet()) return iconForItem(key);
		return "PAPER";
	}

	private static Page calls(PluginState state, VerificationSchedule cfg, UUID viewer, String name, int page) {
		List<ProductionCall> calls = sortedCalls(state, viewer);
		int total = calls.size();
		if (total == 0) {
			List<String> lore = List.of("你还没有专利调用。", "先到「我的专利」选一个专利，点击「申请独立调用」。", "每台调用有独立的输入仓库与产出仓库，每位玩家最多 " + CloudService.MAX_CALLS_PER_PLAYER + " 台。");
			List<Button> buttons = new ArrayList<>();
			buttons.add(btn(20, "PAPER", "§e前往我的专利", Action.OPEN_PATENTS, true, "打开专利列表，选一个专利申请调用"));
			buttons.add(btn(45, "ARROW", "§7返回主页面", Action.BACK, true, "返回云端机器主页面"));
			buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
			return new Page(View.CALLS, "我的机器", null, 0, "CHEST", "§7还没有专利调用", lore, List.of(), List.of(), buttons, View.MAIN, 0);
		}
		int pages = (total + PER_PAGE - 1) / PER_PAGE;
		int cur = clampPage(page, total);
		return new Page(View.CALLS, "我的机器", null, cur, "CHEST", "§6我的机器", List.of(), List.of(), List.of(), callListButtons(calls, viewer, cur, pages), View.MAIN, 0);
	}

	private static List<String> orderedKeys(Map<String, String> contract, Map<String, Long> stock) {
		Set<String> keys = new LinkedHashSet<>();
		if (contract != null) keys.addAll(contract.keySet());
		if (stock != null) keys.addAll(stock.keySet());
		return new ArrayList<>(keys);
	}

	private static void fillStocks(Patent pat, ProductionCall c, List<Stock> stocks) {
		List<String> inKeys = orderedKeys(pat == null ? null : pat.inputsPerHour, c.inputStock);
		List<String> outKeys = orderedKeys(pat == null ? null : pat.outputsPerHour, c.outputStock);
		int i = 0;
		for (String key : inKeys) { if (i >= MAX_STOCK_ICONS) break; stocks.add(new Stock(true, 11 + i, key, get(c.inputStock, key))); i++; }
		i = 0;
		for (String key : outKeys) { if (i >= MAX_STOCK_ICONS) break; stocks.add(new Stock(false, 29 + i, key, get(c.outputStock, key))); i++; }
	}

	private static List<String> overflowNote(Patent pat, ProductionCall c) {
		List<String> lore = new ArrayList<>();
		List<String> inKeys = orderedKeys(pat == null ? null : pat.inputsPerHour, c.inputStock);
		List<String> outKeys = orderedKeys(pat == null ? null : pat.outputsPerHour, c.outputStock);
		if (inKeys.size() > MAX_STOCK_ICONS) lore.add("另有 " + (inKeys.size() - MAX_STOCK_ICONS) + " 种输入：" + compactKeys(inKeys.subList(MAX_STOCK_ICONS, inKeys.size())));
		if (outKeys.size() > MAX_STOCK_ICONS) lore.add("另有 " + (outKeys.size() - MAX_STOCK_ICONS) + " 种产出：" + compactKeys(outKeys.subList(MAX_STOCK_ICONS, outKeys.size())));
		return lore;
	}

	private static String compactKeys(List<String> keys) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < keys.size(); i++) { if (i >= 8) { sb.append(" 等").append(keys.size()).append(" 种"); break; } if (i > 0) sb.append("、"); sb.append(keyDisplay(keys.get(i))); }
		return sb.toString();
	}

	private static Page callDetail(PluginState state, VerificationSchedule cfg, UUID viewer, String name, String callId, int page) {
		ProductionCall c = callId == null || state.calls == null ? null : state.calls.get(callId);
		if (c == null || !viewer.equals(c.owner)) {
			List<Button> buttons = new ArrayList<>();
			buttons.add(btn(45, "ARROW", "§7返回我的机器", Action.BACK, true, "返回调用列表"));
			buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
			String msg = c == null ? "调用不存在或已被删除" : "这不是你的调用，未执行任何操作";
			return new Page(View.CALL, "调用详情", callId, page, "BARRIER", "§c" + msg, List.of(msg, "界面不会显示或操作不属于你的仓库。"), List.of(), List.of(), buttons, View.CALLS, page);
		}
		Patent pat = state.patents == null || c.patentId == null ? null : state.patents.get(c.patentId);
		long usedIn = total(c.inputStock), usedOut = total(c.outputStock);
		List<String> lore = new ArrayList<>();
		lore.add("调用编号：" + c.id + " · 专利：" + c.patentId + (pat == null ? "（合约丢失）" : " · " + (pat.name == null ? "" : pat.name)));
		lore.add("状态：" + callState(c) + " · 上次结果：" + (c.lastStatus == null ? "NEW" : c.lastStatus) + (c.lastMessage == null || c.lastMessage.isBlank() ? "" : "（" + c.lastMessage + "）"));
		lore.add("已结算到全局小时：" + c.lastSettledHour + " · 每个全局小时结算一次，缺料/满仓不结算也不欠账");
		lore.add("§a输入仓库：§f" + usedIn + " / " + c.inputCapacity + " 件 · 剩余 " + Math.max(0, c.inputCapacity - usedIn) + " 件");
		lore.add("§6产出仓库：§f" + usedOut + " / " + c.outputCapacity + " 件 · 剩余 " + Math.max(0, c.outputCapacity - usedOut) + " 件");
		if (pat != null) {
			lore.add("§7合约输入速率（每小时）：" + formatRates(pat.inputsPerHour));
			lore.add("§7合约产出速率（每小时）：" + formatRates(pat.outputsPerHour));
		} else lore.add("§c用于调用的专利合约丢失，无法继续投入或结算。");
		lore.addAll(overflowNote(pat, c));
		boolean hasInputs = pat != null && pat.inputsPerHour != null && !pat.inputsPerHour.isEmpty();
		boolean canStock = pat != null && hasInputs && usedIn < c.inputCapacity;
		boolean canTake = usedOut > 0;
		boolean canStop = c.running || !"STOPPED".equals(c.lastStatus);
		boolean canDelete = usedIn == 0 && usedOut == 0;
		List<Button> buttons = new ArrayList<>();
		buttons.add(btn(19, "HOPPER", "§a投入库存", Action.CALL_STOCK, canStock,
			canStock ? "把背包里本合约允许的输入物存入输入仓库" : pat == null ? "专利合约丢失，无法投入" : !hasInputs ? "该机器不需要输入物，无需投入" : "输入仓库已满（" + usedIn + " / " + c.inputCapacity + "），等待结算消耗后再投入",
			canStock ? "只收合约列出的输入物品，受容量上限限制；只移动允许的物品" : "点击不会移动任何物品"));
		buttons.add(btn(21, "CHEST_MINECART", "§6取出产物", Action.CALL_TAKE, canTake,
			canTake ? "把产出仓库里的产物放进你的背包（当前 " + usedOut + " 件）" : "产出仓库为空，暂无可领取产物",
			canTake ? "背包放不下的部分保留在仓库，不会丢失物品" : "点击不会移动任何物品"));
		if (c.running) {
			buttons.add(btn(23, "YELLOW_DYE", "§e暂停调用", Action.CALL_PAUSE, true,
				"暂停后不参与全局小时结算，不消耗输入也不产出", "已结算小时与仓库保持不动，恢复后不补发暂停期间的小时"));
		} else {
			buttons.add(btn(23, "LIME_DYE", "§a继续调用", Action.CALL_RESUME, true,
				"从下一个全局小时开始重新结算", "暂停/停止期间错过的小时不补发，仓库与已结算小时保持不动"));
		}
		buttons.add(btn(25, "RED_CONCRETE", "§c停止调用", Action.CALL_STOP_ASK, canStop,
			canStop ? "打开二次确认，不会立即停止" : "调用已经停止，无需重复停止",
			canStop ? "停止后不再自动结算；仓库与产物保留可取出" : "如需重新启用请先点「继续调用」"));
		buttons.add(btn(38, "BARRIER", "§4永久删除调用", Action.CALL_DELETE_ASK, canDelete,
			canDelete ? "打开二次确认，永久移除该调用（输入/产出仓库须为空）" : "仓库仍有物品（输入 " + usedIn + " 件 / 产出 " + usedOut + " 件），清空后才能删除",
			canDelete ? "调用编号、进度与仓库状态都会删除，不可恢复" : "输入仓由结算消耗、产出请先取出"));
		buttons.add(btn(42, "COMPASS", "§7刷新状态", Action.REFRESH, true, "按最新业务状态刷新详情"));
		buttons.add(btn(45, "ARROW", "§7返回我的机器", Action.BACK, true, "返回调用列表"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面"));
		List<Stock> stocks = new ArrayList<>();
		fillStocks(pat, c, stocks);
		List<Capacity> caps = capacities(new Capacity(true, 10, usedIn, c.inputCapacity), new Capacity(false, 28, usedOut, c.outputCapacity));
		return new Page(View.CALL, "调用详情", c.id, page, "CHEST", "§e" + c.id + " §7· §f" + (c.name == null || c.name.isBlank() ? c.patentId : c.name), lore, caps, stocks, buttons, View.CALLS, page);
	}

	private static Page callStopAsk(PluginState state, VerificationSchedule cfg, UUID viewer, String name, String callId, int page) {
		ProductionCall c = callId == null || state.calls == null ? null : state.calls.get(callId);
		boolean owned = c != null && viewer.equals(c.owner);
		boolean can = owned && (c.running || !"STOPPED".equals(c.lastStatus));
		List<String> lore = new ArrayList<>();
		if (c == null) lore.add("调用不存在或已被删除。");
		else if (!owned) lore.add("这不是你的调用，不能停止。");
		else lore.add("将要停止：" + c.id + "（" + callState(c) + "）");
		lore.add("停止后该调用不再自动结算，已结算小时、输入/产出仓库与产物的余数都会保留。");
		lore.add("之后仍可取出产物；停止期间错过的小时不补发。");
		lore.add("§7点击确认前会再次校验所有权与最新状态。");
		List<Button> buttons = new ArrayList<>();
		buttons.add(new Button(20, "RED_CONCRETE", "§c确认停止调用", List.of(can ? "立即将 " + c.id + " 设为停止" : "该调用不可重复停止"), Action.CALL_STOP_YES, owned ? c.id : null, page, can));
		buttons.add(btn(24, "BARRIER", "§a取消，返回调用详情", Action.BACK, true, "不改变调用状态，返回调用详情"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面，不执行停止"));
		return new Page(View.CALL_STOP_ASK, "确认停止调用", owned ? c.id : null, page, "RED_CONCRETE", "§c确认停止调用 " + (owned ? c.id : ""), lore, List.of(), List.of(), buttons, View.CALL, page);
	}

	private static Page callDeleteAsk(PluginState state, VerificationSchedule cfg, UUID viewer, String name, String callId, int page) {
		ProductionCall c = callId == null || state.calls == null ? null : state.calls.get(callId);
		boolean owned = c != null && viewer.equals(c.owner);
		long usedIn = owned ? total(c.inputStock) : 0, usedOut = owned ? total(c.outputStock) : 0;
		boolean empty = usedIn == 0 && usedOut == 0;
		boolean can = owned && empty;
		List<String> lore = new ArrayList<>();
		if (c == null) lore.add("调用不存在或已被删除。");
		else if (!owned) lore.add("这不是你的调用，不能删除。");
		else { lore.add("将要永久删除：" + c.id); lore.add("输入仓库：" + usedIn + " 件 · 产出仓库：" + usedOut + " 件"); }
		lore.add("§c删除不可恢复：调用编号、已结算进度、仓库与余数都会永久移除。");
		lore.add(empty ? "两个仓库都为空，可以删除。" : "§c两个仓库必须都为空才能删除（请先取出产物，等待输入被结算消耗）。");
		lore.add("§7点击确认前会再次校验所有权与两仓是否为空。");
		List<Button> buttons = new ArrayList<>();
		buttons.add(new Button(20, "LAVA_BUCKET", "§c确认永久删除调用", List.of(can ? "立即永久删除调用 " + c.id : "仓库仍有物品或调用已不可用，不能删除"), Action.CALL_DELETE_YES, owned ? c.id : null, page, can));
		buttons.add(btn(24, "BARRIER", "§a取消，返回调用详情", Action.BACK, true, "不删除调用，返回调用详情"));
		buttons.add(btn(53, "BARRIER", "§7关闭", Action.CLOSE, true, "关闭界面，不执行删除"));
		return new Page(View.CALL_DELETE_ASK, "确认永久删除调用", owned ? c.id : null, page, "LAVA_BUCKET", "§c确认永久删除调用 " + (owned ? c.id : ""), lore, List.of(), List.of(), buttons, View.CALL, page);
	}
	/** 点击判定：渲染之后业务状态可能变化，点击时必须用最新页面重新核对按钮是否仍存在且可执行。 */
	public enum ClickDecision { EXECUTE, DISABLED, STALE }

	public record ClickCheck(ClickDecision decision, Button current, String reason) {}

	public static ClickCheck checkClick(Page fresh, Action action, String targetId) {
		if (fresh == null || action == null) return new ClickCheck(ClickDecision.STALE, null, "当前状态已变化，已刷新界面。");
		for (Button b : fresh.buttons()) {
			if (b.action() != action) continue;
			if (targetId != null && !targetId.equals(b.targetId())) continue;
			if (!b.enabled()) return new ClickCheck(ClickDecision.DISABLED, b, "无法执行：" + plainLore(b.lore()));
			return new ClickCheck(ClickDecision.EXECUTE, b, null);
		}
		return new ClickCheck(ClickDecision.STALE, null, "当前状态已变化，已刷新界面。");
	}

	private static String plainLore(List<String> lore) {
		StringBuilder sb = new StringBuilder();
		for (String line : lore) {
			String text = line == null ? "" : line.replaceAll("§.", "").trim();
			if (text.isEmpty()) continue;
			if (sb.length() > 0) sb.append(" ");
			sb.append(text);
		}
		return sb.toString();
	}

}