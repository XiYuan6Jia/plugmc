package com.xiyuan.plugmc.shopkeeper;

import org.bukkit.configuration.file.FileConfiguration;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 配置快照；密钥只从环境变量或数据目录 secrets.env 取，配置示例里永远为空。 */
public record ShopkeeperConfig(
	Api api,
	Shopkeeper shopkeeper,
	Bargain bargain,
	Limits limits,
	Events events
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
				config.getBoolean("shopkeeper.join-hint", true),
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
			new Events(config.getBoolean("events.record-system-shop-purchases", true))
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
