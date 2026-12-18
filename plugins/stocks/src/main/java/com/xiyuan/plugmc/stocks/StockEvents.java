package com.xiyuan.plugmc.stocks;

import java.math.BigDecimal;
import java.util.List;

/**
 * 真实服务器活动 → 公司经营收入 的映射。纯函数放这里方便单测；Bukkit 事件监听见 {@link StockListener}。
 */
final class StockEvents {
	private StockEvents() {
	}

	/** 一条待入账的经营事件：哪家公司、哪个事件 key、数量、谁做的、展示文案。 */
	record BusinessEvent(String code, String key, long quantity, java.util.UUID actor, String text) {
	}

	/** 把 news 的实时累计值（本周）与上次基线做差，得到新增的矿物/农作物事件。 */
	static void diffInto(String companyCode, String prefix, java.util.Map<String, Long> current, java.util.Map<String, Long> baseline, List<BusinessEvent> out) {
		if (current == null || baseline == null) {
			return;
		}
		for (var entry : current.entrySet()) {
			long now = entry.getValue() == null ? 0 : entry.getValue();
			long was = baseline.getOrDefault(entry.getKey(), 0L);
			if (now > was) {
				out.add(new BusinessEvent(companyCode, entry.getKey(), now - was, null, prefix + entry.getKey()));
				baseline.put(entry.getKey(), now);
			}
		}
		baseline.keySet().retainAll(current.keySet());
	}

	record LedgerEntry(String account, BigDecimal delta) {
	}

	record TradeContribution(String label, BigDecimal grossWithoutTax) {
	}

	/**
	 * 把 economy 的一笔成交类事务映射为「商行营收的成交总额（不含税）」。
	 * 只认商店/市场/拍卖/收购的成交；/pay、上架费、退款、撤单、流拍、股票买卖本身都不算（返回 null）。
	 */
	static TradeContribution tradeContribution(String reason, List<LedgerEntry> entries) {
		if (reason == null) {
			return null;
		}
		BigDecimal tax = taxIn(entries);
		return switch (reason) {
			// 买家付出 = 货款 + 税；市场成交买家付的就是总价（含税由卖家承担），不再减税
			case "SHOP_BUY", "SHOP_BARGAIN" -> new TradeContribution("系统商店购买", playerNet(entries, false).subtract(tax).max(BigDecimal.ZERO));
			case "SHOP_SELL" -> new TradeContribution("系统商店出售", playerNet(entries, true).add(tax));
			case "MARKET_BUY" -> new TradeContribution("玩家市场成交", playerNet(entries, false));
			case "AUCTION_SETTLE" -> new TradeContribution("拍卖成交", escrowOutflow(entries, "escrow:AUCTION"));
			case "AUCTION_BUYOUT" -> new TradeContribution("拍卖一口价成交", playerNet(entries, false));
			case "ORDER_FILL" -> new TradeContribution("收购订单成交", playerNet(entries, true).add(tax));
			default -> null;
		};
	}

	/** 玩家账户净流出（买入方）；或净流入（卖出方）。 */
	private static BigDecimal playerNet(List<LedgerEntry> entries, boolean inflow) {
		BigDecimal sum = BigDecimal.ZERO;
		for (LedgerEntry entry : entries) {
			if (entry.account() == null || !entry.account().startsWith("player:") || entry.delta() == null) continue;
			if (inflow && entry.delta().signum() > 0) sum = sum.add(entry.delta());
			if (!inflow && entry.delta().signum() < 0) sum = sum.add(entry.delta().negate());
		}
		return sum;
	}

	private static BigDecimal taxIn(List<LedgerEntry> entries) {
		BigDecimal sum = BigDecimal.ZERO;
		for (LedgerEntry entry : entries) {
			if ("system:TAX".equals(entry.account()) && entry.delta() != null && entry.delta().signum() > 0) {
				sum = sum.add(entry.delta());
			}
		}
		return sum;
	}

	private static BigDecimal escrowOutflow(List<LedgerEntry> entries, String account) {
		BigDecimal sum = BigDecimal.ZERO;
		for (LedgerEntry entry : entries) {
			if (account.equals(entry.account()) && entry.delta() != null && entry.delta().signum() < 0) {
				sum = sum.add(entry.delta().negate());
			}
		}
		return sum;
	}
}
