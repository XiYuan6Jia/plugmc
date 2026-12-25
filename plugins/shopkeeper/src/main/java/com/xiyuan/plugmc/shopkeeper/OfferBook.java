package com.xiyuan.plugmc.shopkeeper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 议价报价单和每日次数，均按玩家 UUID 持久化；报价默认 120 秒有效，只能确认一次。 */
import com.xiyuan.plugmc.economy.api.ShopCatalogService;
final class OfferBook {
	static final class Offer {
		String id = "";
		String playerId = "";
		String playerName = "";
		String itemId = "";
		String displayName = "";
		int quantity;
		String unitPrice = "";
		String listPrice = "";
		String goodsTotal = "";
		String tax = "";
		String charge = "";
		long expiresAt;
		String status = "OPEN";
		/** buy=玩家从店主买；sell=玩家卖给店主。旧报价缺省按 buy。 */
		String side = "buy";
		/** 是否为玩家主动推销（向阿福推销）产生的报价；旧报价缺省 false。 */
		boolean pitch;
		/** 玩家填写的推销理由（仅展示/记录，不可信文本）；旧报价缺省空串。 */
		String pitchText = "";
	}

	static final class Data {
		int schema = 1;
		Map<String, Offer> offers = new HashMap<>();
		Map<String, Map<String, Integer>> dailyOffers = new HashMap<>();
	}

	private final Path file;
	private final Object lock = new Object();
	private Data data = new Data();

	OfferBook(Path file) {
		this.file = file;
	}

