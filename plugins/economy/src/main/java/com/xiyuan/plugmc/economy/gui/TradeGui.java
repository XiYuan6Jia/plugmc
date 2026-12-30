package com.xiyuan.plugmc.economy.gui;

import com.xiyuan.plugmc.economy.trade.TradeManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * 在线玩家列表：点击头颅发起交易请求，若对方已向自己发起请求则点击直接接受。
 */
public final class TradeGui {
	private final TradeManager tradeManager;

	public TradeGui(TradeManager tradeManager) {
		this.tradeManager = tradeManager;
	}

	public void open(Player player) {
		open(player, 0);
	}

	private void open(Player player, int page) {
		List<Player> others = new ArrayList<>();
		for (Player online : Bukkit.getOnlinePlayers()) {
			if (online != player && player.canSee(online)) {
				others.add(online);
			}
		}

		others.sort(java.util.Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
		int pages = Math.max(1, (others.size() + 44) / 45);
		int current = Math.clamp(page, 0, pages - 1);
		int start = current * 45;
		EconomyMenuHolder holder = new EconomyMenuHolder(6, "&8选择交易对象 &7(" + (current + 1) + "/" + pages + ")");
		holder.fill(item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of()));
		for (int index = 0; index < 45 && start + index < others.size(); index++) {
			Player target = others.get(start + index);
			boolean incoming = tradeManager.hasPendingFrom(player, target);
			holder.set(index, head(target, incoming), p -> {
				if (incoming && tradeManager.hasPendingFrom(p, target)) {
					tradeManager.accept(p, target.getName());
				} else {
					tradeManager.request(p, target.getName());
				}
			});
		}
		if (others.isEmpty()) {
			holder.set(22, item(Material.GRAY_DYE, "&7暂无其他在线玩家", List.of("&8邀请朋友进服后再交易")), null);
		}
		holder.rootFooter();
		if (current > 0) holder.set(47, item(Material.ARROW, "&e上一页", List.of()), p -> open(p, current - 1));
		if (current + 1 < pages) holder.set(51, item(Material.ARROW, "&e下一页", List.of()), p -> open(p, current + 1));
		player.openInventory(holder.getInventory());
	}

	private ItemStack head(Player target, boolean incoming) {
		ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
		if (skull.getItemMeta() instanceof SkullMeta meta) {
			meta.setOwningPlayer(target);
			meta.displayName(MenuText.component((incoming ? "&a" : "&f") + target.getName()));
			meta.lore(MenuText.components(incoming
				? List.of("&a对方请求与你交易", "&e点击接受")
				: List.of("&7点击发送交易请求")));
			skull.setItemMeta(meta);
		}
		return skull;
	}

	private ItemStack item(Material material, String name, List<String> lore) {
		ItemStack stack = new ItemStack(material);
		ItemMeta meta = stack.getItemMeta();
		if (meta != null) {
			meta.displayName(MenuText.component(name));
			if (!lore.isEmpty()) {
				meta.lore(MenuText.components(lore));
			}
			stack.setItemMeta(meta);
		}
		return stack;
	}
}
