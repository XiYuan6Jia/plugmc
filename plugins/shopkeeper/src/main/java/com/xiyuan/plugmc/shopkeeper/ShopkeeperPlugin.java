package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.economy.api.EconomyTransactionEvent;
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

/** AI 店主：私聊、讨价还价、按 UUID 持久化记忆（可按配置互通）。 */
public final class ShopkeeperPlugin extends JavaPlugin implements Listener {
	private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final int MAX_CATALOG_LINES = 120;

	private Store store;
	private LlmClient llmClient;
	private volatile EconomyService economy;
	private volatile ShopCatalogService catalog;
	private final Map<UUID, PendingAsk> pending = new HashMap<>();
	private final Map<UUID, Long> lastRequestAt = new HashMap<>();
	private final Map<UUID, Integer> dailyModelRequests = new HashMap<>();
	private final Map<UUID, String> requestDay = new HashMap<>();
	private final Deque<Long> globalRequests = new ArrayDeque<>();
	private final Deque<Long> globalFailures = new ArrayDeque<>();
	private long lastFailureNoticeAt;
	private final AtomicInteger inFlight = new AtomicInteger();
	private long generation;
	private boolean hooksRegistered;

	private static final class PendingAsk {
		String text;
		String playerName;
		long gen;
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
		economy = Bukkit.getServicesManager().load(EconomyService.class);
		catalog = Bukkit.getServicesManager().load(ShopCatalogService.class);
		if (economy == null || catalog == null) {
			getLogger().severe("economy 或经济议价 API 未注册，请确认 economy >= 0.9.0 已启用；AI 店主停用。");
			getServer().getPluginManager().disablePlugin(this);
			return;
		}
		getServer().getPluginManager().registerEvents(this, this);
		getLogger().info("AI 店主 已启用: name=" + store.config().shopkeeper().name()
			+ " model=" + store.config().api().model()
			+ " endpoint=" + store.config().api().endpoint()
			+ " apiKey=" + store.readSecretsMasked()
			+ " 商品=" + catalog.catalog().size()
			+ " 顾客记忆=" + store.memory().userCount());
		if (store.config().api().apiKey().isBlank()) {
			getLogger().warning("未配置 API 密钥：请把 SHOPKEEPER_API_KEY 写入 " + getDataFolder().toPath().resolve("secrets.env") + " 后 /sk reload");
		}
		startExpirySweep();
	}

