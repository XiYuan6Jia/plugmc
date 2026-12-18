package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.util.Map;

/** 一家虚拟公司的静态配置（来自 config.yml 的 companies.<CODE>）。 */
public record CompanySpec(
	String code,
	String name,
	String material,
	String tagline,
	int totalShares,
	int initialInventory,
	BigDecimal initialValue,
	BigDecimal marketCapital,
	BigDecimal operatingCost,
	BigDecimal profitShare,
	BigDecimal priceImpact,
	String dividendItem,
	BigDecimal dividendUnitValue,
	Map<String, BigDecimal> eventIncome,
	BigDecimal defaultIncome
) {
	public CompanySpec {
		eventIncome = eventIncome == null ? Map.of() : Map.copyOf(eventIncome);
		if (totalShares <= 0) {
			throw new IllegalArgumentException("total-shares 必须大于 0：" + code);
		}
		if (initialInventory < 0 || initialInventory > totalShares) {
			throw new IllegalArgumentException("initial-inventory 必须在 0 与 total-shares 之间：" + code);
		}
		if (initialValue == null || initialValue.signum() <= 0) {
			throw new IllegalArgumentException("initial-value 必须为正数：" + code);
		}
		if (dividendUnitValue == null || dividendUnitValue.signum() <= 0) {
			throw new IllegalArgumentException("dividend-unit-value 必须为正数：" + code);
		}
		if (dividendItem == null || dividendItem.isBlank()) {
			throw new IllegalArgumentException("缺少 dividend-item：" + code);
		}
	}

	/** 某个真实事件 key 对应的经营收入；未列出时用 default。 */
	public BigDecimal incomeFor(String key) {
		BigDecimal value = eventIncome.get(key);
		if (value != null) {
			return value;
		}
		return defaultIncome == null ? BigDecimal.ZERO : defaultIncome;
	}
}
