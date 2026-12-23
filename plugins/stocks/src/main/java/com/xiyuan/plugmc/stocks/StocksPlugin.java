package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.economy.api.EconomyTransactionEvent;
import com.xiyuan.plugmc.economy.api.MerchantAccountService;
import com.xiyuan.plugmc.news.api.FinanceNewsSource;
import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsService;
import com.xiyuan.plugmc.news.api.NewsStat;
import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.KlineBar;
import com.xiyuan.plugmc.stocks.core.MarketConfig;
import com.xiyuan.plugmc.stocks.core.MarketEngine;
import com.xiyuan.plugmc.stocks.core.MarketState;
import com.xiyuan.plugmc.stocks.core.Money;
import com.xiyuan.plugmc.stocks.core.PlayerAccount;
import com.xiyuan.plugmc.stocks.core.Stake;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 虚拟公司交易所主插件：持有配置、状态、核心引擎、GUI 与定时任务。
 * 所有状态修改在主线程同步完成；保存走 StockStore（原子替换 + 备份）。
 */
public final class StocksPlugin extends JavaPlugin {
	private static final long SAVE_INTERVAL_TICKS = 20L * 30;

	private StockConfig.Loaded loaded;
	private StockStore store;
	private MarketEngine engine;
	private StockGui gui;
	private StockChat chat;
	private EconomyService economy;
	private MerchantAccountService merchant;
	private volatile String newsWeekKey = "";
	private BukkitTask ticker;
	private BukkitTask saveTask;
	private long lastSaveAt;
	private boolean newsAvailable;
	private FinanceNewsSource financeNewsSource;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		try {
			economy = Bukkit.getServicesManager().load(EconomyService.class);
			merchant = Bukkit.getServicesManager().load(MerchantAccountService.class);
			if (economy == null || merchant == null) {
				throw new IllegalStateException("economy 的 EconomyService / MerchantAccountService 未注册，请确认 economy >= 1.0.0 已启用");
			}
			loaded = StockConfig.load(getConfig(), economy.getDecimalPlaces());
			store = new StockStore(getDataFolder().toPath(), getLogger());
			MarketState state = store.load();
			MarketEngine engine = new MarketEngine(loaded.market(), loaded.companies(), state, new EconomyClearing(merchant), "exchange:stocks:");
			this.engine = engine;
			long now = System.currentTimeMillis();
			List<String> opened = engine.bootstrap(now);
			for (String code : opened) {
				CompanySpec spec = engine.spec(code);
				getLogger().info("做市专户开户: account=" + engine.accountKey(code) + " 启动资金="
					+ engine.quote(code).cash().toPlainString() + " 金币（" + spec.name() + "，仅首次发放）");
			}
			// 宕机/停机期间错过的结算：启动只补结算一次，不按离线周期重复扣
			if (loaded.autoSettle() && state.nextSettlementAt > 0 && now >= state.nextSettlementAt) {
				getLogger().info("检测到停机期间错过的营业周期，启动补结算一次");
				settleNow(now);
			}
			store.save(state);
			lastSaveAt = now;

			chat = new StockChat(this, engine, economy);
			gui = new StockGui(this, engine, economy, chat);
			getServer().getPluginManager().registerEvents(new StockListener(this), this);
			getServer().getPluginManager().registerEvents(gui, this);
			StockCommand command = new StockCommand(this, engine, gui, chat, economy);
			if (getCommand("stock") != null) {
				getCommand("stock").setExecutor(command);
				getCommand("stock").setTabCompleter(command);
			}
			// news 模块的实时预览：先记基线（插件启动前的产量不算给公司），之后轮询增量
			newsAvailable = Bukkit.getServicesManager().load(NewsService.class) != null;
			if (newsAvailable) {
				seedNewsBaseline(now);
			}
			ticker = getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
			saveTask = getServer().getScheduler().runTaskTimer(this, this::saveQuietly, SAVE_INTERVAL_TICKS, SAVE_INTERVAL_TICKS);
			StockApi api = new StockApi(this);
			getServer().getServicesManager().register(StockMenuService.class, api, this, ServicePriority.Normal);
			// 财经新闻数据源：news 插件的「财经新闻」板块只读调用，数据全部来自真实行情/经营/分红状态
			financeNewsSource = new StockFinanceNews(engine, this::itemName);
			getServer().getServicesManager().register(FinanceNewsSource.class, financeNewsSource, this, ServicePriority.Normal);
			getLogger().info("虚拟公司交易所 已启用（" + engine.specs().size() + " 家公司，下次结算 "
				+ java.time.Instant.ofEpochMilli(state.nextSettlementAt).atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDateTime() + "）");
		} catch (RuntimeException exception) {
			getLogger().severe("虚拟公司交易所启动失败：" + exception.getMessage());
			throw exception;
		}
	}

	@Override
	public void onDisable() {
		if (ticker != null) {
			ticker.cancel();
			ticker = null;
		}
		if (saveTask != null) {
			saveTask.cancel();
			saveTask = null;
		}
		if (engine != null && store != null) {
			try {
				store.save(engine.state());
			} catch (RuntimeException exception) {
				getLogger().warning("停用时保存 state.json 失败：" + exception.getMessage());
			}
		}
		if (gui != null) {
			gui.closeAll();
		}
		if (financeNewsSource != null) {
			getServer().getServicesManager().unregister(FinanceNewsSource.class, financeNewsSource);
			financeNewsSource = null;
		}
	}

	MarketEngine engine() {
		return engine;
	}

	StockConfig.Loaded loaded() {
		return loaded;
	}

	StockStore store() {
		return store;
	}

	EconomyService economy() {
		return economy;
	}

	/** 管理部门热重载：只应用运行时参数与事件单价，结构变更提示重启。 */
	void applyReload(StockConfig.Loaded fresh) {
		engine.applyReload(fresh.market(), fresh.companies());
		this.loaded = fresh;
	}

	StockGui gui() {
		return gui;
	}

	StockChat chat() {
		return chat;
	}

	boolean newsAvailable() {
		return newsAvailable;
	}

	void saveNow() {
		store.save(engine.state());
		lastSaveAt = System.currentTimeMillis();
	}

	private void saveQuietly() {
		try {
			saveNow();
		} catch (RuntimeException exception) {
			getLogger().warning("定时保存 state.json 失败：" + exception.getMessage());
		}
	}

	// ==================== 定时任务 ====================

	private void tick() {
		long now = System.currentTimeMillis();
		try {
			if (newsAvailable) {
				pollNews(now);
			}
			if (loaded.autoSettle() && now >= engine.state().nextSettlementAt) {
				settleNow(now);
			}
			// 在线玩家有待领分红时，定期尝试补发到背包（满了就继续留着）
			for (Player player : Bukkit.getOnlinePlayers()) {
				if (engine.pendingTotal(player.getUniqueId()) > 0 && player.getOpenInventory().getTopInventory().getHolder(false) instanceof StockGui.Holder) {
					// 只提示，不打断正在看的界面；实际领取由 claim 按钮触发
				}
			}
		} catch (RuntimeException exception) {
			getLogger().warning("交易所定时任务异常：" + exception.getMessage());
		}
		if (now - lastSaveAt >= 30_000L) {
			saveQuietly();
		}
	}

	/**
	 * 启动时和 news 对齐基线：state 里保存的已计入量才是基线（首次启动=当前 news 累计值，
	 * 插件启用前的产量不计入公司）；重启后只把“重启期间新增的量”补计一次，绝不重复计入。
	 */
	private void seedNewsBaseline(long now) {
		NewsService news = Bukkit.getServicesManager().load(NewsService.class);
		if (news == null) {
			newsAvailable = false;
			return;
		}
		NewsIssue preview = news.currentPreview();
		if (preview == null) {
			return;
		}
		String week = preview.week().key();
		MarketState state = engine.state();
		Map<String, Long> minerals = collect(preview, "minerals");
		Map<String, Long> crops = collect(preview, "crops");
		if (state.newsWeek == null || state.newsWeek.isBlank()) {
			// 首次启用：以当前周报累计值为基线，之前的不算
			state.newsWeek = week;
			state.newsMinerals.clear();
			state.newsMinerals.putAll(minerals);
			state.newsCrops.clear();
			state.newsCrops.putAll(crops);
			newsWeekKey = week;
			return;
		}
		if (!week.equals(state.newsWeek)) {
			// 跨周（停机跨了周一）：旧基线作废，从当前 news 值重新开始，不追补上周
			state.newsWeek = week;
			state.newsMinerals.clear();
			state.newsMinerals.putAll(minerals);
			state.newsCrops.clear();
			state.newsCrops.putAll(crops);
			newsWeekKey = week;
			return;
		}
		// 同一周重启：补计停机期间的新增量，然后基线推进到当前值
		newsWeekKey = week;
		applyNewsDiff("MINE", "矿物", minerals, state.newsMinerals, now);
		applyNewsDiff("FARM", "作物", crops, state.newsCrops, now);
	}

	private Map<String, Long> collect(NewsIssue preview, String sectionId) {
		Map<String, Long> values = new LinkedHashMap<>();
		NewsSection section = preview.section(sectionId).orElse(null);
		if (section == null) {
			return values;
		}
		for (NewsStat stat : section.stats()) {
			values.put(stat.key(), stat.amount());
		}
		return values;
	}

	/** 轮询 news 实时预览：只把相对上次基线的新增量计入农业/矿业公司；跨周按新周重新累计。 */
	private void pollNews(long now) {
		NewsService news = Bukkit.getServicesManager().load(NewsService.class);
		if (news == null) {
			newsAvailable = false;
			return;
		}
		NewsIssue preview = news.currentPreview();
		if (preview == null) {
			return;
		}
		String week = preview.week().key();
		if (!week.equals(newsWeekKey)) {
			// 跨周：本周从 0 开始
			newsWeekKey = week;
			engine.state().newsWeek = week;
			engine.state().newsMinerals.clear();
			engine.state().newsCrops.clear();
		}
		// 每次直接和 news 当前周累计值比（news 是权威），不受自身基线丢失影响；
		// 以状态里保存的已计入量为基线，避免重启重复计入。
		Map<String, Long> minerals = collect(preview, "minerals");
		Map<String, Long> crops = collect(preview, "crops");
		applyNewsDiff("MINE", "矿物", minerals, engine.state().newsMinerals, now);
		applyNewsDiff("FARM", "作物", crops, engine.state().newsCrops, now);
	}

	private void applyNewsDiff(String code, String label, Map<String, Long> current, Map<String, Long> baseline, long now) {
		CompanySpec spec = engine.spec(code);
		if (spec == null) {
			return;
		}
		boolean changed = false;
		for (Map.Entry<String, Long> entry : current.entrySet()) {
			long nowAmount = entry.getValue() == null ? 0 : entry.getValue();
			long was = baseline.getOrDefault(entry.getKey(), 0L);
			if (nowAmount > was) {
				long delta = nowAmount - was;
				BigDecimal income = engine.recordOperatingIncome(code, null, entry.getKey(), delta, now);
				baseline.put(entry.getKey(), nowAmount);
				changed = true;
				if (income.signum() > 0) {
					engine.addFeed(code, label + "新增 " + delta + " × " + labelOf(code, entry.getKey()), income, now);
				}
			}
		}
		// 跨周或统计重置时基线可能高于当前值：以当前值为准
		for (String key : new ArrayList<>(baseline.keySet())) {
			if (!current.containsKey(key)) {
				baseline.remove(key);
				changed = true;
			}
		}
		if (changed) {
			engine.markPrice(code, now);
		}
	}

	private String labelOf(String code, String key) {
		try {
			Material material = Material.valueOf(key);
			String name = material.name();
			return name;
		} catch (RuntimeException ignored) {
			return key;
		}
	}

	// ==================== 结算 ====================

	/** 执行一次周期结算并发放实物；返回结果。 */
	MarketEngine.SettlementResult settleNow(long now) {
		MarketEngine.SettlementResult result = engine.settle(now);
		finishSettlement(result);
		return result;
	}

	/** 只结算一家公司并发放实物（管理用，不影响全局周期）。 */
	MarketEngine.SettlementResult settleCompanyNow(String code, long now) {
		MarketEngine.SettlementResult result = engine.settleCompany(code, now);
		finishSettlement(result);
		return result;
	}

	private void finishSettlement(MarketEngine.SettlementResult result) {
		grantDividends(result);
		saveNow();
		// 通知在线股东
		for (MarketEngine.Entitlement entitlement : result.entitled) {
			Player player = Bukkit.getPlayer(UUID.fromString(entitlement.playerId()));
			if (player == null || !player.isOnline()) continue;
			CompanySpec spec = engine.spec(entitlement.code());
			if (spec == null) continue;
			String itemName = itemName(spec.dividendItem());
			BigDecimal units = entitlement.units().setScale(2, RoundingMode.DOWN);
			player.sendMessage(StockText.component("&6[交易所] &e" + spec.name() + " &7本周期分红：你应得 &f" + units.toPlainString()
				+ " &7个 " + itemName + "（每满 1 个自动发放，零头累计到下次）"));
		}
		if (result.grants.isEmpty() && result.entitled.isEmpty()) {
			getLogger().info("营业周期结算完成：没有股东持股，全部分红池滚存");
		} else {
			getLogger().info("营业周期结算完成：应发 " + result.entitled.size() + " 笔，实物 " + result.distributed + "，滚存 " + result.carriedPool);
		}
	}

	/**
	 * 发放实物：给在线且背包放得下的玩家直接进背包（记已领），离线或放不下则保留 pendingItems 待领。
	 * 实物已记入 pendingItems，这里成功发出的只扣 pending、记 received。
	 */
	private void grantDividends(MarketEngine.SettlementResult result) {
		for (MarketEngine.Grant grant : result.grants) {
			Player player = Bukkit.getPlayer(UUID.fromString(grant.playerId()));
			if (player == null || !player.isOnline()) {
				continue;
			}
			Material material = Material.matchMaterial(grant.item());
			if (material == null) {
				continue;
			}
			// 逐件发放，放不下的保留 pending
			int delivered = 0;
			for (int i = 0; i < grant.count(); i++) {
				Map<Integer, ItemStack> leftover = player.getInventory().addItem(new ItemStack(material, 1));
				if (!leftover.isEmpty()) {
					break;
				}
				delivered++;
			}
			if (delivered > 0) {
				engine.markClaimed(UUID.fromString(grant.playerId()), grant.code(), grant.item(), delivered);
				player.sendMessage(StockText.component("&a[交易所] 已发放 " + delivered + " 个 " + itemName(grant.item()) + " 到你的背包"));
			}
			if (delivered < grant.count()) {
				player.sendMessage(StockText.component("&e[交易所] 背包已满，剩余 " + (grant.count() - delivered)
					+ " 个 " + itemName(grant.item()) + " 已存入待领分红，可在交易所「我的持仓」领取"));
			}
		}
	}

	String itemName(String materialName) {
		Material material = Material.matchMaterial(materialName);
		if (material == null) {
			return materialName;
		}
		return switch (material) {
			case BREAD -> "面包";
			case RAW_GOLD -> "粗金";
			case IRON_INGOT -> "铁锭";
			case COOKED_COD -> "熟鳕鱼";
			case EMERALD -> "绿宝石";
			case WHEAT -> "小麦";
			case DIAMOND -> "钻石";
			case COAL -> "煤炭";
			case RAW_IRON -> "粗铁";
			case RAW_COPPER -> "粗铜";
			default -> material.name();
		};
	}

	// ==================== 给监听器/命令/界面的入口 ====================

	/** 真实经营事件入账（主线程）。 */
	BigDecimal operatingIncome(String code, UUID actor, String key, long quantity, String text, long now) {
		BigDecimal income = engine.recordOperatingIncome(code, actor == null ? null : actor.toString(), key, quantity, now);
		if (income.signum() > 0) {
			CompanySpec spec = engine.spec(code);
			if (spec != null) {
				engine.addFeed(code, (text == null || text.isBlank() ? key : text) + " ×" + quantity, income, now);
			}
		}
		return income;
	}

	/** 商行营收：来自 economy 成交类事务。 */
	void tradeRevenue(EconomyTransactionEvent event) {
		List<StockEvents.LedgerEntry> entries = new ArrayList<>();
		for (EconomyTransactionEvent.Entry entry : event.entries()) {
			entries.add(new StockEvents.LedgerEntry(entry.account(), entry.delta()));
		}
		StockEvents.TradeContribution contribution = StockEvents.tradeContribution(event.reason(), entries);
		if (contribution == null || contribution.grossWithoutTax().signum() <= 0) {
			return;
		}
		UUID actor = null;
		for (EconomyTransactionEvent.Entry entry : event.entries()) {
			if (entry.account() != null && entry.account().startsWith("player:")) {
				try {
					actor = UUID.fromString(entry.account().substring("player:".length()));
				} catch (RuntimeException ignored) {
				}
				break;
			}
		}
		BigDecimal amount = engine.recordTradeRevenue(actor, contribution.label() + " 成交额 " + Money.fixed2(contribution.grossWithoutTax()), contribution.grossWithoutTax(), System.currentTimeMillis());
		if (amount.signum() > 0) {
			engine.markPrice("TRADE", System.currentTimeMillis());
		}
	}

	/** 玩家领取待领分红；返回发放件数。 */
	int claimAll(Player player) {
		PlayerAccount account = engine.account(player.getUniqueId());
		if (account == null) {
			return 0;
		}
		int deliveredTotal = 0;
		for (Stake stake : account.stakes.values()) {
			for (Map.Entry<String, Integer> entry : new ArrayList<>(stake.pendingItems.entrySet())) {
				Material material = Material.matchMaterial(entry.getKey());
				if (material == null) continue;
				int want = entry.getValue();
				int delivered = 0;
				for (int i = 0; i < want; i++) {
					Map<Integer, ItemStack> leftover = player.getInventory().addItem(new ItemStack(material, 1));
					if (!leftover.isEmpty()) break;
					delivered++;
				}
				if (delivered > 0) {
					engine.markClaimed(player.getUniqueId(), stake.code, entry.getKey(), delivered);
					deliveredTotal += delivered;
				}
			}
		}
		if (deliveredTotal > 0) {
			saveNow();
		}
		return deliveredTotal;
	}
}