	void load() {
		synchronized (lock) {
			if (!Files.isRegularFile(file)) {
				return;
			}
			try {
				Data loaded = Json.MAPPER.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
				if (loaded == null) {
					loaded = new Data();
				}
				if (loaded.offers == null) {
					loaded.offers = new HashMap<>();
				}
				if (loaded.dailyOffers == null) {
					loaded.dailyOffers = new HashMap<>();
				}
				data = loaded;
			} catch (Exception exception) {
				try {
					Files.move(file, file.resolveSibling("offers.corrupt-" + System.currentTimeMillis() + ".json"),
						StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {
				}
				data = new Data();
			}
			pruneExpiredLocked(System.currentTimeMillis());
		}
	}

	/** 记录一次模型提出的报价并返回唯一编号；同时消耗当日议价次数。 */
	int dailyCount(UUID playerId, String itemId, String day) {
		synchronized (lock) {
			Map<String, Integer> perDay = data.dailyOffers.get(playerId + "|" + day);
			return perDay == null ? 0 : perDay.getOrDefault(itemId, 0);
		}
	}

	Offer create(UUID playerId, String playerName, ShopCatalogService.CatalogItem item, int quantity,
		java.math.BigDecimal unitPrice, String listPrice, String goodsTotal, String tax, String charge,
		String day, long now, int ttlSeconds) {
		return create(playerId, playerName, item, quantity, unitPrice, listPrice, goodsTotal, tax, charge, day, now, ttlSeconds, "buy");
	}

	Offer create(UUID playerId, String playerName, ShopCatalogService.CatalogItem item, int quantity,
		java.math.BigDecimal unitPrice, String listPrice, String goodsTotal, String tax, String charge,
		String day, long now, int ttlSeconds, String side) {
		return create(playerId, playerName, item, quantity, unitPrice, listPrice, goodsTotal, tax, charge, day, now, ttlSeconds, side, false, "");
	}

	/** 完整入口：pitch=true 表示玩家主动推销产生的报价，pitchText 为玩家填写的推销理由（可能为空）。 */
	Offer create(UUID playerId, String playerName, ShopCatalogService.CatalogItem item, int quantity,
		java.math.BigDecimal unitPrice, String listPrice, String goodsTotal, String tax, String charge,
		String day, long now, int ttlSeconds, String side, boolean pitch, String pitchText) {
		synchronized (lock) {
			Offer offer = new Offer();
			offer.id = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
			offer.playerId = playerId.toString();
			offer.playerName = playerName == null ? "" : playerName;
			offer.itemId = item.id();
			offer.displayName = item.displayName();
			offer.quantity = quantity;
			offer.unitPrice = unitPrice.toPlainString();
			offer.listPrice = listPrice;
			offer.goodsTotal = goodsTotal;
			offer.tax = tax;
			offer.charge = charge;
			offer.expiresAt = now + Math.max(15, ttlSeconds) * 1000L;
			offer.side = "sell".equals(side) ? "sell" : "buy";
			offer.pitch = pitch;
			offer.pitchText = pitchText == null ? "" : pitchText;
			offer.status = "OPEN";
			// 每名玩家保留最近 12 张报价单，防止文件无限增长。
			data.offers.values().removeIf(old -> old.playerId.equals(offer.playerId)
				&& !"OPEN".equals(old.status));
			long own = data.offers.values().stream().filter(o -> o.playerId.equals(offer.playerId)).count();
			if (own > 12) {
				for (Offer old : new java.util.ArrayList<>(data.offers.values())) {
					if (own <= 12) {
						break;
					}
					if (old.playerId.equals(offer.playerId) && !"OPEN".equals(old.status)) {
						data.offers.remove(old.id);
						own--;
					}
				}
			}
			data.offers.put(offer.id, offer);
			data.dailyOffers.computeIfAbsent(playerId + "|" + day, ignored -> new HashMap<>())
				.merge(item.id(), 1, Integer::sum);
			pruneOldDaysLocked(day);
			saveLocked();
			return offer;
		}
	}

	Offer peek(String offerId) {
		synchronized (lock) {
			return data.offers.get(offerId);
		}
	}

	/** 主线程确认报价前调用；返回报价单副本，状态未改。 */
	Offer snapshot(String offerId) {
		synchronized (lock) {
			Offer offer = data.offers.get(offerId);
			if (offer == null) {
				return null;
			}
			Offer copy = new Offer();
			copy.id = offer.id; copy.playerId = offer.playerId; copy.playerName = offer.playerName;
			copy.itemId = offer.itemId; copy.displayName = offer.displayName; copy.quantity = offer.quantity;
			copy.unitPrice = offer.unitPrice; copy.listPrice = offer.listPrice; copy.goodsTotal = offer.goodsTotal;
			copy.tax = offer.tax; copy.charge = offer.charge; copy.expiresAt = offer.expiresAt; copy.status = offer.status;
			copy.side = offer.side == null ? "buy" : offer.side;
			copy.pitch = offer.pitch;
			copy.pitchText = offer.pitchText == null ? "" : offer.pitchText;
			return copy;
		}
	}

	/** 非阻塞地把 OPEN 报价占为 PROCESSING；同一报价不能并发重复成交。 */
	boolean claim(String offerId, long now) {
		synchronized (lock) {
			Offer offer = data.offers.get(offerId);
			if (offer == null || !"OPEN".equals(offer.status) || offer.expiresAt < now) {
				return false;
			}
			offer.status = "PROCESSING";
			saveLocked();
			return true;
		}
	}

	void finish(String offerId, boolean success) {
		synchronized (lock) {
			Offer offer = data.offers.get(offerId);
			if (offer != null) {
				offer.status = success ? "DONE" : "OPEN";
				if (!success) {
					// 失败可以重试，但报价若已过期则直接关闭。
					if (offer.expiresAt < System.currentTimeMillis()) {
						offer.status = "EXPIRED";
					}
				}
				saveLocked();
			}
		}
	}

	void expire(String offerId) {
		synchronized (lock) {
			Offer offer = data.offers.get(offerId);
			if (offer != null && "OPEN".equals(offer.status)) {
				offer.status = "EXPIRED";
				saveLocked();
			}
		}
	}

	int openCount() {
		synchronized (lock) {
			return (int) data.offers.values().stream().filter(o -> "OPEN".equals(o.status)).count();
		}
	}

	/** 供主线程定期检查过期报价使用的快照列表。 */
	List<Offer> openOffers() {
		synchronized (lock) {
			List<Offer> out = new java.util.ArrayList<>();
			for (Offer offer : data.offers.values()) {
				if ("OPEN".equals(offer.status)) {
					Offer copy = new Offer();
					copy.id = offer.id; copy.playerId = offer.playerId; copy.expiresAt = offer.expiresAt;
					copy.status = offer.status;
					out.add(copy);
				}
			}
			return out;
		}
	}

	private void pruneExpiredLocked(long now) {
		boolean changed = false;
		for (Offer offer : data.offers.values()) {
			if ("OPEN".equals(offer.status) && offer.expiresAt < now) {
				offer.status = "EXPIRED";
				changed = true;
			}
		}
		if (changed) {
			saveLocked();
		}
		data.offers.values().removeIf(o -> o.expiresAt + 24 * 3600 * 1000L < now);
		if (data.offers.size() > 500) {
			// 极端情况裁剪最旧报价。
			while (data.offers.size() > 500) {
				String oldest = null;
				long t = Long.MAX_VALUE;
				for (Offer o : data.offers.values()) {
					if (o.expiresAt < t) { t = o.expiresAt; oldest = o.id; }
				}
				if (oldest == null) break;
				data.offers.remove(oldest);
			}
		}
	}

	private void pruneOldDaysLocked(String keepDay) {
		data.dailyOffers.keySet().removeIf(key -> !key.endsWith("|" + keepDay));
	}

	private void saveLocked() {
		try {
			Path parent = file.toAbsolutePath().getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temp, Json.MAPPER.toJson(data),
				StandardCharsets.UTF_8);
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException ignored) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException ignored) {
		}
	}
}
