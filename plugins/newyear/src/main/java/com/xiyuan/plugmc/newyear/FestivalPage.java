package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventCurrency.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class FestivalPage implements InventoryHolder {
	final Player owner;
	final FestivalSettings settings;
	final boolean admin;
	final Map<Integer, Runnable> actions = new HashMap<>();
	private final Inventory inventory;

	FestivalPage(Player p, FestivalSettings settings, boolean admin, String title) {
		owner = p;
		this.settings = settings;
		this.admin = admin;
		inventory = Bukkit.createInventory(this, 54, Component.text(title, DARK_GRAY));
	}

	@Override public Inventory getInventory() { return inventory; }

	void put(int slot, ItemStack icon, Runnable action) {
		inventory.setItem(slot, icon);
		if (action != null) actions.put(slot, action);
	}

	void button(int slot, Material type, NamedTextColor color, String title, Runnable action, String... lore) {
		var item = new ItemStack(type);
		item.editMeta(meta -> {
			meta.displayName(text(title, color));
			meta.lore(Arrays.stream(lore).map(s -> text(s, GRAY)).toList());
		});
		put(slot, item, action);
	}

	void show(Runnable back) {
		button(45, Material.ARROW, AQUA, "返回上级", back);
		button(53, Material.BARRIER, RED, "关闭", owner::closeInventory);
		owner.openInventory(inventory);
	}
}
