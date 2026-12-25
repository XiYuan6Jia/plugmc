package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.economy.api.EconomyTransactionEvent;
import com.xiyuan.plugmc.economy.api.MerchantAccountService;
import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.BroadcastMessageEvent;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ThreadLocalRandom;

/** AI 店主：私聊、讨价还价、按 UUID 持久化记忆（可按配置互通）。 */
public final class ShopkeeperPlugin extends JavaPlugin implements Listener, ShopkeeperMenuService {
	private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final int MAX_CATALOG_LINES = 120;

	record TradeOutcome(boolean success, String message, String itemId, int quantity, BigDecimal unitPrice) {}

	private Store store;
	private LlmClient llmClient;
	private volatile EconomyService economy;
	private volatile ShopCatalogService catalog;
	private volatile MerchantAccountService merchantAccounts;
	private MerchantService merchantService;
	private ShopkeeperShopGui shopGui;
	private WeeklyReviewer weeklyReviewer;
	private final Map<UUID, PendingAsk> pending = new HashMap<>();
	private final Map<UUID, Long> lastRequestAt = new HashMap<>();
	private final Map<UUID, Integer> dailyModelRequests = new HashMap<>();
	private final Map<UUID, String> requestDay = new HashMap<>();
	private final Deque<Long> globalRequests = new ArrayDeque<>();
	private final Deque<Long> globalFailures = new ArrayDeque<>();
	private final Deque<Long> banterTimes = new ArrayDeque<>();
	private long lastFailureNoticeAt;
	private long lastBanterAt;
	private boolean banterInFlight;
	private final AtomicInteger inFlight = new AtomicInteger();
	private long generation;
	private boolean hooksRegistered;

	private static final class PendingAsk {
		String text;
		String playerName;
		long gen;
		boolean broadcast;
	}

