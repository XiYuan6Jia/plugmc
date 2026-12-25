package com.xiyuan.plugmc.shopkeeper;

import java.io.IOException;
import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 店主真实账本数据：钱包 UUID、库存、默认售价/收购价与已拨付基线。 */
final class MerchantBook {
	static final class Data {
		int schema = 1;
		String accountName = "shopkeeper:afu";
		String accountUuid = "";
		boolean initialized;
		boolean capitalGranted;
		boolean stockGranted;
		String initialGrant = "0.00";
		String grantReason = "INITIAL_GRANT";
		LinkedHashMap<String, Entry> items = new LinkedHashMap<>();
		List<String> recentLedger = new ArrayList<>();
		boolean listingsInitialized;
		/** 是否已完成收购策略迁移：旧版全员自动回收只迁移一次，迁移后由 AI 每周复盘决定收购清单。 */
		boolean buybackPolicyInitialized;
		java.util.LinkedHashMap<String, Long> globalTradeEventsThisWeek = new java.util.LinkedHashMap<>();
		String lastPriceReviewWeek = "";
		String lastPriceReviewSummary = "";
	}

	static final class Entry {
		String itemId = "";
		String displayName = "";
		String material = "";
		long stock;
		String sellPrice = "0.00";
		String buyPrice = "0.00";
		boolean sellable;
		/** AI 本周是否愿意收购此商品——收购的唯一权威标志。 */
		boolean buyback;
		/** 本周最多收购多少件（AI 给出的收购额度，服务层按 boughtQty + qty 校验）。 */
		int buyLimit;
		int maxStock;
		/** AI 是否愿意出售并在购买页上架；购买页只展示 stock > 0 的条目，收购补回的库存可恢复上架。 */
		boolean listed;
		/** 自上次调价以来，玩家从店主买入的数量（实际交付）。 */
		long soldQty;
		/** 自上次调价以来，店主从玩家回收的数量。 */
		long boughtQty;
	}

	private final Path file;
	private final Object lock = new Object();
	private Data data = new Data();

	MerchantBook(Path file) {
		this.file = file;
	}

	void load() {
		synchronized (lock) {
			if (!Files.isRegularFile(file)) return;
			try {
				Data loaded = Json.MAPPER.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
				if (loaded == null) loaded = new Data();
				if (loaded.items == null) loaded.items = new LinkedHashMap<>();
				if (loaded.recentLedger == null) loaded.recentLedger = new ArrayList<>();
				data = loaded;
			} catch (Exception exception) {
				try {
					Files.move(file, file.resolveSibling("merchant.corrupt-" + System.currentTimeMillis() + ".json"),
						StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {}
				data = new Data();
			}
		}
	}

	Data data() {
		synchronized (lock) {
			return data;
		}
	}

	boolean initialized() {
		synchronized (lock) {
			return data.initialized;
		}
	}

	String accountUuid() {
		synchronized (lock) {
			return data.accountUuid;
		}
	}

	boolean isFullyInitialized() {
		synchronized (lock) {
			return data.capitalGranted && data.stockGranted;
		}
	}

	boolean capitalGranted() {
		synchronized (lock) { return data.capitalGranted; }
	}

	boolean stockGranted() {
		synchronized (lock) { return data.stockGranted; }
	}

	void markCapitalGranted(String accountKey, String initialGrant, String grantReason) {
		synchronized (lock) {
			data.accountUuid = accountKey;
			data.initialized = true;
			data.capitalGranted = true;
			data.initialGrant = initialGrant;
			data.grantReason = grantReason;
			saveLocked();
		}
	}

	void markStockGranted() {
		synchronized (lock) {
			data.stockGranted = true;
			data.initialized = true;
			saveLocked();
		}
	}

	/** 首次初始配给库存：仅对不存在/库存不足的已配置商品增加，一次性写入并标记。返回实际发放数量。 */
	int grantStarterStock(Map<String, Integer> grants) {
		if (grants == null || grants.isEmpty()) return 0;
		synchronized (lock) {
			if (data.stockGranted) return 0;
			int granted = 0;
			for (Map.Entry<String, Integer> g : grants.entrySet()) {
				Entry e = data.items.get(g.getKey());
				if (e == null || g.getValue() == null || g.getValue() <= 0) continue;
				long room = Math.max(0L, (long) e.maxStock - e.stock);
				int add = (int) Math.min(room, g.getValue());
				if (add > 0) { e.stock += add; granted += add; }
			}
			data.stockGranted = true;
			data.initialized = true;
			saveLocked();
			return granted;
		}
	}

	/** 首次为目录每一项建立默认售价和回收价，库存从 0 开始——不会凭空生成库存。 */
	void ensureEntries(List<ShopCatalogService.CatalogItem> catalog, ShopkeeperConfig config) {
		if (catalog == null) return;
		synchronized (lock) {
			boolean changed = false;
			for (ShopCatalogService.CatalogItem item : catalog) {
				if (item == null || item.buyPrice() == null || item.buyPrice().signum() <= 0) continue;
				Entry entry = data.items.get(item.id());
				if (entry == null) {
					entry = new Entry();
					entry.itemId = item.id();
					entry.displayName = item.displayName();
					entry.material = item.material();
					entry.stock = 0;
					entry.sellPrice = item.buyPrice().setScale(2, RoundingMode.HALF_UP).toPlainString();
					// 收购默认价：允许店主按原价 50% 回收；实际只在有足够钱包余额时成交。
					entry.buyPrice = item.buyPrice().multiply(new BigDecimal("0.50")).setScale(2, RoundingMode.HALF_UP).toPlainString();
					// 新版不再默认收购：只有每周 AI 复盘给出 buyback 的商品才收；旧 sellable 保留兼容但不再是依据。
					entry.sellable = false;
					entry.buyback = false;
					entry.buyLimit = 0;
					entry.maxStock = 2304;
					data.items.put(item.id(), entry);
					changed = true;
				} else {
					entry.displayName = item.displayName();
					entry.material = item.material();
				}
			}
			if (changed) saveLocked();
		}
	}

	private static Entry copy(Entry e) {
		Entry c = new Entry();
		c.itemId = e.itemId; c.displayName = e.displayName; c.material = e.material; c.stock = e.stock;
		c.sellPrice = e.sellPrice; c.buyPrice = e.buyPrice; c.sellable = e.sellable; c.maxStock = e.maxStock;
		c.listed = e.listed; c.soldQty = e.soldQty; c.boughtQty = e.boughtQty;
		c.buyback = e.buyback; c.buyLimit = e.buyLimit;
		return c;
	}

	/** 旧数据升级：首次加 listed 字段时把当前有库存的商品都先上架，保证店铺不空。 */
	void migrateListings() {
		synchronized (lock) {
			if (data.listingsInitialized) return;
			for (Entry e : data.items.values()) e.listed = e.stock > 0;
			data.listingsInitialized = true;
			saveLocked();
		}
	}

	/** 玩家主动推销成交后调用：把该商品标为已上架（listed=true）并落盘，好让收来的货能重新卖给玩家。只改 listed，不改变 buyback/价格。 */
	void markListedForPitch(String id) {
		if (id == null || id.isBlank()) return;
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null || e.listed) return;
			e.listed = true;
			saveLocked();
		}
	}

