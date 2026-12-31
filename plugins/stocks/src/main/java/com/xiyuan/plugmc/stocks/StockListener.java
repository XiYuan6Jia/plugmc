package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.economy.api.EconomyTransactionEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 真实活动监听：
 *  - 熔炉/高炉亲手取出的铁锭 → 赤炉钢铁（STEEL）经营收入；
 *  - 成功收竿的钓鱼 → 蓝湾渔业（FISH）经营收入（分 鱼/宝物/垃圾 三档）；
 *  - economy 成交类事务 → 远方商行（TRADE）按成交额抽成；
 *  - 玩家进服提示待领分红。
 * 矿物/农作物由 news 周报实时预览轮询（见 StocksPlugin.pollNews），与新闻口径一致。
 */
final class StockListener implements Listener {
	private final StocksPlugin plugin;
	private final Map<UUID, Long> lastFishAt = new ConcurrentHashMap<>();

	StockListener(StocksPlugin plugin) {
		this.plugin = plugin;
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onFurnaceExtract(FurnaceExtractEvent event) {
		if (com.xiyuan.plugmc.ui.ArcadeGuard.active(event.getPlayer())) return;
		try {
			ItemStack stack = event.getItemStack();
			if (stack == null || stack.getType() != org.bukkit.Material.IRON_INGOT) {
				return;
			}
			int amount = Math.max(1, event.getItemAmount());
			long now = System.currentTimeMillis();
			BigDecimal income = plugin.operatingIncome("STEEL", event.getPlayer().getUniqueId(), "IRON_INGOT", amount, "熔炼铁锭", now);
			if (income.signum() > 0) {
				plugin.engine().markPrice("STEEL", now);
			}
		} catch (RuntimeException exception) {
			plugin.getLogger().warning("处理熔炉取出事件失败：" + exception.getMessage());
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onFish(PlayerFishEvent event) {
		if (event.getHook().getScoreboardTags().contains("suihua_koi_hook")) return;
		if (com.xiyuan.plugmc.ui.ArcadeGuard.active(event.getPlayer())) return;
		if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
			return;
		}
		try {
			ItemStack caught = event.getCaught() instanceof org.bukkit.entity.Item item ? item.getItemStack() : null;
			String key;
			String text;
			if (caught == null) {
				return;
			}
			org.bukkit.Material type = caught.getType();
			if (type == org.bukkit.Material.COD || type == org.bukkit.Material.SALMON || type == org.bukkit.Material.PUFFERFISH
				|| type == org.bukkit.Material.TROPICAL_FISH) {
				key = "FISH";
				text = "钓到 " + plugin.itemName(type.name());
			} else if (type == org.bukkit.Material.BOW || type == org.bukkit.Material.ENCHANTED_BOOK || type == org.bukkit.Material.FISHING_ROD
				|| type == org.bukkit.Material.NAME_TAG || type == org.bukkit.Material.NAUTILUS_SHELL || type == org.bukkit.Material.SADDLE
				|| type == org.bukkit.Material.LILY_PAD || type == org.bukkit.Material.BOOK) {
				key = "TREASURE";
				text = "钓到宝物 " + plugin.itemName(type.name());
			} else {
				key = "JUNK";
				text = "钓到杂物 " + plugin.itemName(type.name());
			}
			UUID playerId = event.getPlayer().getUniqueId();
			long now = System.currentTimeMillis();
			BigDecimal income = plugin.operatingIncome("FISH", playerId, key, 1, text, now);
			if (income.signum() > 0) {
				plugin.engine().markPrice("FISH", now);
			}
		} catch (RuntimeException exception) {
			plugin.getLogger().warning("处理钓鱼事件失败：" + exception.getMessage());
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEconomy(EconomyTransactionEvent event) {
		try {
			plugin.tradeRevenue(event);
		} catch (RuntimeException exception) {
			plugin.getLogger().warning("处理经济事务失败：" + exception.getMessage());
		}
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		try {
			int pending = plugin.engine().pendingTotal(event.getPlayer().getUniqueId());
			if (pending > 0) {
				event.getPlayer().sendMessage(StockText.component("&e[交易所] 你有 " + pending + " 件待领分红，在服务器菜单「虚拟公司交易所 → 我的持仓」里点「领取分红」即可到账。"));
			}
		} catch (RuntimeException ignored) {
		}
	}
}