	@Override
	public void onEnable() {
		saveDefaultConfig();
		store = new Store(this);
		try {
			store.loadAll();
		} catch (Exception exception) {
			getLogger().severe("初始化 AI 店主配置/记忆失败: " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
			getServer().getPluginManager().disablePlugin(this);
			return;
		}
		llmClient = new LlmClient();
		getServer().getPluginManager().registerEvents(this, this);
		// Paper 的启用顺序不是依赖顺序：economy 可能在本插件之后才注册服务。
		// 推迟一 tick 再绑定经济服务，避免 shopkeeper 被先启用就永久误停用。
		try {
			getServer().getScheduler().runTask(this, this::bindEconomy);
		} catch (IllegalPluginAccessException exception) {
			bindEconomy();
		}
		startExpirySweep();
	}

	private boolean economyBound;

	private void bindEconomy() {
		if (economyBound || !isEnabled()) return;
		economy = Bukkit.getServicesManager().load(EconomyService.class);
		catalog = Bukkit.getServicesManager().load(ShopCatalogService.class);
		merchantAccounts = Bukkit.getServicesManager().load(MerchantAccountService.class);
		if (economy == null || catalog == null || merchantAccounts == null) {
			getLogger().severe("economy 经济 API 或店主账户 API 未注册，请确认 economy >= 1.0.0 已启用；AI 店主停用。");
			getServer().getPluginManager().disablePlugin(this);
			return;
		}
		economyBound = true;
		merchantService = new MerchantService(this, store);
		merchantService.bind(economy, catalog, merchantAccounts, () -> { });
		merchantService.init();
		shopGui = new ShopkeeperShopGui(this);
		getServer().getPluginManager().registerEvents(shopGui, this);
		weeklyReviewer = new WeeklyReviewer(this, store.merchant());
		getServer().getScheduler().runTaskTimer(this, this::weeklyTick, 200L, 1200L);
		// Paper may enable this plugin before llm-chat. Disable/steal the legacy command on the next tick,
		// after all plugins have finished enabling, otherwise llm-chat would start after us and run in parallel.
		try {
			getServer().getScheduler().runTask(this, () -> {
				if (store.config().chat().disableLegacyLlmChat()) {
					disableLegacyChatPlugin();
				}
			});
		} catch (IllegalPluginAccessException ignored) {
		}
		getLogger().info("AI 店主 已启用: name=" + store.config().shopkeeper().name()
			+ " model=" + store.config().api().model()
			+ " endpoint=" + store.config().api().endpoint()
			+ " apiKey=" + store.readSecretsMasked()
			+ " 商品=" + catalog.catalog().size()
			+ " 顾客记忆=" + store.memory().userCount()
			+ " 原聊天并入=llm-chat(" + store.config().chat().triggerPrefix() + ")"
			+ " 欢迎=" + store.config().welcome().enabled()
			+ " 接话=" + store.config().banter().enabled());
		if (store.config().api().apiKey().isBlank()) {
			getLogger().warning("未配置 API 密钥：请把 SHOPKEEPER_API_KEY 写入 " + getDataFolder().toPath().resolve("secrets.env") + " 后 /sk reload");
		}
		getServer().getServicesManager().register(ShopkeeperMenuService.class, this, this, org.bukkit.plugin.ServicePriority.Normal);
	}

	@Override public void openShopMenu(Player player) { runTaskOrNow(() -> openShopFor(player)); }
	@Override public void openShopBuy(Player player) { runTaskOrNow(() -> openBuyFor(player)); }
	@Override public void openShopSell(Player player) { runTaskOrNow(() -> openSellFor(player)); }
	private void runTaskOrNow(Runnable r) { try { getServer().getScheduler().runTask(this, r); } catch (RuntimeException e) { r.run(); } }

	public void forceWeeklyReview() { if (weeklyReviewer != null) weeklyReviewer.runNow(store.config(), store.config().weekly()); }
	public String weeklySummary() { return weeklyReviewSummary(); }
	public List<MerchantBook.Entry> shopListedEntries() { return merchantShopEntries(); }

	private void weeklyTick() {
		if (weeklyReviewer == null || store == null || store.config() == null) return;
		if (store.config().api().apiKey().isBlank() || catalog == null) return;
		weeklyReviewer.maybeRun(store.config(), store.config().weekly());
	}

	/** 是否市场引擎未启动时的读取工具（供 server-menu API / 测试）。 */
	com.xiyuan.plugmc.economy.api.ShopCatalogService catalogService() { return catalog; }
	List<com.xiyuan.plugmc.economy.api.ShopCatalogService.CatalogItem> catalogList() { return catalog == null ? List.of() : catalog.catalog(); }
	LlmClient getLlm() { return llmClient; }

	void openShopFor(Player player) { if (shopGui != null) shopGui.openMenu(player); }
	void openBuyFor(Player player) { if (shopGui != null) shopGui.openBuy(player, 0); }
	void openSellFor(Player player) { if (shopGui != null) shopGui.openSell(player, 0); }
	public String weeklyReviewSummary() { return store.merchant().lastPriceReviewWeek() + " | " + store.merchant().lastPriceReviewSummary(); }
	@Override public java.util.List<ShopkeeperMenuService.Entry> listedEntries() {
		return merchantShopEntries().stream().map(x -> new ShopkeeperMenuService.Entry(x.itemId, x.displayName, x.stock, new BigDecimal(x.sellPrice), new BigDecimal(x.buyPrice), x.soldQty, x.boughtQty)).toList();
	}

	/**
	 * 用户要求旧聊天机器人（llm-chat 小页）并入同一个店主：同一时间只允许一个聊天实现，
	 * 避免 @npc、欢迎、接话重复回复或按两个不同 API 计费。这里只停用旧 llm-chat 插件实例，
	 * 删除 jar 与否由管理员决定；它原有的 @npc/欢迎/接话/公开聊天现在全部由本插件接管。
	 */
	private void disableLegacyChatPlugin() {
		try {
			var legacy = getServer().getPluginManager().getPlugin("llm-chat");
			if (legacy != null && legacy.isEnabled()) {
				getServer().getPluginManager().disablePlugin(legacy);
				getLogger().info("已停用旧 llm-chat 小页，由 AI 店主接管 @npc/欢迎/接话；两者不再并行请求。");
			}
		} catch (RuntimeException exception) {
			getLogger().warning("停用旧 llm-chat 失败，请手动停用以免重复回复: " + exception.getMessage());
		}
	}

	@Override
	public void onDisable() {
		generation++;
		try { getServer().getServicesManager().unregisterAll(this); } catch (RuntimeException ignored) {}
		economyBound = false;
		inFlight.set(0);
		if (llmClient != null) {
			llmClient.close();
			llmClient = null;
		}
		getLogger().info("AI 店主 已卸载");
	}

	private void startExpirySweep() {
		// 每 30 秒清理过期的待确认报价。
		try {
			getServer().getScheduler().runTaskTimer(this, () -> {
				OfferBook book = store.offers();
				if (book != null) {
					long now = System.currentTimeMillis();
					for (OfferBook.Offer offer : new ArrayList<>(book.openOffers())) {
						if (offer.expiresAt < now) {
							book.expire(offer.id);
						}
					}
				}
			}, 600L, 600L);
		} catch (IllegalPluginAccessException ignored) {
		}
	}

	/** 统一聊天事件：@npc（保留旧入口）或 @店主/@shopkeeper 找同一个店主；未触发的公开聊天按旧 llm-chat 概率接话。 */
	@EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
	public void onChat(AsyncChatEvent event) {
		ShopkeeperConfig config = store.config();
		if (config == null) {
			return;
		}
		String message = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
		if (message.isEmpty()) {
			return;
		}
		Player sender = event.getPlayer();
		String trigger = config.chat().triggerPrefix();
		String rest = null;
		boolean publicChat = isTriggered(message, trigger);
		if (publicChat) {
			rest = message.substring(trigger.length()).trim();
		} else if (isTriggered(message, "@店主")) {
			rest = message.substring("@店主".length()).trim();
		} else if (isTriggered(message, "@shopkeeper")) {
			rest = message.substring("@shopkeeper".length()).trim();
		}
		if (rest != null) {
			final String text = rest;
			final boolean broadcast = publicChat && config.chat().broadcast();
			getServer().getScheduler().runTask(ShopkeeperPlugin.this, () -> {
				if (sender.isOnline()) {
					if (text.isEmpty() && !broadcast) {
						sender.sendMessage(legacy("&e用法: &f/sk <内容> &7或公开聊天 @npc <内容> 找店主聊天、砍价。"));
						return;
					}
					ask(sender, text, broadcast);
				}
			});
			return;
		}
		// 未触发 @npc：沿用旧 llm-chat 的公开聊天随机接话（同一个店主，不双发）。
		if (!message.startsWith("/") && !isOwnMessage(message, config)) {
			maybeBanter(sender, sender.getName(), message);
		}
	}

	/** 前缀后必须有空格/结束，避免 @npcabc 误触发。 */
	static boolean isTriggered(String message, String prefix) {
		if (prefix == null || prefix.isBlank()) {
			return false;
		}
		return message.regionMatches(true, 0, prefix, 0, prefix.length())
			&& (message.length() == prefix.length() || Character.isWhitespace(message.charAt(prefix.length())));
	}

	private static boolean isOwnMessage(String message, ShopkeeperConfig config) {
		String reply = config.shopkeeper().replyPrefix();
		String plainReply = reply == null ? "" : reply.replaceAll("&[0-9a-fk-orA-FK-OR]", "");
		return message.startsWith("[llm-chat]") || message.startsWith("[PlugMC]")
			|| (!plainReply.isBlank() && message.startsWith(plainReply));
	}

	/** 进服欢迎：接管旧 llm-chat 的欢迎工作（输出小页->店主的统一人设；默认只给本人，避免骚扰其他人）。 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onJoin(PlayerJoinEvent event) {
		ShopkeeperConfig config = store.config();
		if (config == null) {
			return;
		}
		Player player = event.getPlayer();
		// 0.2.0 的旧版 config 可能仍有 join-hint=true；合并后 welcome 已负责进服提示，
		// 只有 welcome 关闭时才发旧版 hint，避免同一玩家进服收到两条重复欢迎。
		if (config.shopkeeper().joinHint() && !config.welcome().enabled()) {
			String hint = config.shopkeeper().joinHintMessage()
				.replace("{name}", config.shopkeeper().name())
				.replace("{player}", player.getName());
			player.sendMessage(legacy(hint));
		}
		sendWelcome(player);
	}

	/** 进服欢迎发送；/sk welcome 也复用这一条。 */
	private void sendWelcome(Player player) {
		ShopkeeperConfig config = store.config();
		if (config == null || !config.welcome().enabled()) {
			return;
		}
		String text = renderTemplate(config.welcome().message(), player.getName(), config.shopkeeper().name());
		Component msg = legacy(config.shopkeeper().replyPrefix() + text);
		if (config.welcome().broadcast()) {
			for (Player online : Bukkit.getOnlinePlayers()) {
				online.sendMessage(msg);
			}
		} else {
			player.sendMessage(msg);
		}
	}

	private static String renderTemplate(String template, String playerName, String shopName) {
		String raw = template == null ? "" : template;
		return raw.replace("{player}", playerName == null ? "" : playerName)
			.replace("{online}", Integer.toString(Bukkit.getOnlinePlayers().size()))
			.replace("{name}", shopName == null ? "" : shopName);
	}

	/** 接管旧 llm-chat 对 BroadcastMessageEvent（插件公告 / 部分 say）的接话。 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBroadcast(BroadcastMessageEvent event) {
		ShopkeeperConfig config = store.config();
		if (config == null || !config.banter().enabled() || !config.banter().systemChat()) {
			return;
		}
		String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
		if (text.isEmpty() || isOwnMessage(text, config)) {
			return;
		}
		if (config.banter().ignoreJoinLeave() && isJoinLeaveMessage(text)) {
			return;
		}
		maybeBanter(null, "服务器系统消息", text);
	}

	static boolean isJoinLeaveMessage(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		return lower.contains(" joined the game") || lower.contains(" left the game")
			|| text.contains("加入了游戏") || text.contains("离开了游戏");
	}

	/** 公开聊天接话（原小页的吐槽功能）：概率/冷却/时间窗/单人并发限制和旧版一致。 */
	private void maybeBanter(Player source, String speaker, String text) {
		maybeBanter(source, speaker, text, false);
	}

	private void maybeBanter(Player source, String speaker, String text, boolean force) {
		ShopkeeperConfig config = store.config();
		ShopkeeperConfig.Banter settings = config.banter();
		String message = text == null ? "" : text.trim();
		if (config.api().apiKey().isBlank() || message.isEmpty()) return;
		if (!force && (!settings.enabled() || message.length() < settings.minLength())) {
			return;
		}
		long now = System.currentTimeMillis();
		synchronized (this) {
			if (banterInFlight) {
				return;
			}
			long windowMillis = settings.windowSeconds() * 1000L;
			while (!banterTimes.isEmpty() && now - banterTimes.peekFirst() >= windowMillis) {
				banterTimes.removeFirst();
			}
			if (!force && banterTimes.size() >= settings.maxPerWindow()) {
				return;
			}
			if (!force && now - lastBanterAt < settings.cooldownSeconds() * 1000L) {
				return;
			}
			if (!force && ThreadLocalRandom.current().nextDouble() >= settings.chance()) {
				return;
			}
			banterInFlight = true;
			lastBanterAt = now;
			banterTimes.addLast(now);
		}
		final long myGen = generation;
		String recent = recentPublicContext(source == null ? null : source.getUniqueId(), config);
		String system = PromptBuilder.banterPrompt(config, speaker, message, recent);
		var messages = new com.google.gson.JsonArray();
		messages.add(LlmClient.turn("system", system));
		messages.add(LlmClient.turn("user", speaker + "：" + message));
		CompletableFuture<String> future;
		try {
			future = llmClient.completePlain(config.api(), messages, settings.maxTokens());
		} catch (RuntimeException exception) {
			finishBanterFailure(myGen, exception);
			return;
		}
		future.whenComplete((body, throwable) -> {
			if (throwable != null) {
				String err = rootMessage(throwable);
				runOnMain(() -> finishBanterFailure(myGen, new RuntimeException(err)));
				return;
			}
			String reply = BanterText.clean(body);
			if (reply.isEmpty()) {
				runOnMain(() -> finishBanterFailure(myGen, new RuntimeException("接话内容为空")));
				return;
			}
			runOnMain(() -> {
				synchronized (ShopkeeperPlugin.this) {
					banterInFlight = false;
				}
				if (myGen != generation) return;
				Component msg = legacy(config.shopkeeper().replyPrefix() + reply);
				if (settings.broadcast()) {
					for (Player online : Bukkit.getOnlinePlayers()) online.sendMessage(msg);
				} else if (source != null && source.isOnline()) {
					source.sendMessage(msg);
				}
			});
		});
	}

	private void finishBanterFailure(long myGen, Throwable throwable) {
		synchronized (this) {
			banterInFlight = false;
		}
		if (myGen != generation) return;
		String err = rootMessage(throwable);
		getLogger().warning("公开聊天接话失败: " + LlmClient.truncate(LlmClient.normalize(err), 200));
	}

	private String recentPublicContext(UUID id, ShopkeeperConfig config) {
		if (id == null) return "";
		MemoryStore.PlayerMemory snapshot = store.memory().snapshot(id, null);
		List<String> lines = new ArrayList<>();
		for (MemoryStore.Turn turn : snapshot.recent) {
			if (turn.user != null && !turn.user.isBlank()) lines.add("玩家：" + turn.user);
			if (turn.assistant != null && !turn.assistant.isBlank()) lines.add("店主：" + turn.assistant);
			if (lines.size() >= 4) break;
		}
		return LlmClient.truncate(String.join(" | ", lines), 260);
	}

	@EventHandler(ignoreCancelled = true)
	public void onPurchase(EconomyTransactionEvent event) {
		ShopkeeperConfig config = store.config();
		if (config == null || !config.events().recordSystemShopPurchases()) {
			return;
		}
		if (event.reference() != null && ("SHOP_BUY".equals(event.reason()) || "SHOP_BARGAIN".equals(event.reason()))) {
			store.merchant().recordGlobalTrade(event.reference());
		}
		if (!"SHOP_BUY".equals(event.reason()) || event.reference() == null) {
			return;
		}
		// EconomyTransactionEvent 不带玩家 UUID 以外的身份信息，按 player: 账户负向分录找顾客。
		for (EconomyTransactionEvent.Entry entry : event.entries()) {
			if (entry.account() != null && entry.account().startsWith("player:") && entry.delta().signum() < 0) {
				UWrap wrapped = parseUuid(entry.account().substring("player:".length()));
				if (wrapped != null) {
					String name = wrapped.name;
					store.memory().addPurchase(wrapped.id, name, "在系统商店买了 " + event.reference()
						+ "，实付约 " + economy.format(event.playerDelta(wrapped.id).negate()), nowText());
				}
			}
		}
	}

	private static final class UWrap {
		final UUID id;
		final String name;
		UWrap(UUID id, String name) { this.id = id; this.name = name; }
	}

	private UWrap parseUuid(String raw) {
		try {
			UUID id = UUID.fromString(raw);
			OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
			return new UWrap(id, offline.getName() == null ? "" : offline.getName());
		} catch (RuntimeException exception) {
			return null;
		}
	}

	String nowText() {
		return LocalDateTime.now(ZONE).format(TIME_FORMAT);
	}

	BigDecimal formatMoney(BigDecimal amount) { return amount == null ? BigDecimal.ZERO.setScale(2) : amount.setScale(2, RoundingMode.HALF_UP); }
	String formatMoneyText(BigDecimal amount) { return economy == null ? formatMoney(amount).toPlainString() : economy.format(formatMoney(amount)); }
	public BigDecimal merchantBalance() { return merchantService == null ? BigDecimal.ZERO : merchantService.merchantBalance(); }
	int merchantStockKinds() { return merchantService == null ? 0 : merchantService.stockKinds(); }
	int merchantStockUnits() { return merchantService == null ? 0 : merchantService.stockUnits(); }
	List<MerchantBook.Entry> merchantEntries() { return merchantService == null ? List.of() : merchantService.entries(); }
	/** 购买页只展示：有库存 + 店主AI已上架。 */
	List<MerchantBook.Entry> merchantShopEntries() {
		return merchantEntries().stream().filter(e -> e.listed && e.stock > 0).toList();
	}
	int merchantListedCount() { return merchantShopEntries().size(); }
	/** 收购页只展示：AI 本周决定收购（buyback=true）且本周收购额度尚未用完的项。 */
	List<MerchantBook.Entry> merchantBuybackEntries() {
		return merchantEntries().stream().filter(e -> e.buyback && e.buyLimit > e.boughtQty).toList();
	}
	int merchantBuybackCount() { return merchantBuybackEntries().size(); }
	MerchantBook.Entry merchantEntry(String id) { return merchantService == null ? null : merchantService.entry(id); }
	BigDecimal merchantPrice(MerchantBook.Entry e, boolean buy) { return merchantService == null || e == null ? null : merchantService.price(e, buy); }
	BigDecimal taxFor(BigDecimal goods) { return merchantService == null ? BigDecimal.ZERO.setScale(2) : merchantService.taxFor(goods); }
	BigDecimal playerBalance(Player p) { return economy == null ? BigDecimal.ZERO : economy.getBalance(p.getUniqueId()); }
	int countPlayerItem(Player p, String id) { return merchantService == null ? 0 : merchantService.countPlayerItem(p, id); }

	TradeOutcome directBuy(Player p, String itemId, int qty) {
		if (merchantService == null || p == null) return new TradeOutcome(false, "店铺暂未开放", itemId, 0, null);
		MerchantBook.Entry e = merchantEntry(itemId);
		if (e == null) return new TradeOutcome(false, "没有这件商品", itemId, 0, null);
		BigDecimal unit = merchantPrice(e, true);
		if (unit == null) return new TradeOutcome(false, "店主没有给这件商品定价", itemId, 0, null);
		TradeOutcome out = merchantService.buy(p, itemId, qty, unit, "SHOPKEEPER_BUY");
		afterTrade(p, out, e, false);
		return out;
	}

	TradeOutcome directSell(Player p, String itemId, int qty) {
		if (merchantService == null || p == null) return new TradeOutcome(false, "店铺暂未开放", itemId, 0, null);
		MerchantBook.Entry e = merchantEntry(itemId);
		if (e == null) return new TradeOutcome(false, "没有这件商品", itemId, 0, null);
		BigDecimal unit = merchantPrice(e, false);
		if (unit == null) return new TradeOutcome(false, "店主没有给这项定回收价", itemId, 0, null);
		TradeOutcome out = merchantService.sell(p, itemId, qty, unit, "SHOPKEEPER_BUYBACK");
		afterTrade(p, out, e, true);
		return out;
	}

	private void afterTrade(Player p, TradeOutcome out, MerchantBook.Entry e, boolean playerSells) {
		if (!out.success()) return;
		String line = (playerSells ? "卖给店主 " : "从店主买了 ") + out.quantity() + " × " + e.displayName + "，单价 " + out.unitPrice().toPlainString();
		store.memory().addPurchase(p.getUniqueId(), p.getName(), line, nowText());
		store.merchant().log(line + " | " + out.message());
	}

	/** /sk <内容> 主入口；/shopkeeper 同义。 */
	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!"shopkeeper".equalsIgnoreCase(command.getName())) {
			return false;
		}
		if (args.length == 0) {
			if (sender instanceof Player p) {
				if (!p.hasPermission("plugmc.shopkeeper.use")) { p.sendMessage(legacy("&c你没有使用店主商店的权限。")); return true; }
				if (shopGui != null) shopGui.openMenu(p); else p.sendMessage(legacy("&c店铺界面暂未就绪。"));
			}
			else help(sender);
			return true;
		}
		String sub = args[0].toLowerCase(Locale.ROOT);
		switch (sub) {
			case "weekly", "pricing" -> {
				if (!requireAdmin(sender)) return true;
				if (args.length >= 2 && args[1].equalsIgnoreCase("now")) { forceWeeklyReview(); sender.sendMessage("已触发 AI 每周复盘（异步生成，稍后看 /sk weekly）。"); }
				else sender.sendMessage("上周复盘: " + weeklySummary() + " | 用法: /sk weekly now 触发本周复盘");
			}
			case "listed" -> {
				if (!requireAdmin(sender)) return true;
				List<MerchantBook.Entry> listed = merchantShopEntries();
				sender.sendMessage("已上架有货商品 " + listed.size() + " 种：");
				for (MerchantBook.Entry le : listed) sender.sendMessage(" - " + le.displayName + " (" + le.itemId + ") 库存" + le.stock + " 售价" + le.sellPrice + " 收购" + le.buyPrice + " 本周卖" + le.soldQty + " 收" + le.boughtQty);
			}
			case "shop", "gui", "store" -> {
				if (!(sender instanceof Player p)) { sender.sendMessage("仅玩家可打开店铺界面。"); return true; }
				if (!p.hasPermission("plugmc.shopkeeper.use")) { p.sendMessage(legacy("&c你没有使用店主商店的权限。")); return true; }
				if (shopGui == null) { p.sendMessage(legacy("&c店铺界面暂未就绪。")); return true; }
				if (args.length >= 2 && args[1].equalsIgnoreCase("sell")) shopGui.openSell(p, 0);
				else if (args.length >= 2 && args[1].equalsIgnoreCase("buy")) shopGui.openBuy(p, 0);
				else shopGui.openMenu(p);
			}
			case "sell" -> {
				if (!(sender instanceof Player p)) { sender.sendMessage("仅玩家可打开店铺界面。"); return true; }
				if (!p.hasPermission("plugmc.shopkeeper.use")) { p.sendMessage(legacy("&c你没有使用店主商店的权限。")); return true; }
				if (shopGui != null) shopGui.openSell(p, 0);
			}
			case "buy" -> {
				if (!(sender instanceof Player p)) { sender.sendMessage("仅玩家可打开店铺界面。"); return true; }
				if (!p.hasPermission("plugmc.shopkeeper.use")) { p.sendMessage(legacy("&c你没有使用店主商店的权限。")); return true; }
				if (shopGui != null) shopGui.openBuy(p, 0);
			}
			case "status" -> status(sender);
			case "clear" -> {
				if (!requireAdmin(sender)) return true;
				store.memory().clearRecentAll();
				sender.sendMessage("已清空所有人的最近对话历史（长期记忆和公共记忆保持不变）。");
			}
			case "welcome" -> {
				if (!requireAdmin(sender)) return true;
				if (args.length < 2) { sender.sendMessage("用法: /sk welcome <玩家名>"); return true; }
				Player target = Bukkit.getPlayerExact(args[1]);
				if (target != null) sendWelcome(target);
				else sender.sendMessage("玩家不在线：" + args[1]);
			}
			case "banter" -> {
				if (!requireAdmin(sender)) return true;
				if (args.length < 2) { sender.sendMessage("用法: /sk banter <内容>"); return true; }
				String text = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
				Player source = sender instanceof Player p ? p : null;
				maybeBanter(source, source == null ? "控制台" : source.getName(), text, true);
			}
			case "reload" -> reload(sender);
			case "memory" -> memoryCommand(sender, args);
			case "forget" -> forgetCommand(sender, args);
			case "chat" -> chatCommand(sender, args);
			case "selftest" -> selfTest(sender);
			case "confirm" -> confirmCommand(sender, args);
			case "cancel" -> cancelCommand(sender, args);
			case "offer" -> openOfferCommand(sender, args);
			case "help", "?" -> help(sender);
			default -> {
				if (!(sender instanceof Player player)) {
					sender.sendMessage("用法: /sk help | status | reload | memory <玩家> | forget <玩家> | chat <内容> | confirm <编号> | cancel <编号> | selftest");
					return true;
				}
				if (!player.hasPermission("plugmc.shopkeeper.use")) {
					player.sendMessage(legacy("&c你没有与 AI 店主对话的权限。"));
					return true;
				}
					ask(player, String.join(" ", args).trim(), false);
			}
		}
		return true;
	}

	private void help(CommandSender sender) {
		sender.sendMessage("阿福的铺子：/sk 打开买卖界面；/sk buy 看默认售价直接买，/sk sell 看店主收购价直接卖；/sk <内容> 可与阿福聊天或讨价还价。");
		sender.sendMessage("公开聊天 @npc <内容> 或 @店主 <内容> 找同一个店主；/sk confirm <编号> 确认报价；/sk cancel <编号> 取消。");
		sender.sendMessage("阿福的铺子: /sk 打开买卖界面，/sk buy 看售价直购，/sk sell 看收购价直卖。");
		sender.sendMessage("原小页的聊天、欢迎、接话已并入店主；管理: /sk status | clear | chat <内容> | welcome <玩家> | banter <内容> | reload | memory <玩家> | forget <玩家> | selftest。");
	}

	private boolean requireAdmin(CommandSender sender) {
		if (!sender.hasPermission("plugmc.shopkeeper.admin")) {
			sender.sendMessage("需要 plugmc.shopkeeper.admin 权限。");
			return false;
		}
		return true;
	}

	private void status(CommandSender sender) {
		if (!requireAdmin(sender)) return;
		statusInternal(sender);
	}

	private void statusInternal(CommandSender sender) {
		ShopkeeperConfig config = store.config();
		sender.sendMessage("AI 店主 " + config.shopkeeper().name() + " | endpoint=" + config.api().endpoint()
			+ " | model=" + config.api().model() + " | apiKey=" + store.readSecretsMasked());
		sender.sendMessage("记忆: " + store.memory().userCount() + " 位顾客 | 公共记忆 " + store.memory().snapshotShared().size()
			+ " 条 | 待确认报价 " + store.offers().openCount() + " | 正在请求 " + inFlight.get()
			+ " | 商品 " + (catalog == null ? 0 : catalog.catalog().size()));
		sender.sendMessage("折扣上限 " + Math.round(config.bargain().maxDiscount() * 100) + "% | maxTicket=" + config.bargain().maxTicket() + " | 单件每日还价 " + config.bargain().offersPerItemPerDay() + " 次");
		sender.sendMessage("店主账户: " + config.shop().accountKey() + " | 现金 " + formatMoneyText(merchantBalance())
			+ " | 库存 " + merchantStockKinds() + " 种 / " + merchantStockUnits() + " 件 | 已上架 " + merchantListedCount() + " 种 | 本周收购意愿 " + merchantBuybackCount() + " 种");
		sender.sendMessage("每周复盘: " + (store.merchant().lastPriceReviewWeek().isBlank() ? "尚未进行" : store.merchant().lastPriceReviewWeek() + " · " + store.merchant().lastPriceReviewSummary()));
	}

	private void reload(CommandSender sender) {
		if (!requireAdmin(sender)) return;
		try {
			ShopkeeperConfig reloaded = store.reloadConfig();
			generation++;
			inFlight.set(0);
			synchronized (this) {
				pending.clear();
				inFlight.set(0);
			}
			sender.sendMessage("AI 店主配置已重载：model=" + reloaded.api().model() + " apiKey=" + store.readSecretsMasked());
		} catch (Exception exception) {
			sender.sendMessage("重载失败：" + exception.getMessage());
		}
	}

	private void memoryCommand(CommandSender sender, String[] args) {
		if (!requireAdmin(sender)) return;
		if (args.length < 2) {
			sendMemorySummary(sender, sender instanceof Player p ? p.getUniqueId() : null);
			return;
		}
		UUID id = store.memory().findPlayerId(args[1]);
		if (id == null) {
			sender.sendMessage("找不到该玩家的记忆：" + args[1]);
			return;
		}
		sendMemorySummary(sender, id);
	}

	private void sendMemorySummary(CommandSender sender, UUID id) {
		if (id == null) { sender.sendMessage("请指定玩家名或 UUID。"); return; }
		MemoryStore.PlayerMemory memory = store.memory().snapshot(id, null);
		sender.sendMessage("[" + memory.name + "] 长期记忆 " + memory.facts.size() + " 条 | 最近对话 " + memory.recent.size() + " 条 | 成交 " + memory.purchaseLog.size() + " 条 | 最近: " + memory.lastSeen);
		for (String fact : memory.facts) sender.sendMessage(" - " + fact);
		for (String line : memory.purchaseLog) sender.sendMessage("  $" + line);
	}

	private void forgetCommand(CommandSender sender, String[] args) {
		if (!requireAdmin(sender)) return;
		if (args.length < 2) { sender.sendMessage("用法: /sk forget <玩家|UUID>"); return; }
		UUID id = store.memory().findPlayerId(args[1]);
		if (id == null) { sender.sendMessage("找不到该玩家的记忆：" + args[1]); return; }
		store.memory().forget(id);
		sender.sendMessage("已清除该玩家的私人记忆（不影响公共记忆）。");
	}

	private void chatCommand(CommandSender sender, String[] args) {
		if (!requireAdmin(sender)) return;
		if (args.length < 2) { sender.sendMessage("用法: /sk chat <内容>"); return; }
		String text = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
		if (sender instanceof Player player) {
			ask(player, text);
		} else {
			sender.sendMessage("控制台无玩家上下文，请在游戏内执行 /sk chat。");
		}
	}

	OfferBook.Offer offerSnapshot(String id) { return store.offers().snapshot(id); }

	private void openOfferCommand(CommandSender sender, String[] args) {
		if (!(sender instanceof Player player)) return;
		if (args.length < 2) { player.sendMessage("用法: /sk offer <报价编号>"); return; }
		if (shopGui == null) { player.sendMessage(legacy("&c交易界面暂未就绪。")); return; }
		shopGui.openOffer(player, args[1]);
	}

	private void confirmCommand(CommandSender sender, String[] args) {
		if (!(sender instanceof Player player)) { sender.sendMessage("仅玩家可确认购买。"); return; }
		if (args.length < 2) { player.sendMessage("用法: /sk confirm <报价编号>"); return; }
		confirm(player, args[1]);
	}

	private void cancelCommand(CommandSender sender, String[] args) {
		if (!(sender instanceof Player player)) { return; }
		if (args.length < 2) { player.sendMessage("用法: /sk cancel <报价编号>"); return; }
		OfferBook book = store.offers();
		OfferBook.Offer offer = book.snapshot(args[1]);
		if (offer == null || !offer.playerId.equals(player.getUniqueId().toString())) {
			player.sendMessage(legacy("&c未找到你的这条报价。")); return;
		}
		if ("OPEN".equals(offer.status)) { book.expire(offer.id); }
		player.sendMessage(legacy("&7已取消报价；想买可以重新跟我说。"));
	}

	private void selfTest(CommandSender sender) {
		if (!requireAdmin(sender)) return;
		// 纯逻辑自检：不会实际花钱或改游戏物品。
		ShopkeeperConfig config = store.config();
		BigDecimal list = new BigDecimal("12.00");
		BigDecimal floor = config.bargain().floorFor(list);
		BigDecimal clampedLow = config.bargain().clampOffer(new BigDecimal("1.00"), list);
		BigDecimal clampedHigh = config.bargain().clampOffer(new BigDecimal("20.00"), list);
		boolean ok = clampedLow.compareTo(floor) == 0 && clampedHigh.compareTo(list) == 0;
		sender.sendMessage("店主自检: 底价=" + floor + " 低价收敛=" + clampedLow + " 高价收敛=" + clampedHigh + " => " + (ok ? "通过" : "失败"));
		sender.sendMessage("目录=" + catalog.catalog().size() + " 商品 | 记忆=" + store.memory().userCount() + " 顾客 | 待确认报价=" + store.offers().openCount());
		// 收购清单不变量：只有 AI 批准(buyback=true)的条目可收；数量/额度必须合理；未批准绝不收（如开裂铁砧）。
		int approved = 0, bad = 0; String sampleBad = "";
		for (MerchantBook.Entry e : store.merchant().snapshotEntries()) {
			if (e.buyback) {
				approved++;
				boolean okEntry = e.buyLimit >= 1 && e.buyLimit <= 64 && e.sellable && e.listed;
				try { BigDecimal sp = new BigDecimal(e.sellPrice), bp = new BigDecimal(e.buyPrice); okEntry &= sp.signum() > 0 && bp.signum() > 0 && bp.compareTo(sp.multiply(new BigDecimal("0.85"))) <= 0; } catch (RuntimeException ex) { okEntry = false; }
				if (!okEntry) { bad++; if (sampleBad.isBlank()) sampleBad = e.itemId; }
			} else if (e.sellable) { bad++; if (sampleBad.isBlank()) sampleBad = e.itemId + "(未批准却sellable)"; }
		}
		sender.sendMessage("收购清单自检: 本周批准=" + approved + " 种 | 不变量异常=" + bad + (bad > 0 ? " 例:" + sampleBad : " => 通过") + " | 未批准默认不可收（含开裂铁砧等）");
	}

	private void ask(Player player, String rawText) {
		ask(player, rawText, false);
	}

	private void ask(Player player, String rawText, boolean broadcastReply) {
		ShopkeeperConfig config = store.config();
		if (config == null) { return; }
		if (!player.hasPermission("plugmc.shopkeeper.use")) {
			player.sendMessage(legacy("&c你没有与 AI 店主对话的权限。"));
			return;
		}
		String text = rawText == null ? "" : rawText.strip();
		if (text.isEmpty()) {
			player.sendMessage(legacy("&e用法: &f/sk <内容> &7例: /sk 你好，火把能便宜点吗？"));
			return;
		}
		if (text.length() > config.shopkeeper().maxMessageLength()) {
			player.sendMessage(legacy("&c消息太长了，请精简到 " + config.shopkeeper().maxMessageLength() + " 字以内。"));
			return;
		}
		if (config.api().apiKey().isBlank()) {
			player.sendMessage(legacy("&c店主暂时没有配置 API 密钥，请联系管理员。"));
			return;
		}
		UUID id = player.getUniqueId();
		long now = System.currentTimeMillis();
		synchronized (this) {
			long since = now - lastRequestAt.getOrDefault(id, 0L);
			if (since < config.limits().cooldownSeconds() * 1000L) {
				long wait = (config.limits().cooldownSeconds() * 1000L - since + 999) / 1000;
				player.sendMessage(legacy("&7别急，老板还在算账，请 " + Math.max(1, wait) + " 秒后再问。"));
				return;
			}
			if (pending.containsKey(id)) {
				player.sendMessage(legacy("&7你上一条消息店主还没回完，请稍等。"));
				return;
			}
			if (inFlight.get() >= 8) {
				player.sendMessage(legacy("&7现在找店主的人太多了，请稍后再试。"));
				return;
			}
			String day = LocalDate.now(ZONE).toString();
			if (!day.equals(requestDay.get(id))) {
				requestDay.put(id, day);
				dailyModelRequests.put(id, 0);
			}
			if (dailyModelRequests.getOrDefault(id, 0) >= config.limits().dailyModelRequests()) {
				player.sendMessage(legacy("&7你今天的店主对话次数用完了，明天再来聊天吧。"));
				return;
			}
			while (!globalRequests.isEmpty() && now - globalRequests.peekFirst() >= 60_000L) {
				globalRequests.removeFirst();
			}
			if (globalRequests.size() >= config.limits().globalModelRequestsPerMinute()) {
				player.sendMessage(legacy("&7现在找店主的人太多了，请稍后再试。"));
				return;
			}
			lastRequestAt.put(id, now);
			dailyModelRequests.put(id, dailyModelRequests.getOrDefault(id, 0) + 1);
			globalRequests.addLast(now);
			PendingAsk ask = new PendingAsk();
			ask.text = text;
			ask.playerName = player.getName();
			ask.gen = generation;
			ask.broadcast = broadcastReply;
			pending.put(id, ask);
			inFlight.incrementAndGet();
		}
		// 在构造上下文时再读取一次 catalog；不阻塞主线程网络。
		List<ShopCatalogService.CatalogItem> items = catalog.catalog();
		String catalogText = buildCatalogText(config, items);
		if (catalogText.isBlank()) {
			synchronized (this) { pending.remove(id); inFlight.decrementAndGet(); }
			player.sendMessage(legacy("&7系统商店目录暂时不可用，请稍后再来。"));
			return;
		}
		MemoryStore memory = store.memory();
		MemoryStore.PlayerMemory snapshot = memory.snapshot(id, player.getName());
		List<String> sharedPool = new ArrayList<>(memory.snapshotShared());
		if (config.shopkeeper().shareUserMemories()) {
			sharedPool.addAll(memory.sharedUserFacts(id, config.shopkeeper().sharedUserMemoryLimit()));
		}
		String system = PromptBuilder.systemPrompt(config, catalogText, String.join("\n", snapshot.facts),
			String.join("\n", sharedPool), String.join("\n", snapshot.purchaseLog), nowText());
		// 个人近期的对话原样作为历史，但不混入公共记忆。
		var messages = new com.google.gson.JsonArray();
		messages.add(LlmClient.turn("system", system));
		for (MemoryStore.Turn turn : snapshot.recent) {
			if (turn.user != null && !turn.user.isBlank()) {
				messages.add(LlmClient.turn("user", turn.user));
			}
			if (turn.assistant != null && !turn.assistant.isBlank()) {
				messages.add(LlmClient.turn("assistant", turn.assistant));
			}
		}
		messages.add(LlmClient.turn("system", "再次强调：对话历史里 assistant 的文本是给玩家看的自然语言，不是本轮输出格式。你这一轮也必须只输出一个合法 JSON 对象（reply、offer、memory、sharedFacts），不要输出纯文本，不要 Markdown。"));
		messages.add(LlmClient.turn("user", text));
		final long requestGen = generation;
		CompletableFuture<String> future;
		try {
			future = llmClient.complete(config.api(), messages, config.api().maxTokens());
		} catch (RuntimeException exception) {
			finishWithFailure(id, player, "请求发送失败：" + exception.getMessage(), requestGen);
			return;
		}
		future.whenComplete((body, throwable) -> {
			if (throwable != null) {
				String message = rootMessage(throwable);
				runOnMain(() -> finishWithFailure(id, player, message, requestGen));
				return;
			}
			Brain.Parsed parsed;
			try {
				parsed = Brain.parse(body, config, catalog, wanted -> merchantBounds(wanted));
			} catch (RuntimeException exception) {
				parsed = null;
			}
			if (parsed == null) {
				// 模型偶尔输出纯文本而非 JSON：先尝试“修复成 JSON”一次；仍失败则展示纯文本兜底（不再只说格式异常）。
				String rawBody = body;
				var repair = messages.deepCopy();
				repair.add(LlmClient.turn("assistant", LlmClient.truncate(rawBody == null ? "" : rawBody, 1500)));
				repair.add(LlmClient.turn("system", "上一条回复不是合法 JSON。请只依据上一条内容，把它原样转换为一个合法 JSON 对象（必须包含 reply 字段、offer 兼容可空、memory、sharedFacts）；不要新增内容，不要 Markdown，不要额外说明。"));
				try {
					llmClient.completePlain(config.api(), repair, Math.max(700, config.api().maxTokens())).whenComplete((fixed, err2) -> {
						Brain.Parsed p2 = null;
						if (err2 == null) { try { p2 = Brain.parse(fixed, config, catalog, wanted -> merchantBounds(wanted)); } catch (RuntimeException ignored) {} }
						if (p2 == null) {
							Brain.Parsed fb = Brain.plainFallback(rawBody, text, config, catalog, wanted -> merchantBounds(wanted));
							if (fb == null) { runOnMain(() -> finishInvalidReply(id, player, rawBody, requestGen)); }
							else { final Brain.Parsed fbf = fb; runOnMain(() -> deliverResult(id, player, config, fbf, text, broadcastReply, requestGen)); }
						} else {
							final Brain.Parsed pf = p2; runOnMain(() -> deliverResult(id, player, config, pf, text, broadcastReply, requestGen));
						}
					});
				} catch (RuntimeException retryErr) { finishInvalidReply(id, player, rawBody, requestGen); }
				return;
			}
			final Brain.Parsed result = parsed;
			final String userText = text;
			final boolean publicReply = broadcastReply;
			runOnMain(() -> deliverResult(id, player, config, result, userText, publicReply, requestGen));
		});
	}

	private String buildCatalogText(ShopkeeperConfig config, List<ShopCatalogService.CatalogItem> items) {
		if (items == null || items.isEmpty()) return "";
		Map<String, ShopCatalogService.CatalogItem> byId = new HashMap<>();
		for (ShopCatalogService.CatalogItem item : items) byId.put(item.id(), item);
		StringBuilder sb = new StringBuilder();
		int count = 0;
		for (MerchantBook.Entry e : merchantShopEntries()) {
			ShopCatalogService.CatalogItem item = byId.get(e.itemId);
			if (item == null) continue;
			BigDecimal sell = new BigDecimal(e.sellPrice), buy = new BigDecimal(e.buyPrice);
			sb.append(PromptBuilder.stockCatalogLine(item.id(), item.displayName(), e.stock, sell,
				config.bargain().floorFor(sell), e.buyback ? buy : null,
				e.buyback ? config.bargain().floorFor(buy) : null, e.buyback, item.aliases())).append("\n");
			if (++count >= MAX_CATALOG_LINES) { sb.append("… 还有更多商品，请用 /sk 商店界面查看。\n"); break; }
		}
		return sb.toString().strip();
	}

	private void deliverResult(UUID id, Player player, ShopkeeperConfig config, Brain.Parsed parsed, String userText,
		boolean broadcastReply, long requestGen) {
		if (requestGen != generation) return;
		synchronized (this) { pending.remove(id); inFlight.decrementAndGet(); }
		String name = player.getName();
		MemoryStore memory = store.memory();
		List<String> newFacts = Brain.memory(parsed.raw(), 3, 160);
		List<String> newShared = Brain.sharedFacts(parsed.raw(), 1, 160);
		String at = nowText();
		memory.recordTurn(id, name, userText, parsed.reply(), newFacts, at,
			config.shopkeeper().conversationTurns(), config.shopkeeper().perUserFactLimit(),
			config.shopkeeper().globalFactLimit(), newShared);
		if (broadcastReply) {
			Component publicReply = legacy(config.shopkeeper().replyPrefix() + player.getName() + " → " + parsed.reply());
			for (Player online : Bukkit.getOnlinePlayers()) online.sendMessage(publicReply);
		} else {
			MessageSender.send(player, config, parsed.reply());
		}
		if (parsed.offer() != null) {
			createOffer(player, parsed.offer(), config);
		}
	}

	/** 解析模型报价时的价格边界：buy 在最低售价与原价之间，sell 在最低收购价与默认收购价之间。 */
	BigDecimal[] merchantBounds(Brain.Offer wanted) {
		if (wanted == null) return null;
		MerchantBook.Entry e = merchantEntry(wanted.itemId());
		if (e == null) return null;
		ShopkeeperConfig.Bargain b = store.config().bargain();
		if (wanted.playerSells()) {
			if (!e.buyback) return null;
			BigDecimal high = merchantPrice(e, false);
			if (high == null) return null;
			return new BigDecimal[]{b.floorFor(high), high};
		}
		BigDecimal high = merchantPrice(e, true);
		if (high == null) return null;
		return new BigDecimal[]{b.floorFor(high), high};
	}

	private void createOffer(Player player, Brain.Offer wanted, ShopkeeperConfig config) {
		if (catalog == null || merchantService == null) return;
		Optional<ShopCatalogService.CatalogItem> optional = catalog.find(wanted.itemId());
		if (optional.isEmpty()) return;
		ShopCatalogService.CatalogItem item = optional.get();
		int quantity = Math.max(1, Math.min(wanted.quantity(), config.bargain().maxQuantity()));
		BigDecimal unit = wanted.unitPrice();
		BigDecimal listPrice = item.buyPrice();
		if (unit == null || unit.signum() <= 0) return;
		BigDecimal[] bounds = merchantBounds(wanted);
		if (bounds == null) {
			player.sendMessage(legacy(wanted.playerSells() ? "&7店主不收购这项物品。" : "&7这件商品暂时没有报价。"));
			return;
		}
		BigDecimal floor = bounds[0];
		BigDecimal ceiling = bounds[1];
		if (unit.compareTo(floor) < 0) unit = floor;
		if (unit.compareTo(ceiling) > 0) unit = ceiling;
		unit = unit.setScale(2, RoundingMode.HALF_UP);
		boolean playerSells = wanted.playerSells();
		MerchantBook.Entry stockEntry = merchantEntry(item.id());
		if (stockEntry == null) return;
		if (!playerSells && (!stockEntry.listed || stockEntry.stock <= 0)) { player.sendMessage(legacy("&7这件商品暂时没有上架。")); return; }
		if (playerSells) {
			if (!stockEntry.buyback) { player.sendMessage(legacy("&7店主不收购这项物品。")); return; }
			if (stockEntry.buyLimit <= 0 || stockEntry.boughtQty + quantity > stockEntry.buyLimit) {
				long bought = Math.max(0, stockEntry.boughtQty);
				long limit = Math.max(0, stockEntry.buyLimit);
				player.sendMessage(legacy("&e阿福本周只愿收这项最多 " + limit + " 件，已收 " + bought + " 件" + (limit - bought > 0 ? "，最多还能收 " + (limit - bought) + " 件。" : "，本周名额已用完。")));
				return;
			}
			if (stockEntry.stock + quantity > stockEntry.maxStock) { player.sendMessage(legacy("&7店主仓库放不下这么多。")); return; }
		} else if (stockEntry.stock < quantity) {
			player.sendMessage(legacy("&c店主库存只剩 " + stockEntry.stock + " 个" + stockEntry.displayName + "，卖不了 " + quantity + " 个。"));
			return;
		}
		BigDecimal originalTicket = listPrice.multiply(BigDecimal.valueOf(quantity));
		if (originalTicket.compareTo(config.bargain().maxTicket()) > 0) {
			player.sendMessage(legacy("&7这笔原价 " + economy.format(originalTicket) + " 超过议价上限，请减少数量或直接看 /sk 界面。"));
			return;
		}
		// 报价使用服务器计算的数字；若聊天文字与报价单不一致，以按钮上的正式报价为准。
		String day = LocalDate.now(ZONE).toString();
		int used = store.offers().dailyCount(player.getUniqueId(), item.id(), day);
		if (used >= config.bargain().offersPerItemPerDay()) {
			player.sendMessage(legacy("&7这个商品今天已经谈过 " + used + " 次啦，明天再议价吧。"));
			return;
		}
		BigDecimal goods = unit.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
		BigDecimal tax;
		try { tax = catalog.taxFor(goods); } catch (RuntimeException exception) { tax = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP); }
		BigDecimal charge = playerSells ? goods.subtract(tax) : goods.add(tax);
		OfferBook.Offer offer = store.offers().create(player.getUniqueId(), player.getName(), item, quantity, unit,
			listPrice.toPlainString(), goods.toPlainString(), tax.toPlainString(), goods.toPlainString(), day,
			System.currentTimeMillis(), config.bargain().quoteValidSeconds(), wanted.side());
		Component head = playerSells
			? legacy("&e阿福收购报价：&f" + quantity + " × " + item.displayName() + " &7单价 &e" + unit.toPlainString()
				+ " &7货款 " + goods.toPlainString() + " - 税 " + tax.toPlainString() + " = &e到手 " + charge.toPlainString() + " &7（" + config.bargain().quoteValidSeconds() + " 秒内有效）")
			: legacy("&a店主报价：&f" + quantity + " × " + item.displayName() + " &7单价 &e" + unit.toPlainString()
				+ " &7货款 " + goods.toPlainString() + " + 税 " + tax.toPlainString() + " = &e实付 " + charge.toPlainString() + " &7（" + config.bargain().quoteValidSeconds() + " 秒内有效）");
		Component yes = legacy(playerSells ? "&6&l[打开报价单并确认出售]" : "&a&l[打开报价单并确认购买]")
			.clickEvent(ClickEvent.runCommand("sk offer " + offer.id))
			.hoverEvent(HoverEvent.showText(legacy("&7点击打开这张报价单的交易界面；核对后确认一次")));
		Component no = legacy(" &c&l[取消]").clickEvent(ClickEvent.runCommand("sk cancel " + offer.id))
			.hoverEvent(HoverEvent.showText(legacy("&7取消此报价")));
		player.sendMessage(head.append(Component.text(" ")).append(yes).append(no));
	}

	void confirmOfferFromGui(Player player, String offerId) { confirm(player, offerId); }

	private void confirm(Player player, String offerId) {
		OfferBook book = store.offers();
		OfferBook.Offer offer = book.snapshot(offerId);
		if (offer == null || !offer.playerId.equals(player.getUniqueId().toString())) {
			player.sendMessage(legacy("&c未找到你的这条报价，可能已过期。"));
			return;
		}
		if ("DONE".equals(offer.status)) {
			player.sendMessage(legacy("&7这条报价已经成交过了。"));
			return;
		}
		if (!"OPEN".equals(offer.status)) {
			player.sendMessage(legacy("&7这条报价已过期或正在处理，请重新问店主。"));
			return;
		}
		long now = System.currentTimeMillis();
		if (offer.expiresAt < now) {
			book.expire(offerId);
			player.sendMessage(legacy("&7报价已过期，请重新问店主。"));
			return;
		}
		if (catalog == null || economy == null) {
			player.sendMessage(legacy("&c经济服务不可用，暂时无法成交。"));
			return;
		}
		Optional<ShopCatalogService.CatalogItem> itemOpt = catalog.find(offer.itemId);
		if (itemOpt.isEmpty()) { player.sendMessage(legacy("&c该商品下架了。")); return; }
		BigDecimal unit = new BigDecimal(offer.unitPrice);
		boolean playerSells = "sell".equals(offer.side);
		BigDecimal ceiling = merchantPrice(merchantEntry(offer.itemId), !playerSells);
		ShopkeeperConfig config = store.config();
		if (ceiling == null || unit.compareTo(config.bargain().floorFor(ceiling)) < 0 || unit.compareTo(ceiling) > 0) {
			player.sendMessage(legacy("&c报价异常，已取消。"));
			book.expire(offerId);
			return;
		}
		if (!book.claim(offerId, now)) {
			player.sendMessage(legacy("&7这条报价已被处理或过期。"));
			return;
		}
		if (merchantService == null) {
			book.finish(offerId, false);
			player.sendMessage(legacy("&c店主账户服务不可用。"));
			return;
		}
		TradeOutcome result;
		try {
			result = playerSells
				? merchantService.sell(player, offer.itemId, offer.quantity, unit, "SHOPKEEPER_BARGAIN_SELL")
				: merchantService.buy(player, offer.itemId, offer.quantity, unit, "SHOPKEEPER_BARGAIN_BUY");
		} catch (RuntimeException exception) {
			book.finish(offerId, false);
			getLogger().warning("议价成交异常: " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
			player.sendMessage(legacy("&c成交过程出错，没有扣款或扣货，请稍后再试。"));
			return;
		}
		if (result.success()) {
			book.finish(offerId, true);
			afterTrade(player, result, merchantEntry(offer.itemId), playerSells);
			store.memory().recordPurchaseNote(player.getUniqueId(), player.getName(),
				"曾与店主议价" + (playerSells ? "卖 " : "买 ") + itemOpt.get().displayName() + "，成交单价 " + result.unitPrice().toPlainString());
			player.sendMessage(legacy("&a成交！&7" + result.message()));
		} else {
			book.finish(offerId, false);
			player.sendMessage(legacy("&c没成交：&7" + result.message()));
			if (result.message() != null && (result.message().contains("余额不足") || result.message().contains("背包") || result.message().contains("现金不足")))
				player.sendMessage(legacy("&7报价仍然有效，处理好后可以再点确认；过期则需重新问我。"));
		}
	}

	private void finishWithFailure(UUID id, Player player, String message, long requestGen) {
		if (requestGen != generation) return;
		synchronized (this) { pending.remove(id); inFlight.decrementAndGet(); }
		String safe = LlmClient.truncate(LlmClient.normalize(message), 250);
		if (player.isOnline()) {
			player.sendMessage(legacy("&c店主刚才走神了：&7" + safe + " &8(可稍后再问)"));
		}
		getLogger().warning("LLM 请求失败: " + safe);
	}

	private void finishInvalidReply(UUID id, Player player, String rawBody, long requestGen) {
		if (requestGen != generation) return;
		synchronized (this) { pending.remove(id); inFlight.decrementAndGet(); }
		if (player.isOnline()) {
			player.sendMessage(legacy("&c店主刚才没听清（回复格式异常），请再问一次。"));
		}
		getLogger().warning("LLM 返回无法解析: " + LlmClient.truncate(LlmClient.normalize(rawBody), 300));
	}

	void runOnMain(Runnable runnable) {
		try {
			if (!isEnabled()) return;
			getServer().getScheduler().runTask(this, runnable);
		} catch (IllegalPluginAccessException ignored) {
		}
	}

	static String rootMessage(Throwable throwable) {
		Throwable current = throwable;
		while (current != null && current.getCause() != null
			&& (current instanceof java.util.concurrent.CompletionException || current instanceof java.util.concurrent.ExecutionException)) {
			current = current.getCause();
		}
		if (current == null) return "未知错误";
		String message = current.getMessage();
		return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
	}

	private static Component legacy(String text) {
		return LegacyComponentSerializer.legacyAmpersand().deserialize(text == null ? "" : text);
	}

	/** 私发回复，带店主名前缀；不回显系统提示或 API 错误细节。 */
	private static final class MessageSender {
		static void send(Player player, ShopkeeperConfig config, String reply) {
			if (!player.isOnline()) return;
			player.sendMessage(legacy(config.shopkeeper().replyPrefix() + reply));
		}
	}
}
