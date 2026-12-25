package com.xiyuan.plugmc.shopkeeper;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 每周 AI 定价复盘：解析模型给出的上架集合、调价与收购清单，并强制收敛到服务器允许的区间。 */
final class WeeklyReview {
	/** 单条收购清单 max/limit 的硬上限。 */
	static final int MAX_BUYBACK = 64;
	/** 收购价最多只能是转售价的 85%：留出税费和利润缓冲，店主自负盈亏。 */
	private static final BigDecimal MAX_BUY_TO_SELL = new BigDecimal("0.85");

	/** 本周收购清单项：sell=转售价，buy=收购价，limit=本周最多收购件数（1..MAX_BUYBACK）。 */
	record Buyback(BigDecimal sell, BigDecimal buy, int limit) {}

	record Result(Set<String> listed, Map<String, BigDecimal[]> prices, Map<String, Buyback> buybacks, String summary, String rawText) {}

	/** 旧 4 参入口：把当前库存清单同时当作 stocked 与 allEntries，委托给 5 参版本。 */
	static Result parse(String body, List<MerchantBook.Entry> stocked, Map<String, BigDecimal> catalogBuy, ShopkeeperConfig cfg) {
		return parse(body, stocked, stocked, catalogBuy, cfg);
	}

	/**
	 * @param stocked 当前有库存的商品（items 只能从其中选择上架）
	 * @param allEntries 全量目录条目（buybacks 可从全部目录候选中选，包括当前无库存、未上架的商品）
	 * @param catalogBuy 商品 id -> economy 目录原价（调价基准，也是有效商品 id 的权威集合）
	 */
	static Result parse(String body, List<MerchantBook.Entry> stocked, List<MerchantBook.Entry> allEntries, Map<String, BigDecimal> catalogBuy, ShopkeeperConfig cfg) {
		if (body == null || cfg == null) return null;
		String cleaned = Brain.stripFence(body.strip());
		int first = cleaned.indexOf('{'); int last = cleaned.lastIndexOf('}');
		if (first < 0 || last <= first) return null;
		JsonObject raw;
		try { raw = JsonParser.parseString(cleaned.substring(first, last + 1)).getAsJsonObject(); } catch (RuntimeException e) { return null; }
		if (raw == null) return null;
		boolean itemsPresent = raw.has("items");
		boolean hasItems = itemsPresent && raw.get("items").isJsonArray();
		if (itemsPresent && !hasItems) return null; // items 存在但不是数组：整份无效（沿用旧规则）
		boolean hasBuybacks = raw.has("buybacks") && raw.get("buybacks").isJsonArray();
		if (!hasItems && !hasBuybacks) return null;
		if (stocked == null) stocked = List.of();
		if (allEntries == null) allEntries = List.of();
		if (catalogBuy == null) catalogBuy = Map.of();
		Set<String> stockedIds = new LinkedHashSet<>();
		for (MerchantBook.Entry e : stocked) if (e != null && e.stock > 0) stockedIds.add(e.itemId);
		Set<String> listed = new LinkedHashSet<>();
		Map<String, BigDecimal[]> prices = new LinkedHashMap<>();
		Map<String, Buyback> buybacks = new LinkedHashMap<>();
		ShopkeeperConfig.Weekly w = cfg.weekly();
		// items：沿用原逻辑，只允许 stock>0 且仍在库存清单中的商品上架/调价。
		if (hasItems) {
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
				if (sell != null && buy != null && buy.compareTo(sell) >= 0) buy = sell.multiply(MAX_BUY_TO_SELL).setScale(2, RoundingMode.HALF_UP);
				prices.put(id, new BigDecimal[]{sell, buy});
			}
		}
		// buybacks：AI 的本周收购清单，是本插件唯一的收购依据；没进清单的一律不收购。
		if (hasBuybacks) {
			for (var element : raw.getAsJsonArray("buybacks")) {
				if (!element.isJsonObject()) continue;
				JsonObject item = element.getAsJsonObject();
				String query = Brain.text(item, "item", 80);
				if (query.isBlank()) query = Brain.text(item, "id", 80);
				if (query.isBlank()) query = Brain.text(item, "name", 80);
				if (query.isBlank()) continue;
				String id = resolveCatalogId(query, allEntries, catalogBuy);
				if (id == null) continue; // 必须是目录中真实存在的商品（含当前 0 库存/未上架）
				BigDecimal base = catalogBuy.get(id);
				if (base == null || base.signum() <= 0) continue;
				Integer maxRaw = positiveInt(item, "max", "limit", "maxQty", "max_qty");
				if (maxRaw == null) continue; // max/limit 缺失或非法：整条丢弃
				int limit = Math.min(MAX_BUYBACK, maxRaw);
				BigDecimal sell = money(item, "sell");
				if (sell == null) sell = money(item, "sellPrice");
				BigDecimal buy = money(item, "buy");
				if (buy == null) buy = money(item, "buyPrice");
				if (sell == null || buy == null) continue; // sell、buy 都必须 > 0
				BigDecimal sellMin = base.multiply(BigDecimal.valueOf(w.minSellFactor())).setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
				BigDecimal sellMax = base.multiply(BigDecimal.valueOf(w.maxSellFactor())).setScale(2, RoundingMode.HALF_UP);
				BigDecimal buyMin = base.multiply(BigDecimal.valueOf(w.minBuybackFactor())).setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
				BigDecimal buyMax = base.multiply(BigDecimal.valueOf(w.maxBuybackFactor())).setScale(2, RoundingMode.HALF_UP);
				sell = sell.max(sellMin).min(sellMax);
				buy = buy.max(buyMin).min(buyMax);
				// 盈利保护：buy 不得超过 sell 的 85%；超过就压到 85%（向下取到分，保证严格不超过）。
				BigDecimal profitCap = sell.multiply(MAX_BUY_TO_SELL).setScale(2, RoundingMode.DOWN);
				if (buy.compareTo(profitCap) > 0) buy = profitCap;
				if (buy.signum() <= 0 || buy.compareTo(buyMin) < 0) continue; // 压到最低收购价以下：无利可图的买卖坚决不做
				// 每个 buyback 自动加入上架集合并占用 maxListed 名额；名额已满则跳过。
				if (!listed.contains(id) && listed.size() >= w.maxListed()) continue;
				listed.add(id);
				prices.put(id, new BigDecimal[]{sell, buy});
				buybacks.put(id, new Buyback(sell, buy, limit));
			}
		}
		if (listed.isEmpty() && buybacks.isEmpty()) return null; // 没有上架也没有收购：保持原状态
		return new Result(listed, prices, buybacks, Brain.text(raw, "summary", 400), body);
	}

	private static String resolveId(String query, List<MerchantBook.Entry> stocked) {
		for (MerchantBook.Entry e : stocked) if (e.itemId.equalsIgnoreCase(query) || e.displayName.equalsIgnoreCase(query)) return e.itemId;
		return null;
	}

	/** buybacks 的 item 先按真实 id 匹配；也容忍大小写/显示名，但解析结果必须存在于 catalogBuy 中。 */
	private static String resolveCatalogId(String query, List<MerchantBook.Entry> allEntries, Map<String, BigDecimal> catalogBuy) {
		if (query == null) return null;
		String q = query.strip();
		if (q.isEmpty()) return null;
		BigDecimal exact = catalogBuy.get(q);
		if (exact != null && exact.signum() > 0) return q;
		for (MerchantBook.Entry e : allEntries) {
			if (e == null || e.itemId == null || e.itemId.isEmpty()) continue;
			boolean nameHit = e.displayName != null && q.equalsIgnoreCase(e.displayName.strip());
			if (q.equalsIgnoreCase(e.itemId) || nameHit) {
				BigDecimal base = catalogBuy.get(e.itemId);
				if (base != null && base.signum() > 0) return e.itemId;
			}
		}
		for (Map.Entry<String, BigDecimal> c : catalogBuy.entrySet()) {
			if (c.getKey() != null && q.equalsIgnoreCase(c.getKey()) && c.getValue() != null && c.getValue().signum() > 0) return c.getKey();
		}
		return null;
	}

	/** items 沿用的金额解析：只取正数，四舍五入到分。 */
	private static BigDecimal decimal(JsonObject o, String key) {
		if (!o.has(key) || !o.get(key).isJsonPrimitive()) return null;
		try { BigDecimal v = o.get(key).getAsBigDecimal(); return v.signum() > 0 ? v.setScale(2, RoundingMode.HALF_UP) : null; } catch (RuntimeException e) { return null; }
	}

	/** buybacks 金额解析：数字或数字字符串，原始值必须 >0，且舍入到分后仍 >0。 */
	private static BigDecimal money(JsonObject o, String key) {
		if (o == null || !o.has(key) || o.get(key).isJsonNull()) return null;
		try {
			JsonElement el = o.get(key);
			if (!el.isJsonPrimitive()) return null;
			JsonPrimitive p = el.getAsJsonPrimitive();
			if (!p.isNumber() && !p.isString()) return null;
			String text = p.getAsString().trim();
			if (text.isEmpty()) return null;
			BigDecimal v = new BigDecimal(text);
			if (v.signum() <= 0) return null;
			v = v.setScale(2, RoundingMode.HALF_UP);
			return v.signum() > 0 ? v : null;
		} catch (RuntimeException e) { return null; }
	}

	/** max/limit 解析：必须是正整数（数字或数字字符串）；超 int 范围按极大值处理，之后统一夹到 MAX_BUYBACK。 */
	private static Integer positiveInt(JsonObject o, String... keys) {
		if (o == null) return null;
		for (String key : keys) {
			if (!o.has(key) || o.get(key).isJsonNull()) continue;
			try {
				JsonElement el = o.get(key);
				if (!el.isJsonPrimitive()) return null;
				JsonPrimitive p = el.getAsJsonPrimitive();
				if (!p.isNumber() && !p.isString()) return null;
				String text = p.getAsString().trim();
				if (text.isEmpty()) return null;
				BigDecimal v = new BigDecimal(text);
				if (v.signum() <= 0 || v.stripTrailingZeros().scale() > 0) return null;
				try { return v.intValueExact(); } catch (ArithmeticException overflow) { return Integer.MAX_VALUE; }
			} catch (RuntimeException e) { return null; }
		}
		return null;
	}
}