	/** 旧版维护钩子：库存变动不再清 listed（listed 是 AI 愿意出售的意图，购买页自己按 stock > 0 过滤）。 */
	void enforceListings() {
		// 保留方法签名兼容旧调用方；不再修改 listed。
	}

	/** 旧数据升级：关闭旧版全员自动回收，清空上周复盘标记以促使 AI 尽快重新输出本周收购清单。只执行一次。 */
	void migrateBuybacks() {
		synchronized (lock) {
			if (data.buybackPolicyInitialized) return;
			for (Entry e : data.items.values()) {
				e.sellable = false;
				e.buyback = false;
				e.buyLimit = 0;
			}
			data.lastPriceReviewWeek = "";
			data.buybackPolicyInitialized = true;
			saveLocked();
		}
	}

	String lastPriceReviewWeek() { synchronized (lock) { return data.lastPriceReviewWeek == null ? "" : data.lastPriceReviewWeek; } }

	void markPriceReview(String week, String summary) {
		synchronized (lock) {
			data.lastPriceReviewWeek = week == null ? "" : week;
			data.lastPriceReviewSummary = summary == null ? "" : LlmClient.truncate(summary, 400);
			saveLocked();
		}
	}
	String lastPriceReviewSummary() { synchronized (lock) { return data.lastPriceReviewSummary == null ? "" : data.lastPriceReviewSummary; } }

	/** 兼容旧测试的 4 参入口：不收购任何商品。 */
	boolean applyPriceReview(String week, Map<String, java.math.BigDecimal[]> prices, java.util.Set<String> listedIds, String summary) {
		return applyPriceReview(week, prices, listedIds, java.util.Collections.emptyMap(), summary);
	}

