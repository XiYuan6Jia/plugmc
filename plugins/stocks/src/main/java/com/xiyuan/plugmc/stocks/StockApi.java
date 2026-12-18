package com.xiyuan.plugmc.stocks;

import org.bukkit.entity.Player;

/** StockMenuService 的实现：委托给插件 GUI。 */
final class StockApi implements StockMenuService {
	private final StocksPlugin plugin;

	StockApi(StocksPlugin plugin) {
		this.plugin = plugin;
	}

	@Override
	public void openMarket(Player player) {
		if (player == null) return;
		if (!player.hasPermission("stock.use")) {
			player.sendMessage(StockText.component("&c你没有权限使用虚拟公司交易所。"));
			return;
		}
		plugin.gui().openHome(player);
	}

	@Override
	public void openCompany(Player player, String code) {
		if (player == null) return;
		if (!player.hasPermission("stock.use")) {
			player.sendMessage(StockText.component("&c你没有权限使用虚拟公司交易所。"));
			return;
		}
		if (plugin.engine().spec(code) == null) {
			player.sendMessage(StockText.component("&c没有这家公司：" + code));
			return;
		}
		plugin.gui().openCompany(player, code.toUpperCase(java.util.Locale.ROOT));
	}
}
