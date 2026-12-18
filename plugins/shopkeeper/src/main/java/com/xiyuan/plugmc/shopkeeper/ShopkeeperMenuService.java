package com.xiyuan.plugmc.shopkeeper;

import org.bukkit.entity.Player;

/** server-menu 等插件打开阿福的铺子界面、读取上架/周报状态的公开入口。 */
public interface ShopkeeperMenuService {
	void openShopMenu(Player player);
	void openShopBuy(Player player);
	void openShopSell(Player player);

	java.math.BigDecimal merchantBalance();
	java.util.List<Entry> listedEntries();
	String weeklyReviewSummary();

	record Entry(String itemId, String displayName, long stock, java.math.BigDecimal sellPrice, java.math.BigDecimal buyPrice, long soldQty, long boughtQty) {}
}
