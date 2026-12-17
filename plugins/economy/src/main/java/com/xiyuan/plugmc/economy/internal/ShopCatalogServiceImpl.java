package com.xiyuan.plugmc.economy.internal;

import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import com.xiyuan.plugmc.economy.shop.ShopConfig;
import com.xiyuan.plugmc.economy.shop.ShopItem;
import com.xiyuan.plugmc.economy.shop.ShopService;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * {@link ShopCatalogService} 的实现：把目录与议价购买转给 {@link ShopService}，
 * 所有结算、限额、银行抵扣都仍由系统商店原有逻辑完成。
 *
 * <p>插件停用时先注销服务再调用 {@link #shutdown()}；即使调用方仍持有旧引用，
 * 之后的目录查询也会安全返回空、购买返回 {@code SHOP_UNAVAILABLE}，不会因商店字段已置空而抛 NPE。</p>
 */
public final class ShopCatalogServiceImpl implements ShopCatalogService {
	private volatile ShopService shop;
	private final int decimalPlaces;
	private final BigDecimal zero;

	public ShopCatalogServiceImpl(ShopService shop) {
		this.shop = shop;
		this.decimalPlaces = shop.decimalPlaces();
		this.zero = BigDecimal.ZERO.setScale(decimalPlaces);
	}

	/** 停止对外服务（onDisable 在注销 ServicesManager 后调用）。 */
	public void shutdown() {
		this.shop = null;
	}

	@Override
	public List<CatalogItem> catalog() {
		ShopService current = shop;
		if (current == null) {
			return List.of();
		}
		ShopConfig settings = current.settings();
		return current.goods().items().stream()
			.map(item -> snapshot(item, settings))
			.toList();
	}

	@Override
	public Optional<CatalogItem> find(String idOrMaterialOrAlias) {
		ShopService current = shop;
		if (current == null || idOrMaterialOrAlias == null) {
			return Optional.empty();
		}
		ShopConfig settings = current.settings();
		return current.goods().find(idOrMaterialOrAlias).map(item -> snapshot(item, settings));
	}

	private CatalogItem snapshot(ShopItem item, ShopConfig settings) {
		String displayName = item.aliases().isEmpty() ? item.id() : item.aliases().get(0);
		return new CatalogItem(
			item.id(),
			displayName,
			item.material().name(),
			item.buyPrice(),
			settings.effectiveBuyLimit(item.dailyBuyLimit()),
			List.copyOf(item.aliases())
		);
	}

	@Override
	public BargainResult bargainBuy(Player player, String itemId, int quantity, BigDecimal negotiatedUnitPrice) {
		ShopService current = shop;
		if (current == null) {
			String query = itemId == null ? "" : itemId;
			String message = "系统商店暂不可用。";
			if (player != null) {
				player.sendMessage(message);
			}
			return new BargainResult(
				false, ResultCode.SHOP_UNAVAILABLE, query, quantity, 0,
				zero, zero, zero, zero, zero, zero, zero, message
			);
		}
		return current.bargainBuy(player, itemId, quantity, negotiatedUnitPrice);
	}

	@Override
	public BigDecimal taxFor(BigDecimal subtotal) {
		if (subtotal == null) {
			throw new IllegalArgumentException("金额不能为空");
		}
		if (subtotal.signum() < 0) {
			throw new IllegalArgumentException("金额必须是非负数");
		}
		ShopService current = shop;
		if (current == null) {
			throw new IllegalStateException("系统商店暂不可用");
		}
		return current.taxFor(subtotal);
	}
}
