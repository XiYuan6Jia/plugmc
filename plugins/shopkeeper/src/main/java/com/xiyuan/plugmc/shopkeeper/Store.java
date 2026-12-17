package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.economy.api.EconomyService;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 插件配置加载和主线程内存状态。所有网络调用在独立字段（LlmClient）异步完成。 */
final class Store {
	private final JavaPlugin plugin;
	private final Path dataDirectory;
	private volatile ShopkeeperConfig config;
	private volatile MemoryStore memory;
	private volatile OfferBook offers;
	private volatile MerchantBook merchant;
	private final Path configPath;
	private final Path memoryPath;
	private final Path offersPath;
	private final Path merchantPath;

	Store(JavaPlugin plugin) {
		this.plugin = plugin;
		this.dataDirectory = plugin.getDataFolder().toPath();
		this.configPath = dataDirectory.resolve("config.yml");
		this.memoryPath = dataDirectory.resolve("memory.json");
		this.offersPath = dataDirectory.resolve("offers.json");
		this.merchantPath = dataDirectory.resolve("merchant.json");
	}

	ShopkeeperConfig config() {
		return config;
	}

	MemoryStore memory() {
		return memory;
	}

	OfferBook offers() {
		return offers;
	}

	MerchantBook merchant() {
		return merchant;
	}

	void loadAll() throws IOException {
		Files.createDirectories(dataDirectory);
		if (!Files.isRegularFile(configPath)) {
			plugin.saveResource("config.yml", false);
		}
		this.config = reloadConfig();
		this.memory = new MemoryStore(memoryPath);
		this.memory.load();
		this.offers = new OfferBook(offersPath);
		this.offers.load();
		this.merchant = new MerchantBook(merchantPath);
		this.merchant.load();
	}

	ShopkeeperConfig reloadConfig() throws IOException {
		String key = Secrets.resolveApiKey(dataDirectory);
		if (!Files.isRegularFile(configPath)) {
			return ShopkeeperConfig.load(plugin.getConfig(), key);
		}
		plugin.reloadConfig();
		return ShopkeeperConfig.load(plugin.getConfig(), key);
	}

	/** 将本地 .local/shopkeeper/workbuddy.env 转成只保留密钥到 secrets.env 的工具逻辑；只在部署脚本使用。 */
	static String secretsContentFrom(String apiKey) {
		return "# 仅测试服插件数据目录使用，不要上传到仓库或聊天。换 Key 时直接改这一行并 /sk reload。\n"
			+ Secrets.ENV_NAME + "=" + (apiKey == null ? "" : apiKey.strip()) + "\n";
	}

	String formatMoney(EconomyService economy, java.math.BigDecimal amount) {
		return economy == null ? amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() : economy.format(amount);
	}

	String readSecretsMasked() {
		try {
			String key = Secrets.resolveApiKey(dataDirectory);
			return key.isBlank() ? "未配置" : "已配置（长度 " + key.length() + "）";
		} catch (RuntimeException exception) {
			return "读取失败";
		}
	}
}
