package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsService;
import com.xiyuan.plugmc.news.api.NewsWeek;
import com.xiyuan.plugmc.news.api.FinanceItem;
import com.xiyuan.plugmc.news.api.FinanceNewsSource;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** 服务器新闻（周报）插件入口：每周结算矿物开采与农作物产量，提供只读 API、命令和菜单界面。 */
public final class NewsPlugin extends JavaPlugin implements NewsService, CommandExecutor, TabCompleter, Listener {
	private final Object lock = new Object();
	private volatile NewsLedger ledger;
	private volatile NewsStore store;
	private volatile ZoneId zone;
	private volatile NewsGui gui;
	private volatile long saveIntervalMillis;
	private volatile long lastSaveMillis;
	private volatile long lastListenerErrorLog;
	private volatile boolean lastListenerErrorLogged;
	private volatile NewsApi api;
	private volatile boolean financeSourceMissingLogged;
	private BukkitTask ticker;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		String zoneName = getConfig().getString("zone", "Asia/Shanghai");
		try {
			zone = ZoneId.of(zoneName == null ? "Asia/Shanghai" : zoneName.trim());
		} catch (RuntimeException exception) {
			getLogger().severe("config.yml 的 zone 无效：" + zoneName + "，改用 Asia/Shanghai");
			zone = ZoneId.of("Asia/Shanghai");
		}
		saveIntervalMillis = Math.max(5, getConfig().getLong("save-interval-seconds", 60)) * 1000L;
		store = new NewsStore(this);
		synchronized (lock) {
			ledger = store.load(zone);
			rollAndSaveLocked(System.currentTimeMillis());
		}
		gui = new NewsGui(this);
		getServer().getPluginManager().registerEvents(new NewsListener(this), this);
		getServer().getPluginManager().registerEvents(this, this);
		var command = getCommand("news");
		if (command != null) {
			command.setExecutor(this);
			command.setTabCompleter(this);
		}
		api = new NewsApi();
		getServer().getServicesManager().register(NewsService.class, api, this, ServicePriority.Normal);
		ticker = getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L * 30);
		NewsIssue preview = currentPreview();
		getLogger().info("服务器新闻 已启用（时区 " + zone + "，本周 " + preview.week().key()
			+ "，已发布 " + publishedCount() + " 期）");
	}

	@Override
	public void onDisable() {
		if (ticker != null) {
			ticker.cancel();
			ticker = null;
		}
		if (api != null) {
			getServer().getServicesManager().unregister(NewsService.class, api);
			api = null;
		}
		synchronized (lock) {
			if (ledger != null && store != null) {
				rollAndSaveLocked(System.currentTimeMillis());
			}
		}
	}

	private void tick() {
		long now = System.currentTimeMillis();
		boolean rolled = false;
		synchronized (lock) {
			if (ledger == null) {
				return;
			}
			if (ledger.rollIfDue(now, zone)) {
				rolled = true;
				NewsIssue latest = ledger.recent(1).isEmpty() ? null : ledger.recent(1).get(0);
				getLogger().info("已结算并发布周报" + (latest == null ? "" : "：" + latest.week().key()));
				store.save(ledger);
				lastSaveMillis = now;
			} else if (now - lastSaveMillis >= saveIntervalMillis) {
				store.save(ledger);
				lastSaveMillis = now;
			}
		}
		// 财经新闻快照在锁外生成（只读跨插件调用），再回锁内写入；旧的不带财经的快照在数据源可用后自动补齐
		if (rolled || now - lastFinanceBackfillAt >= 60_000L) {
			if (backfillFinance(now)) {
				synchronized (lock) {
					store.save(ledger);
					lastSaveMillis = System.currentTimeMillis();
				}
			}
		}
	}

	private void rollAndSaveLocked(long now) {
		ledger.rollIfDue(now, zone);
		store.save(ledger);
		lastSaveMillis = now;
	}

	// ==================== 财经新闻（只读数据源） ====================

	/** 最近一次尝试补齐历史财经快照的时间。 */
	private volatile long lastFinanceBackfillAt;

	/** 通过 ServicesManager 取当前可用的财经数据源（stocks 插件提供）；没有时返回 null。 */
	private FinanceNewsSource financeSource() {
		try {
			return getServer().getServicesManager().load(FinanceNewsSource.class);
		} catch (RuntimeException exception) {
			return null;
		}
	}

	/** 给指定周生成财经新闻（只读调用数据源；失败只记一次警告，不影响周报）。 */
	private List<FinanceItem> financeForWeek(NewsWeek week) {
		FinanceNewsSource source = financeSource();
		if (source == null) {
			if (!financeSourceMissingLogged) {
				financeSourceMissingLogged = true;
				getLogger().info("财经新闻数据源（虚拟公司交易所 stocks）尚未启用：财经板块暂显示「暂不可用」，启用后会自动补上");
			}
			return List.of();
		}
		try {
			LocalDate from = week.startDate();
			LocalDate to = week.endDate();
			List<FinanceItem> items = source.financeNews(from, to);
			return items == null ? List.of() : items;
		} catch (RuntimeException exception) {
			getLogger().warning("生成财经新闻失败（不影响周报）：" + exception);
			return List.of();
		}
	}

	/** 实时预览附带的财经新闻（当前周）。 */
	List<FinanceItem> currentFinance() {
		return financeForWeek(currentWeek());
	}

	/** 为已发布但还没有财经内容的往期周报补一份快照（数据可回溯到 stocks 的日 K 线）。 */
	private boolean backfillFinance(long now) {
		lastFinanceBackfillAt = now;
		if (financeSource() == null) {
			return false;
		}
		List<NewsIssue> missing = new ArrayList<>();
		synchronized (lock) {
			if (ledger == null) {
				return false;
			}
			for (NewsIssue issue : ledger.publishedIssues()) {
				if (issue.finance().isEmpty()) {
					missing.add(issue);
				}
			}
		}
		List<String> keys = new ArrayList<>();
		List<List<FinanceItem>> generated = new ArrayList<>();
		for (NewsIssue issue : missing) {
			List<FinanceItem> items = financeForWeek(issue.week());
			if (!items.isEmpty()) {
				keys.add(issue.week().key());
				generated.add(items);
			}
		}
		if (keys.isEmpty()) {
			return false;
		}
		boolean changed = false;
		synchronized (lock) {
			for (int index = 0; index < keys.size(); index++) {
				changed |= ledger.updateFinance(keys.get(index), generated.get(index));
			}
		}
		return changed;
	}

	void recordMineral(String material, long amount) {
		record(() -> ledger.addMineral(material, amount));
	}

	void recordCrop(String produce, long amount) {
		record(() -> ledger.addCrop(produce, amount));
	}

	private void record(Runnable mutation) {
		synchronized (lock) {
			if (ledger == null) {
				return;
			}
			ledger.rollIfDue(System.currentTimeMillis(), zone);
			mutation.run();
		}
	}

	void reportListenerError(String event, RuntimeException exception) {
		long now = System.currentTimeMillis();
		if (!lastListenerErrorLogged || now - lastListenerErrorLog > 60_000L) {
			lastListenerErrorLogged = true;
			lastListenerErrorLog = now;
			getLogger().warning("统计事件处理失败（不影响玩家游戏，后续同类错误 60 秒内不重复打印）" + event + ": " + exception);
		}
	}

	ZoneId zone() {
		return zone;
	}

	boolean serverMenuAvailable() {
		return getServer().getPluginManager().isPluginEnabled("server-menu");
	}

	NewsIssue previewFor(String weekKey) {
		NewsIssue base;
		synchronized (lock) {
			if (weekKey == null || !weekKey.equals(ledger.currentWeek().key())) {
				return null;
			}
			base = ledger.preview(zone);
		}
		return withFinance(base);
	}

	/** 给当前周实时预览附上实时生成的财经新闻（锁外调用数据源）。 */
	private NewsIssue withFinance(NewsIssue base) {
		if (base == null || financeSource() == null) {
			return base;
		}
		List<FinanceItem> finance = financeForWeek(base.week());
		return finance.isEmpty() ? base : base.withFinance(finance);
	}

	NewsIssue findPublished(String weekKey) {
		synchronized (lock) {
			return ledger.publishedFor(weekKey);
		}
	}

	NewsIssue latestIssue() {
		synchronized (lock) {
			List<NewsIssue> recent = ledger.recent(1);
			return recent.isEmpty() ? null : recent.get(0);
		}
	}

	int publishedCount() {
		synchronized (lock) {
			return ledger.publishedIssues().size();
		}
	}

	/** 已发布的往期周报（旧→新）加上本周的实时预览。 */
	List<NewsIssue> timeline() {
		List<NewsIssue> result = new ArrayList<>();
		NewsWeek current;
		synchronized (lock) {
			result.addAll(ledger.publishedIssues());
			current = ledger.currentWeek();
		}
		NewsIssue preview = previewFor(current.key());
		if (preview != null) {
			result.add(preview);
		}
		return result;
	}

	/** 直接打开新闻首页（供 server-menu 子页使用）。 */
	public void openNews(Player player) {
		if (player == null) {
			return;
		}
		if (!player.hasPermission("news.use")) {
			player.sendMessage(NewsText.component("&c你没有权限查看服务器新闻。"));
			return;
		}
		gui.openDefault(player);
	}

	@EventHandler(priority = EventPriority.NORMAL)
	public void onInventoryClick(InventoryClickEvent event) {
		Inventory top = event.getView().getTopInventory();
		if (!(top.getHolder(false) instanceof NewsGui.Holder holder)) {
			return;
		}
		event.setCancelled(true);
		if (!(event.getWhoClicked() instanceof Player player) || event.getRawSlot() < 0
			|| event.getRawSlot() >= top.getSize()) {
			return;
		}
		if (!event.isLeftClick() && !event.isRightClick()) return;
		int slot = event.getRawSlot();
		getServer().getScheduler().runTask(this, () -> {
			if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder(false) == holder) {
				gui.handleClick(player, holder, slot);
			}
		});
	}

	@EventHandler(priority = EventPriority.NORMAL)
	public void onInventoryDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory().getHolder(false) instanceof NewsGui.Holder) {
			event.setCancelled(true);
		}
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!sender.hasPermission("news.use")) {
			sender.sendMessage(NewsText.component("&c你没有权限查看服务器新闻。"));
			return true;
		}
		if (args.length == 0) {
			if (sender instanceof Player player) {
				gui.openDefault(player);
			} else {
				sender.sendMessage(NewsText.component("&6服务器新闻 &7· 用法：/news preview|latest|week <周>|list|status"));
				NewsIssue latest = latestIssue();
				if (latest != null) {
					sender.sendMessage(NewsText.component(NewsFormat.chatReport(latest, zone, true, latest.finance())));
				} else {
					sender.sendMessage(NewsText.component("&7还没有已发布的周报，当前周正在实时统计。"));
				}
			}
			return true;
		}
		String sub = args[0].toLowerCase(Locale.ROOT);
		switch (sub) {
			case "help" -> sendHelp(sender);
			case "preview" -> {
				NewsIssue preview = currentPreview();
				sender.sendMessage(NewsText.component(NewsFormat.chatReport(preview, zone, true, preview.finance())));
			}
			case "latest" -> {
				NewsIssue latest = latestIssue();
				if (latest == null) {
					sender.sendMessage(NewsText.component("&7还没有已发布的周报；输入 &e/news preview &7查看本周实时数据。"));
					return true;
				}
				sender.sendMessage(NewsText.component(NewsFormat.chatReport(latest, zone, true, latest.finance())));
			}
			case "week" -> {
				if (args.length < 2) {
					sender.sendMessage(NewsText.component("&c用法：/news week <2026-W50 或 周一日期 2026-12-07>"));
					return true;
				}
				Optional<NewsWeek> parsed = NewsWeek.parse(args[1]);
				if (parsed.isEmpty()) {
					sender.sendMessage(NewsText.component("&c周次格式无效：" + args[1] + "，示例：2026-W50 或 2026-12-07（周一）"));
					return true;
				}
				NewsWeek week = parsed.get();
				NewsIssue issue = findPublished(week.key());
				if (issue == null && week.key().equals(currentWeek().key())) {
					issue = currentPreview();
				}
				if (issue == null) {
					sender.sendMessage(NewsText.component("&7没有找到 &e" + week.key() + " &7的周报（未发布或服务器当时未记录）。"));
					return true;
				}
				sender.sendMessage(NewsText.component(NewsFormat.chatReport(issue, zone, true, issue.finance())));
			}
			case "list" -> sendList(sender);
			case "finance-menu" -> {
				if (sender instanceof Player player) gui.openFinance(player, currentWeek().key(), true, 0);
			}
			case "finance" -> sendFinance(sender, args);
			case "status" -> {
				if (!sender.hasPermission("news.admin")) {
					sender.sendMessage(NewsText.component("&c你没有权限查看新闻统计状态。"));
					return true;
				}
				sendStatus(sender);
			}
			default -> {
				sender.sendMessage(NewsText.component("&c未知子命令：" + args[0] + "。输入 &e/news help &c查看用法。"));
			}
		}
		return true;
	}

	private void sendHelp(CommandSender sender) {
		sender.sendMessage(NewsText.component(""));
		sender.sendMessage(NewsText.component("&6服务器新闻 &7· 每周一自动结算上一周"));
		sender.sendMessage(NewsText.component("&e/news &7打开新闻界面（从菜单「服务器新闻」也可进入）"));
		sender.sendMessage(NewsText.component("&e/news preview &7查看本周实时统计"));
		sender.sendMessage(NewsText.component("&e/news latest &7最新一期已发布的周报"));
		sender.sendMessage(NewsText.component("&e/news week <周> &7查看指定周，如 2026-W50 或周一日期 2026-12-07"));
		sender.sendMessage(NewsText.component("&e/news finance [周] &7聊天栏查看财经新闻（默认本周实时，可按周查看快照）"));
		sender.sendMessage(NewsText.component("&e/news list &7最近 8 期已发布的周报"));
		sender.sendMessage(NewsText.component("&e/news status &7采集状态、周界与数据文件路径（管理员）"));
		sender.sendMessage(NewsText.component("&7口径：矿物按玩家挖掉的矿石方块数量（块）；农作物按实际收获的产物数量（个）。"));
		sender.sendMessage(NewsText.component("&7只统计生存模式；创造/旁观、自动生成掉落、漏斗/命令/交易等不计数。"));
		sender.sendMessage(NewsText.component("&7财经新闻：由虚拟公司交易所的真实行情、经营与分红数据自动生成（行情综述/公司新闻/分红公告）。"));
	}

	private void sendFinance(CommandSender sender, String[] args) {
		if (args.length >= 2) {
			Optional<NewsWeek> parsed = NewsWeek.parse(args[1]);
			if (parsed.isEmpty()) {
				sender.sendMessage(NewsText.component("&c周次格式无效：" + args[1] + "，示例：2026-W50 或 2026-12-07（周一）"));
				return;
			}
			NewsWeek week = parsed.get();
			NewsIssue issue = findPublished(week.key());
			if (issue == null && week.key().equals(currentWeek().key())) {
				issue = currentPreview();
			}
			if (issue == null) {
				sender.sendMessage(NewsText.component("&7没有找到 &e" + week.key() + " &7的周报；财经新闻随周报一起发布。"));
				return;
			}
			sender.sendMessage(NewsText.component(NewsFormat.financeReport(issue.week().key() + (issue.published() ? "" : " · 本周实时"), issue.finance())));
			return;
		}
		NewsIssue preview = currentPreview();
		sender.sendMessage(NewsText.component(NewsFormat.financeReport(preview.week().key() + " · 本周实时", preview.finance())));
	}

	private void sendList(CommandSender sender) {
		List<NewsIssue> recent = recentPublished(8);
		if (recent.isEmpty()) {
			sender.sendMessage(NewsText.component("&7还没有已发布的周报。"));
			return;
		}
		sender.sendMessage(NewsText.component("&6服务器新闻 &7· 最近 " + recent.size() + " 期"));
		for (NewsIssue issue : recent) {
			sender.sendMessage(NewsText.component("&e" + issue.week().key() + " &7" + NewsFormat.range(issue.week())
				+ " &8| &7矿物 &f" + issue.total(NewsLedger.MINERALS) + " 块 &8| &7农作物 &f"
				+ issue.total(NewsLedger.CROPS) + " 个" + (issue.complete() ? "" : " &e（数据不完整）")));
			sender.sendMessage(NewsText.component("  &7财经新闻 &f" + issue.finance().size() + " 条 &8| &e/news finance " + issue.week().key()));
		}
	}

	private void sendStatus(CommandSender sender) {
		synchronized (lock) {
			List<NewsIssue> published = ledger.publishedIssues();
			sender.sendMessage(NewsText.component("&6服务器新闻状态"));
			sender.sendMessage(NewsText.component("&7时区：&f" + zone + " &8（周一 00:00 为周界）"));
			sender.sendMessage(NewsText.component("&7当前周：&f" + ledger.currentWeek().key() + " &8("
				+ NewsFormat.range(ledger.currentWeek()) + ")"));
			sender.sendMessage(NewsText.component("&7开始采集：&f" + NewsFormat.time(ledger.trackedSince(), zone)));
			sender.sendMessage(NewsText.component("&7本周矿物：&f" + ledger.currentMinerals().size()
				+ " 种，已发布：&f" + published.size() + " 期"));
			FinanceNewsSource source = financeSource();
			long withFinance = published.stream().filter(issue -> !issue.finance().isEmpty()).count();
			sender.sendMessage(NewsText.component("&7财经新闻数据源：&f"
				+ (source == null ? "不可用（stocks 未启用）" : "虚拟公司交易所")
				+ " &8| &7已发布快照带财经：&f" + withFinance + "/" + published.size()));
			sender.sendMessage(NewsText.component("&7数据文件：&f" + store.path() + " &8（上次保存 "
				+ NewsFormat.time(lastSaveMillis, zone) + "）"));
			if (published.isEmpty()) {
				sender.sendMessage(NewsText.component("&7下一期将由 \"" + ledger.currentWeek().key() + "\" 结算"));
			} else {
				sender.sendMessage(NewsText.component("&7最近一期：&f" + published.get(published.size() - 1).week().key()));
			}
		}
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		if (args.length == 1) {
			List<String> options = new ArrayList<>(List.of("help", "preview", "latest", "week", "finance", "list", "status"));
			return options.stream().filter(option -> option.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
		}
		if (args.length == 2 && (args[0].equalsIgnoreCase("week") || args[0].equalsIgnoreCase("finance"))) {
			List<String> keys = new ArrayList<>();
			for (NewsIssue issue : recentPublished(12)) {
				keys.add(issue.week().key());
			}
			keys.add(currentWeek().key());
			return keys.stream().filter(key -> key.startsWith(args[1].toUpperCase(Locale.ROOT))).toList();
		}
		return List.of();
	}

	// ---- NewsService（公开只读 API）----

	@Override
	public NewsWeek currentWeek() {
		synchronized (lock) {
			return ledger.currentWeek();
		}
	}

	@Override
	public NewsIssue currentPreview() {
		NewsIssue base;
		synchronized (lock) {
			// 注意：不在持有 lock 时回调数据源（跨插件只读调用，避免锁顺序问题）
			base = ledger.preview(zone);
		}
		return withFinance(base);
	}

	@Override
	public Optional<NewsIssue> latestPublished() {
		return Optional.ofNullable(latestIssue());
	}

	@Override
	public Optional<NewsIssue> publishedFor(String weekKey) {
		if (weekKey == null) {
			return Optional.empty();
		}
		Optional<NewsWeek> parsed = NewsWeek.parse(weekKey);
		if (parsed.isEmpty()) {
			return Optional.empty();
		}
		synchronized (lock) {
			return Optional.ofNullable(ledger.publishedFor(parsed.get().key()));
		}
	}

	@Override
	public List<NewsIssue> recentPublished(int limit) {
		if (limit <= 0) {
			return List.of();
		}
		synchronized (lock) {
			return ledger.recent(limit);
		}
	}

	@Override
	public long trackedSince() {
		synchronized (lock) {
			return ledger.trackedSince();
		}
	}

	/** 注册到 ServicesManager 的稳定 API 对象；与插件对象分开，避免外部强制转换到插件。 */
	private final class NewsApi implements NewsService {
		@Override
		public NewsWeek currentWeek() {
			return NewsPlugin.this.currentWeek();
		}

		@Override
		public NewsIssue currentPreview() {
			return NewsPlugin.this.currentPreview();
		}

		@Override
		public Optional<NewsIssue> latestPublished() {
			NewsIssue latest = NewsPlugin.this.latestIssue();
			return Optional.ofNullable(latest);
		}

		@Override
		public Optional<NewsIssue> publishedFor(String weekKey) {
			return NewsPlugin.this.publishedFor(weekKey);
		}

		@Override
		public List<NewsIssue> recentPublished(int limit) {
			return NewsPlugin.this.recentPublished(limit);
		}

		@Override
		public long trackedSince() {
			return NewsPlugin.this.trackedSince();
		}
	}
}
