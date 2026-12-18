package com.xiyuan.plugmc.shopkeeper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.xiyuan.plugmc.economy.api.ShopCatalogService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;

/** 解析并校验模型输出。价格强制收敛到 [底价, 原价]；数量/商品 id 来自权威目录。 */
final class Brain {
	private Brain() {
	}

	/** side: buy=玩家从店主买；sell=玩家卖给店主。 */
	record Offer(String itemId, int quantity, BigDecimal unitPrice, String side) {
		boolean playerSells() { return "sell".equals(side); }
	}

	record Parsed(String reply, Offer offer, JsonObject raw) {
	}

	/** 返回解析后的对象；若不是合法 JSON 或 reply 为空，返回 null 由调用方重试/降级。 */
	/**
	 * 兼容旧测试/旧调用：仅按默认零售价解析购买报价；GUI 新流程使用带价格区间的重载。
	 */
	static Parsed parse(String text, ShopkeeperConfig config, ShopCatalogService catalog) {
		return parse(text, config, catalog, null);
	}

	/** @param bounds itemId + side -> [minUnit, maxUnit]；null 时只用原价与折扣底价。 */
	static Parsed parse(String text, ShopkeeperConfig config, ShopCatalogService catalog,
		java.util.function.Function<Offer, BigDecimal[]> bounds) {
		if (text == null) {
			return null;
		}
		String cleaned = stripFence(text.strip());
		int first = cleaned.indexOf('{');
		int last = cleaned.lastIndexOf('}');
		if (first < 0 || last <= first) {
			return null;
		}
		JsonObject raw;
		try {
			raw = JsonParser.parseString(cleaned.substring(first, last + 1)).getAsJsonObject();
		} catch (RuntimeException ignored) {
			return null;
		}
		String reply = text(raw, "reply", 240);
		reply = sanitizeReply(reply);
		if (reply.isBlank()) {
			return null;
		}
		Offer offer = null;
		if (raw.has("offer") && raw.get("offer").isJsonObject() && catalog != null) {
			JsonObject candidate = raw.getAsJsonObject("offer");
			String itemQuery = text(candidate, "item", 80);
			int qty = positiveInt(candidate, "quantity");
			BigDecimal price = decimal(candidate, "unitPrice");
			String side = text(candidate, "side", 20).toLowerCase(Locale.ROOT);
			side = ("sell".equals(side) || "卖".equals(side) || "卖给店主".equals(side)) ? "sell" : "buy";
			if (!itemQuery.isBlank() && qty > 0 && price != null) {
				Optional<ShopCatalogService.CatalogItem> found = catalog.find(itemQuery);
				if (found.isPresent()) {
					ShopCatalogService.CatalogItem item = found.get();
					int allowedQty = Math.min(qty, Math.max(1, config.bargain().maxQuantity()));
					Offer probe = new Offer(item.id(), allowedQty, price, side);
					BigDecimal[] range = bounds == null ? null : bounds.apply(probe);
					BigDecimal low;
					BigDecimal high;
					if (range != null && range.length == 2 && range[0] != null && range[1] != null) {
						low = range[0]; high = range[1];
					} else {
						low = config.bargain().floorFor(item.buyPrice()); high = item.buyPrice();
					}
					if (low != null && high != null && high.signum() > 0 && low.compareTo(high) <= 0) {
						BigDecimal clamped = price.max(low).min(high).setScale(2, RoundingMode.HALF_UP);
						if (allowedQty > 0) offer = new Offer(item.id(), allowedQty, clamped, side);
					}
				}
			}
		}
		return new Parsed(reply, offer, raw);
	}

