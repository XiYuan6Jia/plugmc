package com.xiyuan.plugmc.stocks;

import org.bukkit.entity.Player;

/** server-menu 等插件打开虚拟公司交易所界面的公开入口（通过 ServicesManager 获取）。 */
public interface StockMenuService {
	/** 打开交易所首页（等同 /stock）。 */
	void openMarket(Player player);

	/** 打开指定公司的详情页。 */
	void openCompany(Player player, String code);
}