	/**
	 * AI 每周复盘应用：listed 表示 AI 愿意出售（与库存无关，购买页按 stock>0 过滤）；
	 * buybacks 是本周收购清单，只有清单内的商品才 buyback=true 并带 buyLimit/sell/buy。
	 * 价格由调用方校验范围；本周成交计数与全局成交事件清零。
	 */
	boolean applyPriceReview(String week, Map<String, java.math.BigDecimal[]> prices, java.util.Set<String> listedIds, Map<String, WeeklyReview.Buyback> buybacks, String summary) {
		synchronized (lock) {
			for (Entry e : data.items.values()) {
				e.listed = listedIds != null && listedIds.contains(e.itemId);
				e.buyback = false;
				e.buyLimit = 0;
				e.sellable = false;
			}
			if (prices != null) {
				for (Map.Entry<String, java.math.BigDecimal[]> p : prices.entrySet()) {
					Entry e = data.items.get(p.getKey());
					if (e == null) continue;
					java.math.BigDecimal[] v = p.getValue();
					if (v != null && v.length >= 2 && v[0] != null && v[0].signum() > 0) e.sellPrice = v[0].setScale(2, RoundingMode.HALF_UP).toPlainString();
					if (v != null && v.length >= 2 && v[1] != null && v[1].signum() > 0) e.buyPrice = v[1].setScale(2, RoundingMode.HALF_UP).toPlainString();
				}
			}
			if (buybacks != null) {
				for (Map.Entry<String, WeeklyReview.Buyback> b : buybacks.entrySet()) {
					Entry e = data.items.get(b.getKey());
					WeeklyReview.Buyback v = b.getValue();
					if (e == null || v == null) continue;
					e.buyback = true;
					e.buyLimit = Math.max(1, Math.min(64, v.limit()));
					if (v.buy() != null && v.buy().signum() > 0) e.buyPrice = v.buy().setScale(2, RoundingMode.HALF_UP).toPlainString();
					if (v.sell() != null && v.sell().signum() > 0) e.sellPrice = v.sell().setScale(2, RoundingMode.HALF_UP).toPlainString();
					e.sellable = true;
					e.listed = true;
				}
			}
			for (Entry e : data.items.values()) { e.soldQty = 0; e.boughtQty = 0; }
			data.globalTradeEventsThisWeek = new java.util.LinkedHashMap<>();
			data.lastPriceReviewWeek = week == null ? "" : week;
			data.lastPriceReviewSummary = summary == null ? "" : LlmClient.truncate(summary, 400);
			saveLocked();
			return true;
		}
	}

	void recordSale(String id, int qty) {
		if (qty <= 0) return;
		synchronized (lock) { Entry e = data.items.get(id); if (e != null) { e.soldQty += qty; saveLocked(); } }
	}
	void recordBuy(String id, int qty) {
		if (qty <= 0) return;
		synchronized (lock) { Entry e = data.items.get(id); if (e != null) { e.boughtQty += qty; saveLocked(); } }
	}

	void recordGlobalTrade(String id) {
		if (id == null || id.isBlank()) return;
		synchronized (lock) {
			if (data.globalTradeEventsThisWeek == null) data.globalTradeEventsThisWeek = new java.util.LinkedHashMap<>();
			data.globalTradeEventsThisWeek.merge(id, 1L, Long::sum);
			saveLocked();
		}
	}

	long globalTradeEvents(String id) {
		synchronized (lock) {
			if (data.globalTradeEventsThisWeek == null) return 0;
			return data.globalTradeEventsThisWeek.getOrDefault(id, 0L);
		}
	}

	/** 返回副本，避免调用方在锁外读取可变条目。 */
	Entry entry(String id) {
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null) return null;
			return copy(e);
		}
	}

	/** 回滚用：原额退回库存，不受采购上限限制（上限此前已校验过）。 */
	void restoreStock(String id, int amount) {
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null || amount <= 0) return;
			e.stock += amount;
			saveLocked();
		}
	}

	/** 回滚用：精确扣掉刚加入但结算失败的库存。 */
	void removeReservedStock(String id, int amount) {
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null || amount <= 0) return;
			e.stock = Math.max(0, e.stock - amount);
			saveLocked();
		}
	}

	int totalStockUnits() {
		synchronized (lock) {
			long sum = 0; for (Entry e : data.items.values()) sum += e.stock;
			return (int) Math.min(Integer.MAX_VALUE, sum);
		}
	}

	int stockedKinds() {
		synchronized (lock) {
			int c = 0; for (Entry e : data.items.values()) if (e.stock > 0) c++;
			return c;
		}
	}

	List<Entry> snapshotEntries() {
		synchronized (lock) {
			List<Entry> out = new ArrayList<>();
			for (Entry e : data.items.values()) out.add(copy(e));
			return out;
		}
	}

	/** 仅店主有库存且卖出价有效时才可出售。 */
	boolean takeStock(String id, int amount) {
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null || amount <= 0 || e.stock < amount) return false;
			e.stock -= amount;
			saveLocked();
			return true;
		}
	}

	/** 店主收购成功后库存入账，受 maxStock 上限。 */
	boolean addStock(String id, int amount) {
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null || amount <= 0 || e.stock + (long) amount > Math.max(1, e.maxStock)) return false;
			e.stock += amount;
			saveLocked();
			return true;
		}
	}

	void setPrices(String id, BigDecimal sellPrice, BigDecimal buyPrice) {
		synchronized (lock) {
			Entry e = data.items.get(id);
			if (e == null) return;
			if (sellPrice != null && sellPrice.signum() > 0) e.sellPrice = sellPrice.setScale(2, RoundingMode.HALF_UP).toPlainString();
			if (buyPrice != null && buyPrice.signum() > 0) e.buyPrice = buyPrice.setScale(2, RoundingMode.HALF_UP).toPlainString();
			saveLocked();
		}
	}

	void log(String line) {
		synchronized (lock) {
			data.recentLedger.add(LlmClient.truncate(line, 180));
			while (data.recentLedger.size() > 80) data.recentLedger.remove(0);
			saveLocked();
		}
	}

	private void saveLocked() {
		try {
			Path parent = file.toAbsolutePath().getParent();
			if (parent != null) Files.createDirectories(parent);
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, Json.MAPPER.toJson(data), StandardCharsets.UTF_8);
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException ignored) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException ignored) {
		}
	}
}
