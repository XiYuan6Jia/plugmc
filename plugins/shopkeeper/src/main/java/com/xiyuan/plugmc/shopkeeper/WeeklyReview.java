package com.xiyuan.plugmc.shopkeeper;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 每周 AI 定价复盘：解析模型给出的上架集合与调价，并强制收敛到服务器允许的区间。 */
final class WeeklyReview {
	record Result(Set<String> listed, Map<String, BigDecimal[]> prices, String summary, String rawText) {}

	/**
	 * @param stocked 当前有库存的商品（模型只能从其中选择上架）
	 * @param catalogBuy 商品 id -> economy 目录原价（调价基准）
	 */
	static Result parse(String body, List<MerchantBook.Entry> stocked, Map<String, BigDecimal> catalogBuy, ShopkeeperConfig cfg) {
		if (body == null) return null;
		String cleaned = Brain.stripFence(body.strip());
		int first = cleaned.indexOf('{'); int last = cleaned.lastIndexOf('}');
		if (first < 0 || last <= first) return null;
		JsonObject raw;
		try { raw = JsonParser.parseString(cleaned.substring(first, last + 1)).getAsJsonObject(); } catch (RuntimeException e) { return null; }
		if (raw == null || !raw.has("items") || !raw.get("items").isJsonArray()) return null;
		Set<String> stockedIds = new LinkedHashSet<>();
		for (MerchantBook.Entry e : stocked) if (e.stock > 0) stockedIds.add(e.itemId);
		if (stockedIds.isEmpty()) return new Result(Set.of(), Map.of(), Brain.text(raw, "summary", 300), body);
		Set<String> listed = new LinkedHashSet<>();
		Map<String, BigDecimal[]> prices = new LinkedHashMap<>();
		ShopkeeperConfig.Weekly w = cfg.weekly();
		for (var element : raw.getAsJsonArray("items")) {
			if (!element.isJsonObject()) continue;
			JsonObject item = element.getAsJsonObject();
			String query = Brain.text(item, "item", 80);
			if (query.isBlank()) query = Brain.text(item, "id", 80);
			if (query.isBlank()) continue;
			String id = resolveId(query, stocked);
			if (id == null || !stockedIds.contains(id)) continue;
			boolean isListed = !item.has("listed") || item.get("listed").isJsonPrimitive() && item.get("listed").getAsBoolean();
			if (!isListed) continue;
			if (listed.size() >= w.maxListed()) break;
			listed.add(id);
			BigDecimal base = catalogBuy.get(id);
			if (base == null || base.signum() <= 0) continue;
			BigDecimal sell = decimal(item, "sell");
			BigDecimal buy = decimal(item, "buy");
			if (sell == null && buy == null) continue;
			BigDecimal sellMin = base.multiply(BigDecimal.valueOf(w.minSellFactor())).setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
			BigDecimal sellMax = base.multiply(BigDecimal.valueOf(w.maxSellFactor())).setScale(2, RoundingMode.HALF_UP);
			BigDecimal buyMin = base.multiply(BigDecimal.valueOf(w.minBuybackFactor())).setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
			BigDecimal buyMax = base.multiply(BigDecimal.valueOf(w.maxBuybackFactor())).setScale(2, RoundingMode.HALF_UP);
			if (sell != null) sell = sell.max(sellMin).min(sellMax);
			if (buy != null) buy = buy.max(buyMin).min(buyMax);
			if (sell != null && buy != null && buy.compareTo(sell) >= 0) buy = sell.multiply(new BigDecimal("0.85")).setScale(2, RoundingMode.HALF_UP);
			prices.put(id, new BigDecimal[]{sell, buy});
		}
		if (listed.isEmpty()) return null; // 全部下架/无合法项视为无效，保持现有上架状态
		return new Result(listed, prices, Brain.text(raw, "summary", 400), body);
	}

	private static String resolveId(String query, List<MerchantBook.Entry> stocked) {
		for (MerchantBook.Entry e : stocked) if (e.itemId.equalsIgnoreCase(query) || e.displayName.equalsIgnoreCase(query)) return e.itemId;
		return null;
	}

	private static BigDecimal decimal(JsonObject o, String key) {
		if (!o.has(key) || !o.get(key).isJsonPrimitive()) return null;
		try { BigDecimal v = o.get(key).getAsBigDecimal(); return v.signum() > 0 ? v.setScale(2, RoundingMode.HALF_UP) : null; } catch (RuntimeException e) { return null; }
	}
}
