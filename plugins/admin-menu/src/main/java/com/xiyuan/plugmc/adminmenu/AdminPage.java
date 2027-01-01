package com.xiyuan.plugmc.adminmenu;

import com.xiyuan.plugmc.ui.MenuSound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** 操作只由服务器创建，按持有者与槽位派发，不解析物品名或客户端文本。 */
final class AdminPage implements InventoryHolder {
	private final Inventory inventory;
	private final int closeSlot;
	private final Map<Integer, Runnable> actions = new HashMap<>();

	AdminPage(String title) {
		closeSlot = title.equals("管理员菜单") ? 49 : 53;
		inventory = Bukkit.createInventory(this, 54, Component.text(title, NamedTextColor.DARK_GRAY));
	}

	@Override
	public Inventory getInventory() {
		return inventory;
	}

	void button(int slot, Material material, NamedTextColor color, String title, Runnable action, String... lore) {
		ItemStack item = new ItemStack(material);
		item.editMeta(meta -> {
			meta.displayName(Component.text(title, color).decoration(TextDecoration.ITALIC, false));
			meta.lore(Arrays.stream(lore).map(line -> Component.text(line, NamedTextColor.GRAY)
				.decoration(TextDecoration.ITALIC, false)).toList());
		});
		inventory.setItem(slot, item);
		if (action != null) actions.put(slot, action);
	}

	void select(Player p, int slot) {
		var action = actions.get(slot);
		if (action == null) return;
		(slot == 45 ? MenuSound.BACK : slot == closeSlot ? MenuSound.CLOSE : MenuSound.OPEN).play(p);
		action.run();
	}

	void show(Player p, Runnable back) {
		button(45, Material.ARROW, NamedTextColor.AQUA, "返回上页", back);
		button(closeSlot, Material.BARRIER, NamedTextColor.RED, "关闭", p::closeInventory);
		p.openInventory(inventory);
	}
}