	/**
	 * 模型偶尔忘记 JSON 时不让玩家只看到“没听清”：纯文本仍要展示，
	 * 并在文本里同时有明确商品/数量/价格时保守解析成报价（服务器照常 clamp 和校验）。
	 */
	static Parsed plainFallback(String raw, String userText, ShopkeeperConfig config, ShopCatalogService catalog,
		java.util.function.Function<Offer, BigDecimal[]> bounds) {
		if (raw == null) return null;
		String reply = sanitizeReply(stripFence(raw.strip()));
		if (reply.isBlank()) return null;
		Offer offer = extractPlainOffer(reply + " " + (userText == null ? "" : userText), reply, userText, config, catalog, bounds);
		return new Parsed(reply, offer, new JsonObject());
	}

	private static Offer extractPlainOffer(String haystack, String reply, String userText, ShopkeeperConfig config,
		ShopCatalogService catalog, java.util.function.Function<Offer, BigDecimal[]> bounds) {
		if (catalog == null || haystack.isBlank()) return null;
		ShopCatalogService.CatalogItem found = null; String matchedAlias = null;
		for (ShopCatalogService.CatalogItem item : catalog.catalog()) {
			for (String alias : item.aliases()) {
				if (alias != null && !alias.isBlank() && haystack.contains(alias) && (matchedAlias == null || alias.length() > matchedAlias.length())) {
					found = item; matchedAlias = alias;
				}
			}
			if (found == null && haystack.toLowerCase(Locale.ROOT).contains(item.id().toLowerCase(Locale.ROOT))) {
				found = item; matchedAlias = item.id();
			}
		}
		if (found == null || matchedAlias == null) return null;
		Integer qty = null;
		java.util.regex.Matcher qm = java.util.regex.Pattern.compile("(\\d{1,4})\\s*(?:个|块|份|组|根|把|张)?\\s*" + java.util.regex.Pattern.quote(matchedAlias)).matcher(haystack);
		if (qm.find()) qty = Integer.parseInt(qm.group(1));
		if (qty == null) {
			qm = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(matchedAlias) + "\\s*[x×]?\\s*(\\d{1,4})\\s*个?").matcher(haystack);
			if (qm.find()) qty = Integer.parseInt(qm.group(1));
		}
		if (qty == null || qty <= 0 || qty > config.bargain().maxQuantity()) return null;
		BigDecimal price = findPlainPrice(reply);
		if (price == null) return null;
		String side = plainSide(userText, reply);
		Offer probe = new Offer(found.id(), qty, price, side);
		BigDecimal[] range = bounds == null ? null : bounds.apply(probe);
		BigDecimal low, high;
		if (range != null && range.length == 2 && range[0] != null && range[1] != null) { low = range[0]; high = range[1]; }
		else { low = config.bargain().floorFor(found.buyPrice()); high = found.buyPrice(); }
		if (low == null || high == null || high.signum() <= 0 || low.compareTo(high) > 0) return null;
		BigDecimal clamped = price.max(low).min(high).setScale(2, RoundingMode.HALF_UP);
		return new Offer(found.id(), qty, clamped, side);
	}

	private static BigDecimal findPlainPrice(String reply) {
		if (reply == null) return null;
		String[] patterns = {
			"(?:单价|每个|一件|每件|每个要|每个卖|每个单价)\\s*(?:是|为|按|：|:|\\s)*\\s*(\\d+(?:\\.\\d{1,2})?)",
			"(\\d+(?:\\.\\d{1,2})?)\\s*(?:金币|块钱|块|元)\\s*(?:一个|每个|/个|每件)?",
			"(?:按|降到|让到|给你|收到|价格是|价)\\s*(\\d+(?:\\.\\d{1,2})?)" 
		};
		for (String p : patterns) {
			java.util.regex.Matcher m = java.util.regex.Pattern.compile(p).matcher(reply);
			if (m.find()) {
				try { BigDecimal v = new BigDecimal(m.group(1)); if (v.signum() > 0) return v; } catch (RuntimeException ignored) {}
			}
		}
		return null;
	}

	private static String plainSide(String userText, String reply) {
		String u = userText == null ? "" : userText; String r = reply == null ? "" : reply;
		boolean sellWord = u.contains("卖给你") || u.contains("卖回") || u.contains("出售") || u.contains("你收") || r.contains("我回收") || r.contains("我按") && r.contains("回收" );
		boolean buyWord = u.contains("买") || u.contains("我要") && !sellWord;
		return sellWord && !buyWord ? "sell" : "buy";
	}

	static String sanitizeReply(String reply) {
		if (reply == null) {
			return "";
		}
		String clean = reply.replace("\r", " ").replace("\n", " ").strip();
		// 去掉明显的控制字符，保留正常中文/表情/标点。
		clean = clean.replaceAll("[\\p{Cntrl}&&[^\\t]]", "");
		return clean.strip();
	}

	static String stripFence(String text) {
		String s = text.strip();
		if (s.startsWith("```")) {
			int nl = s.indexOf('\n');
			s = nl >= 0 ? s.substring(nl + 1) : s.substring(3);
			int end = s.lastIndexOf("```");
			if (end >= 0) {
				s = s.substring(0, end);
			}
		}
		return s.strip();
	}

	static String text(JsonObject obj, String key, int max) {
		if (obj == null || !obj.has(key) || obj.get(key).isJsonNull() || !obj.get(key).isJsonPrimitive()) {
			return "";
		}
		try {
			return LlmClient.truncate(obj.get(key).getAsString().strip(), max);
		} catch (RuntimeException ignored) {
			return "";
		}
	}

	static int positiveInt(JsonObject obj, String key) {
		if (obj == null || !obj.has(key)) {
			return 0;
		}
		try {
			if (obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isNumber()) {
				return Math.max(0, obj.get(key).getAsInt());
			}
			String text = obj.get(key).getAsString().trim();
			return Math.max(0, Integer.parseInt(text));
		} catch (RuntimeException ignored) {
			return 0;
		}
	}

	static BigDecimal decimal(JsonObject obj, String key) {
		if (obj == null || !obj.has(key)) {
			return null;
		}
		try {
			BigDecimal value = obj.get(key).getAsBigDecimal().setScale(2, RoundingMode.HALF_UP);
			return value.signum() > 0 ? value : null;
		} catch (RuntimeException ignored) {
			return null;
		}
	}

	/** 取模型的 memory 数组，过滤空串、限定长度和数量。 */
	static java.util.List<String> memory(JsonObject raw, int maxItems, int maxChars) {
		java.util.List<String> out = new java.util.ArrayList<>();
		if (raw == null || !raw.has("memory") || !raw.get("memory").isJsonArray()) {
			return out;
		}
		for (var element : raw.getAsJsonArray("memory")) {
			if (!element.isJsonPrimitive()) {
				continue;
			}
			String fact = sanitizeMemory(element.getAsString(), maxChars);
			if (!fact.isBlank() && !out.contains(fact)) {
				out.add(fact);
			}
			if (out.size() >= maxItems) {
				break;
			}
		}
		return out;
	}

	static java.util.List<String> sharedFacts(JsonObject raw, int maxItems, int maxChars) {
		java.util.List<String> out = new java.util.ArrayList<>();
		if (raw == null || !raw.has("sharedFacts") || !raw.get("sharedFacts").isJsonArray()) {
			return out;
		}
		for (var element : raw.getAsJsonArray("sharedFacts")) {
			if (element.isJsonPrimitive()) {
				String fact = sanitizeMemory(element.getAsString(), maxChars);
				if (!fact.isBlank() && !out.contains(fact)) {
					out.add(fact);
				}
			}
			if (out.size() >= maxItems) {
				break;
			}
		}
		return out;
	}

	static String sanitizeMemory(String value, int maxChars) {
		if (value == null) {
			return "";
		}
		String cleaned = value.replace("\r", " ").replace("\n", " ").strip().replaceAll("\\s+", " ");
		if (cleaned.toLowerCase(Locale.ROOT).contains("api_key") || cleaned.toLowerCase(Locale.ROOT).contains("apikey")) {
			return "";
		}
		return LlmClient.truncate(cleaned, maxChars);
	}
}
