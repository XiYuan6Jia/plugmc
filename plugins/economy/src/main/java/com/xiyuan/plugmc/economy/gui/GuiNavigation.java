package com.xiyuan.plugmc.economy.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * 子页面导航：优先回到 server-menu 的交易与经济分类，未安装该插件时退化为关闭界面。
 */
public final class GuiNavigation {
	private static final String MENU_PLUGIN = "server-menu";
	private static final String MENU_COMMAND = "server-menu:menu economy";

	private GuiNavigation() {
	}

	public static boolean hasParentMenu() {
		Plugin menu = Bukkit.getPluginManager().getPlugin(MENU_PLUGIN);
		return menu != null && menu.isEnabled();
	}

	public static void back(Player player) {
		if (!hasParentMenu() || !player.performCommand(MENU_COMMAND)) {
			player.closeInventory();
		}
	}

	public static ItemStack backButton() {
		return button(hasParentMenu()
			? List.of("&7返回交易与经济分类")
			: List.of("&7关闭当前界面"));
	}

	private static ItemStack button(List<String> lore) {
		ItemStack item = new ItemStack(Material.ARROW);
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.displayName(MenuText.component(hasParentMenu() ? "&e返回交易与经济" : "&c关闭"));
			meta.lore(MenuText.components(lore));
			item.setItemMeta(meta);
		}
		return item;
	}
}