	@Override
	public void onDisable() {
		generation++;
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

	@EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
	public void onChat(AsyncChatEvent event) {
		String message = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
		String lower = message.toLowerCase(Locale.ROOT);
		if (lower.startsWith("@店主 ") || lower.startsWith("@shopkeeper ")) {
			int prefix = lower.startsWith("@店主 ") ? 4 : 12;
			String text = message.substring(prefix).trim();
			getServer().getScheduler().runTask(this, () -> {
				if (event.getPlayer().isOnline()) {
					ask(event.getPlayer(), text);
				}
			});
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onJoin(PlayerJoinEvent event) {
		ShopkeeperConfig config = store.config();
		if (config == null || !config.shopkeeper().joinHint()) {
			return;
		}
		Player player = event.getPlayer();
		String text = config.shopkeeper().joinHintMessage()
			.replace("{name}", config.shopkeeper().name())
			.replace("{player}", player.getName());
		player.sendMessage(legacy(text));
	}

	@EventHandler(ignoreCancelled = true)
	public void onPurchase(EconomyTransactionEvent event) {
		ShopkeeperConfig config = store.config();
		if (config == null || !config.events().recordSystemShopPurchases()) {
			return;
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

	/** /sk <内容> 主入口；/shopkeeper 同义。 */
	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!"shopkeeper".equalsIgnoreCase(command.getName())) {
			return false;
		}
		String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
		switch (sub) {
			case "status" -> status(sender);
			case "reload" -> reload(sender);
			case "memory" -> memoryCommand(sender, args);
			case "forget" -> forgetCommand(sender, args);
			case "chat" -> chatCommand(sender, args);
			case "selftest" -> selfTest(sender);
			case "confirm" -> confirmCommand(sender, args);
			case "cancel" -> cancelCommand(sender, args);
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
				ask(player, String.join(" ", args).trim());
			}
		}
		return true;
	}

	private void help(CommandSender sender) {
		sender.sendMessage("AI 店主命令：/sk <内容> 聊天或砍价（例 /sk 你好）；/sk confirm <编号> 确认报价；/sk cancel <编号> 取消；");
		sender.sendMessage("/store 系统商店；管理: /sk status | reload | memory <玩家> | forget <玩家> | selftest");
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
		ShopkeeperConfig config = store.config();
		sender.sendMessage("AI 店主 " + config.shopkeeper().name() + " | endpoint=" + config.api().endpoint()
			+ " | model=" + config.api().model() + " | apiKey=" + store.readSecretsMasked());
		sender.sendMessage("记忆: " + store.memory().userCount() + " 位顾客 | 公共记忆 " + store.memory().snapshotShared().size()
			+ " 条 | 待确认报价 " + store.offers().openCount() + " | 正在请求 " + inFlight.get()
			+ " | 商品 " + (catalog == null ? 0 : catalog.catalog().size()));
		sender.sendMessage("折扣上限 " + Math.round(config.bargain().maxDiscount() * 100) + "% | maxTicket=" + config.bargain().maxTicket() + " | 单件每日还价 " + config.bargain().offersPerItemPerDay() + " 次");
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
	}

	private void ask(Player player, String rawText) {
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
				parsed = Brain.parse(body, config, catalog);
			} catch (RuntimeException exception) {
				parsed = null;
			}
			if (parsed == null) {
				final String rawBody = body;
				runOnMain(() -> finishInvalidReply(id, player, rawBody, requestGen));
				return;
			}
			final Brain.Parsed result = parsed;
			final String userText = text;
			runOnMain(() -> deliverResult(id, player, config, result, userText, requestGen));
		});
	}

	private String buildCatalogText(ShopkeeperConfig config, List<ShopCatalogService.CatalogItem> items) {
		if (items == null || items.isEmpty()) return "";
		StringBuilder sb = new StringBuilder();
		int count = 0;
		for (ShopCatalogService.CatalogItem item : items) {
			if (item.buyPrice() == null || item.buyPrice().signum() <= 0) continue;
			sb.append(PromptBuilder.catalogLine(config.bargain(), item.id(), item.displayName(), item.buyPrice(),
				item.dailyBuyLimit(), item.aliases())).append("\n");
			if (++count >= MAX_CATALOG_LINES) {
				sb.append("… 还有更多商品，请让顾客用 /shop 查看。\n");
				break;
			}
		}
		return sb.toString().strip();
	}

	private void deliverResult(UUID id, Player player, ShopkeeperConfig config, Brain.Parsed parsed, String userText, long requestGen) {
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
		MessageSender.send(player, config, parsed.reply());
		if (parsed.offer() != null) {
			createOffer(player, parsed.offer(), config);
		}
	}

	private void createOffer(Player player, Brain.Offer wanted, ShopkeeperConfig config) {
		if (catalog == null) return;
		Optional<ShopCatalogService.CatalogItem> optional = catalog.find(wanted.itemId());
		if (optional.isEmpty()) return;
		ShopCatalogService.CatalogItem item = optional.get();
		int quantity = Math.max(1, Math.min(wanted.quantity(), config.bargain().maxQuantity()));
		BigDecimal unit = wanted.unitPrice();
		BigDecimal listPrice = item.buyPrice();
		if (unit == null || unit.signum() <= 0) return;
		BigDecimal floor = config.bargain().floorFor(listPrice);
		if (unit.compareTo(floor) < 0) unit = floor;
		if (unit.compareTo(listPrice) > 0) unit = listPrice;
		unit = unit.setScale(2, RoundingMode.HALF_UP);
		BigDecimal originalTicket = listPrice.multiply(BigDecimal.valueOf(quantity));
		if (originalTicket.compareTo(config.bargain().maxTicket()) > 0) {
			player.sendMessage(legacy("&7这笔原价 " + economy.format(originalTicket) + " 超过议价上限，请减少数量或去 /shop。"));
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
		BigDecimal charge = goods.add(tax);
		OfferBook.Offer offer = store.offers().create(player.getUniqueId(), player.getName(), item, quantity, unit,
			listPrice.toPlainString(), goods.toPlainString(), tax.toPlainString(), charge.toPlainString(), day,
			System.currentTimeMillis(), config.bargain().quoteValidSeconds());
		Component head = legacy("&a店主报价：&f" + quantity + " × " + item.displayName() + " &7单价 &e" + unit.toPlainString()
			+ " &7货款 " + goods.toPlainString() + " + 税 " + tax.toPlainString() + " = &e" + charge.toPlainString() + " &7（" + config.bargain().quoteValidSeconds() + " 秒内有效）");
		Component yes = legacy("&a&l[确认购买]").clickEvent(ClickEvent.runCommand("sk confirm " + offer.id))
			.hoverEvent(HoverEvent.showText(legacy("&7点击扣款并领取商品；只能确认一次")));
		Component no = legacy(" &c&l[取消]").clickEvent(ClickEvent.runCommand("sk cancel " + offer.id))
			.hoverEvent(HoverEvent.showText(legacy("&7不购买，取消此报价")));
		player.sendMessage(head.append(Component.text(" ")).append(yes).append(no));
	}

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
		BigDecimal list = itemOpt.get().buyPrice();
		ShopkeeperConfig config = store.config();
		if (unit.compareTo(config.bargain().floorFor(list)) < 0 || unit.compareTo(list) > 0) {
			player.sendMessage(legacy("&c报价异常，已取消。"));
			book.expire(offerId);
			return;
		}
		if (!book.claim(offerId, now)) {
			player.sendMessage(legacy("&7这条报价已被处理或过期。"));
			return;
		}
		ShopCatalogService.BargainResult result;
		try {
			result = catalog.bargainBuy(player, offer.itemId, offer.quantity, unit);
		} catch (RuntimeException exception) {
			book.finish(offerId, false);
			getLogger().warning("议价成交异常: " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
			player.sendMessage(legacy("&c成交过程出错，没有扣款，请稍后再试。"));
			return;
		}
		if (result.success()) {
			book.finish(offerId, true);
			String line = "议价成交 " + result.quantity() + " × " + itemOpt.get().displayName() + " 单价 " + result.unitPrice().toPlainString()
				+ "，货款 " + result.goodsTotal().toPlainString() + "，税 " + result.tax().toPlainString()
				+ "，实付 " + result.charge().toPlainString() + (result.bankPaid().signum() > 0 ? "（银行抵扣 " + result.bankPaid().toPlainString() + "）" : "");
			store.memory().addPurchase(player.getUniqueId(), player.getName(), line, nowText());
			player.sendMessage(legacy("&a成交！&7" + (result.quantity() < offer.quantity ? "背包只放得下 " + result.quantity() + " 个，其余已退款。" : "物品已放入背包。")));
			if (result.quantity() > 0 && offer.quantity > 0) {
				store.memory().recordPurchaseNote(player.getUniqueId(), player.getName(),
					"曾与店主议价买 " + itemOpt.get().displayName() + "，成交单价 " + result.unitPrice().toPlainString());
			}
		} else {
			book.finish(offerId, false);
			// Economy API 已经直接把中文原因发给玩家；再给一个重新发起提示。
			if (result.code() == ShopCatalogService.ResultCode.DAILY_LIMIT_EXCEEDED
				|| result.code() == ShopCatalogService.ResultCode.INSUFFICIENT_BALANCE
				|| result.code() == ShopCatalogService.ResultCode.INVENTORY_FULL) {
				player.sendMessage(legacy("&7报价仍然有效，处理好后可以再点确认；过期则需重新问我。"));
			}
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
