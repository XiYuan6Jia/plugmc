package com.xiyuan.plugmc.shopkeeper;

import org.bukkit.configuration.file.FileConfiguration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 配置快照；密钥只从环境变量或数据目录 secrets.env 取，配置示例里永远为空。 */
public record ShopkeeperConfig(
	Api api,
	Shopkeeper shopkeeper,
	Bargain bargain,
	Limits limits,
	Events events,
	Chat chat,
	Welcome welcome,
	Banter banter,
	Shop shop,
	Weekly weekly
) {
	public record Api(String baseUrl, String model, String apiKey, double temperature, int maxTokens, int timeoutSeconds) {
		public String endpoint() {
			String base = baseUrl == null ? "" : baseUrl.trim();
			while (base.endsWith("/")) {
				base = base.substring(0, base.length() - 1);
			}
			return base.endsWith("/chat/completions") ? base : base + "/chat/completions";
		}
	}

	public record Shopkeeper(
		String name, String replyPrefix, int conversationTurns, int globalFactLimit, int perUserFactLimit,
		int maxMessageLength, boolean joinHint, String joinHintMessage,
		boolean shareUserMemories, int sharedUserMemoryLimit
	) {
	}

	public record Bargain(double maxDiscount, BigDecimal maxTicket, int offersPerItemPerDay, int quoteValidSeconds, int maxQuantity) {
		public BigDecimal floorFor(BigDecimal listPrice) {
			if (listPrice == null || listPrice.signum() <= 0) {
				return BigDecimal.ZERO;
			}
			BigDecimal floor = listPrice.multiply(BigDecimal.ONE.subtract(BigDecimal.valueOf(maxDiscount)));
			return floor.setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("0.01")).min(listPrice);
		}
		public BigDecimal clampOffer(BigDecimal offer, BigDecimal listPrice) {
			if (offer == null || offer.signum() <= 0 || listPrice == null || listPrice.signum() <= 0) {
				return null;
			}
			return offer.max(floorFor(listPrice)).min(listPrice).setScale(2, RoundingMode.HALF_UP);
		}
	}

	public record Limits(int cooldownSeconds, int dailyModelRequests, int globalModelRequestsPerMinute) {
	}

	public record Events(boolean recordSystemShopPurchases) {
	}

	/** 原聊天机器人（小页）的工作并入店主：@npc 公开聊天、进服欢迎、公开聊天随机接话。 */
	public record Chat(String triggerPrefix, boolean broadcast, boolean disableLegacyLlmChat) {
	}

	public record Welcome(boolean enabled, String message, boolean broadcast) {
	}

	/** 店主自己的账户与 GUI 商店：真实库存、真实现金；默认售价/收购价从目录生成，初始配给仅首次发放。 */
	public record Shop(boolean enabled, String accountKey, boolean grantOnInit, BigDecimal openingCoins, List<String> starterStock) {
		public Shop {
			starterStock = starterStock == null ? java.util.List.of() : java.util.List.copyOf(starterStock);
		}
	}

	/** 每周 AI 店主复盘：根据新闻产出、库存与上周交易量决定上架清单与价格。 */
	public record Weekly(boolean enabled, int maxListed, double maxSellFactor, double minSellFactor, double maxBuybackFactor, double minBuybackFactor, int maxTokens) {
		public Weekly {
			maxListed = Math.max(1, Math.min(64, maxListed));
			maxSellFactor = Math.max(1.0, Math.min(2.0, maxSellFactor));
			minSellFactor = Math.max(0.3, Math.min(1.0, minSellFactor));
			maxBuybackFactor = Math.max(0.1, Math.min(1.0, maxBuybackFactor));
			minBuybackFactor = Math.max(0.05, Math.min(maxBuybackFactor, minBuybackFactor));
			maxTokens = Math.max(256, Math.min(4096, maxTokens));
		}
	}

	public record Banter(
		boolean enabled, boolean systemChat, boolean ignoreJoinLeave, double chance,
		int cooldownSeconds, int maxPerWindow, int windowSeconds, int minLength, int maxTokens,
		boolean broadcast, String systemPrompt
	) {
	}

	private static final String DEFAULT_TRIGGER = "@npc";
	private static final String DEFAULT_WELCOME =
		"欢迎 {player} 加入服务器！我是常驻 AI 店主「{name}」，聊天栏输入 @npc 可以找我聊天，或者 /sk 私聊、还价。";
	private static final String DEFAULT_BANTER_PROMPT =
		"你是 Minecraft 测试服里的 AI 店主「{name}」（也负责以前常驻聊天 NPC「小页」的聊天工作）。"
			+ "请对玩家刚说的这句话做一句简短、幽默、友善的回应，最多 40 字，不要人身攻击，不要复述原句，"
			+ "不要编造成交或承诺。只输出这一句话，不要 JSON，不要 Markdown。";

	public static ShopkeeperConfig load(FileConfiguration config, String apiKeyOverride) {
		String configuredKey = config.getString("api.api-key", "");
		String resolvedKey = apiKeyOverride != null && !apiKeyOverride.isBlank() ? apiKeyOverride.trim() : configuredKey.trim();
		return new ShopkeeperConfig(
			new Api(
				config.getString("api.base-url", "https://copilot.tencent.com/v2"),
				config.getString("api.model", "deepseek-v4.1-flash"),
				resolvedKey,
				clamp(config.getDouble("api.temperature", 0.55), 0.0, 1.5),
				clamp(config.getInt("api.max-tokens", 420), 64, 2048),
				clamp(config.getInt("api.timeout-seconds", 40), 3, 120)
			),
			new Shopkeeper(
				config.getString("shopkeeper.name", "阿福"),
				config.getString("shopkeeper.reply-prefix", "&e[阿福] &r"),
				clamp(config.getInt("shopkeeper.conversation-turns", 6), 0, 12),
				clamp(config.getInt("shopkeeper.global-fact-limit", 30), 0, 80),
				clamp(config.getInt("shopkeeper.per-user-fact-limit", 20), 0, 40),
				clamp(config.getInt("shopkeeper.max-message-length", 180), 10, 300),
				config.getBoolean("shopkeeper.join-hint", false),
				config.getString("shopkeeper.join-hint-message", "&eAI店主 {name} 营业啦！&7输入 &f/sk <内容> &7找我聊天、砍价。"),
				config.getBoolean("shopkeeper.share-user-memories", true),
				clamp(config.getInt("shopkeeper.shared-user-memory-limit", 16), 0, 80)
			),
			new Bargain(
				clamp(config.getDouble("bargain.max-discount", 0.15), 0.0, 0.50),
				decimal(config.getString("bargain.max-ticket", "1200.00"), new BigDecimal("1200.00")),
				clamp(config.getInt("bargain.offers-per-item-per-day", 4), 1, 30),
				clamp(config.getInt("bargain.quote-valid-seconds", 120), 15, 900),
				clamp(config.getInt("bargain.max-quantity", 256), 1, 2304)
			),
			new Limits(
				clamp(config.getInt("limits.cooldown-seconds", 3), 0, 120),
				clamp(config.getInt("limits.daily-model-requests", 80), 1, 2000),
				clamp(config.getInt("limits.global-model-requests-per-minute", 20), 1, 600)
			),
			new Events(config.getBoolean("events.record-system-shop-purchases", true)),
			new Chat(
				config.getString("chat.trigger-prefix", DEFAULT_TRIGGER),
				config.getBoolean("chat.broadcast", true),
				config.getBoolean("chat.disable-legacy-llm-chat", true)
			),
			new Welcome(
				config.getBoolean("welcome.enabled", true),
				config.getString("welcome.message", DEFAULT_WELCOME),
				config.getBoolean("welcome.broadcast", true)
			),
			new Banter(
				config.getBoolean("banter.enabled", true),
				config.getBoolean("banter.system-chat", true),
				config.getBoolean("banter.ignore-join-leave", true),
				clamp(config.getDouble("banter.chance", 0.12), 0.0, 1.0),
				clamp(config.getInt("banter.cooldown-seconds", 45), 0, 600),
				clamp(config.getInt("banter.max-per-window", 3), 0, 100),
				clamp(config.getInt("banter.window-seconds", 300), 10, 3600),
				clamp(config.getInt("banter.min-length", 3), 0, 100),
				clamp(config.getInt("banter.max-tokens", 80), 16, 512),
				config.getBoolean("banter.broadcast", true),
				config.getString("banter.system-prompt", DEFAULT_BANTER_PROMPT)
			),
			new Shop(
				config.getBoolean("shop.enabled", true),
				config.getString("shop.account-key", "shopkeeper:afu"),
				config.getBoolean("shop.grant-on-init", true),
				decimal(config.getString("shop.opening-coins", "800.00"), new BigDecimal("800.00")),
				config.getStringList("shop.starter-stock")
			),
			new Weekly(
				config.getBoolean("weekly.enabled", true),
				config.getInt("weekly.max-listed", 24),
				config.getDouble("weekly.max-sell-factor", 1.15),
				config.getDouble("weekly.min-sell-factor", 0.85),
				config.getDouble("weekly.max-buyback-factor", 0.55),
				config.getDouble("weekly.min-buyback-factor", 0.30),
				config.getInt("weekly.max-tokens", 1600)
			)
		);
	}

	private static BigDecimal decimal(String text, BigDecimal fallback) {
		try {
			BigDecimal value = new BigDecimal(text.trim());
			return value.signum() > 0 ? value : fallback;
		} catch (RuntimeException ignored) {
			return fallback;
		}
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}
}
