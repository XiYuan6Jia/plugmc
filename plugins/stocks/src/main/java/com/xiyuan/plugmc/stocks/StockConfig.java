package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.stocks.core.CompanySpec;
import com.xiyuan.plugmc.stocks.core.MarketConfig;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 读取 config.yml 为纯 Java 的 MarketConfig + CompanySpec 列表。 */
final class StockConfig {
	private StockConfig() {
	}

	record Loaded(MarketConfig market, Map<String, CompanySpec> companies, long newsPollSeconds, boolean autoSettle) {
	}

	static Loaded load(FileConfiguration config, int decimals) {
		long period = parsePeriod(config.getString("settlement.period", "1d"));
		MarketConfig market = new MarketConfig(
			decimals,
			dec(config.getString("trading.half-spread", "0.005")),
			dec(config.getString("trading.trade-tax-rate", "0.0")),
			dec(config.getString("trading.trade-revenue-rate", "0.05")),
			config.getInt("trading.max-order-shares", 50),
			dec(config.getString("trading.max-holding-ratio", "0.0")),
			dec(config.getString("trading.per-player-cycle-cap", "0.0")),
			period,
			config.getInt("kline.max-days", 30),
			Math.max(10, config.getInt("feed.capacity", 60)),
			Math.max(20, config.getInt("records.global-trades", 200)),
			Math.max(10, config.getInt("records.per-player-history", 100))
		);
		Map<String, CompanySpec> companies = new LinkedHashMap<>();
		ConfigurationSection root = config.getConfigurationSection("companies");
		if (root == null) {
			throw new IllegalStateException("config.yml 缺少 companies 配置");
		}
		for (String rawCode : root.getKeys(false)) {
			String code = rawCode.toUpperCase(java.util.Locale.ROOT);
			ConfigurationSection sec = root.getConfigurationSection(rawCode);
			if (sec == null) continue;
			Map<String, BigDecimal> incomes = new LinkedHashMap<>();
			ConfigurationSection incomeSec = sec.getConfigurationSection("event-income");
			if (incomeSec != null) {
				for (String key : incomeSec.getKeys(false)) {
					incomes.put(key, dec(incomeSec.getString(key, "0")));
				}
			}
			BigDecimal defaultIncome = incomes.remove("default");
			CompanySpec spec = new CompanySpec(
				code,
				sec.getString("name", code),
				sec.getString("material", "PAPER"),
				sec.getString("tagline", ""),
				sec.getInt("total-shares"),
				sec.getInt("initial-inventory"),
				dec(sec.getString("initial-value", "0")),
				dec(sec.getString("market-capital", "0")),
				dec(sec.getString("operating-cost", "0")),
				dec(sec.getString("profit-share", "0.5")),
				dec(sec.getString("price-impact", "1.0")),
				sec.getString("dividend-item", ""),
				dec(sec.getString("dividend-unit-value", "1")),
				incomes,
				defaultIncome
			);
			companies.put(code, spec);
		}
		if (companies.isEmpty()) {
			throw new IllegalStateException("config.yml 的 companies 为空");
		}
		return new Loaded(
			market,
			companies,
			Math.max(1, config.getLong("feed.news-poll-seconds", 5)),
			config.getBoolean("settlement.auto-settle", true)
		);
	}

	private static BigDecimal dec(String raw) {
		if (raw == null || raw.isBlank()) {
			return BigDecimal.ZERO;
		}
		return new BigDecimal(raw.trim());
	}

	private static final Pattern PERIOD = Pattern.compile("^\\s*(\\d+)\\s*([mhd])\\s*$", Pattern.CASE_INSENSITIVE);

	/** 解析 "1d" / "1h" / "30m" 为毫秒；默认 1 天。 */
	static long parsePeriod(String raw) {
		if (raw == null) return 86_400_000L;
		Matcher m = PERIOD.matcher(raw);
		if (!m.matches()) {
			throw new IllegalStateException("settlement.period 格式无效：" + raw + "（示例 1d / 1h / 30m）");
		}
		long n = Long.parseLong(m.group(1));
		if (n <= 0) throw new IllegalStateException("settlement.period 必须大于 0");
		return switch (m.group(2).toLowerCase(java.util.Locale.ROOT)) {
			case "d" -> n * 86_400_000L;
			case "h" -> n * 3_600_000L;
			default -> n * 60_000L;
		};
	}
}
