package com.xiyuan.plugmc.economy.gui;

import com.xiyuan.plugmc.ui.MenuSound;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 经济系统通用 GUI 容器。所有槽位点击先被取消，再按 actions 分发。
 */
public final class EconomyMenuHolder implements InventoryHolder {
	private final Inventory inventory;
	private final Map<Integer, Consumer<Player>> actions = new HashMap<>();
	private final Map<Integer, BiConsumer<Player, ClickType>> clickActions = new HashMap<>();

	public EconomyMenuHolder(int rows, String title) {
		this.inventory = Bukkit.createInventory(this, rows * 9, MenuText.component(title));
	}

	@Override
	public Inventory getInventory() {
		return inventory;
	}

	public void set(int slot, ItemStack item, Consumer<Player> action) {
		inventory.setItem(slot, item);
		clickActions.remove(slot);
		if (action == null) {
			actions.remove(slot);
		} else {
			actions.put(slot, action);
		}
	}

	public void link(int slot, ItemStack item, Consumer<Player> action) {
		set(slot, item, player -> {
			MenuSound.OPEN.play(player);
			action.accept(player);
		});
	}

	public void setClick(int slot, ItemStack item, BiConsumer<Player, ClickType> action) {
		inventory.setItem(slot, item);
		actions.remove(slot);
		if (action == null) {
			clickActions.remove(slot);
		} else {
			clickActions.put(slot, action);
		}
	}

	/** 所有只读列表共用底栏，翻页键与返回键始终分开。 */
	void footer(String parent, Consumer<Player> back) {
		int start = inventory.getSize() - 9;
		if (back != null) {
			set(start, nav(Material.ARROW, "&e返回" + parent), back);
		} else if (GuiNavigation.hasParentMenu()) {
			set(start, GuiNavigation.backButton(), GuiNavigation::back);
		}
		set(start + 4, nav(Material.BARRIER, "&c关闭"), Player::closeInventory);
	}

	void rootFooter() {
		footer("", null);
	}

	private ItemStack nav(Material icon, String text) {
		ItemStack item = new ItemStack(icon);
		item.editMeta(meta -> meta.displayName(MenuText.component(text)));
		return item;
	}

	public void fill(ItemStack item) {
		for (int slot = 0; slot < inventory.getSize(); slot++) {
			if (inventory.getItem(slot) == null) {
				inventory.setItem(slot, item.clone());
			}
		}
	}

	public void handle(Player player, int slot) {
		handle(player, slot, ClickType.LEFT);
	}

	public void handle(Player player, int slot, ClickType click) {
		BiConsumer<Player, ClickType> clickAction = clickActions.get(slot);
		if (clickAction != null) {
			clickAction.accept(player, click == null ? ClickType.LEFT : click);
			return;
		}
		Consumer<Player> action = actions.get(slot);
		if (action != null) {
			int offset = slot - (inventory.getSize() - 9);
			if (offset == 2 || offset == 6) MenuSound.PAGE.play(player);
			else if ((offset == 0 || offset == 8) && inventory.getItem(slot).getType() == Material.ARROW) MenuSound.BACK.play(player);
			else if (offset == 4 && inventory.getItem(slot).getType() == Material.BARRIER) MenuSound.CLOSE.play(player);
			action.accept(player);
		}
	}
}
