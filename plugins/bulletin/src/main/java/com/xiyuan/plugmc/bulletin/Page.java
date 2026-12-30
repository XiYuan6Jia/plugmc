package com.xiyuan.plugmc.bulletin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.*;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Page implements InventoryHolder {
	final Player player;
	final long generation;
	final boolean admin;
	final Map<Integer, Runnable> clicks = new HashMap<>();
	final List<Runnable> timers = new ArrayList<>();
	private final Inventory inv;

	Page(Bulletin plugin, Player p, String title, boolean admin) {
		player = p;
		this.admin = admin;
		generation = plugin.board.generation;
		inv = Bukkit.createInventory(this, 54, Component.text(title, DARK_GRAY));
		for (int pos : new int[]{0,1,7,8,36,44})
			button(pos, admin ? ORANGE_STAINED_GLASS_PANE : CYAN_STAINED_GLASS_PANE, GRAY, " ", null);
	}

	static Component text(String s, NamedTextColor color) {
		return Component.text(s, color).decoration(TextDecoration.ITALIC, false);
	}

	static List<String> wrap(String s) {
		List<String> lines = new ArrayList<>();
		for (String row : s.split("\\R", -1)) {
			StringBuilder line = new StringBuilder();
			int width = 0;
			for (int cp : row.codePoints().toArray()) {
				int size = cp < 128 ? 1 : 2;
				if (width + size > 44) {
					lines.add(line.toString());
					line.setLength(0);
					width = 0;
				}
				line.appendCodePoint(cp);
				width += size;
			}
			lines.add(line.toString());
		}
		return lines;
	}

	void button(int slot, Material type, NamedTextColor color, String title, Runnable action, String... lore) {
		var item = new ItemStack(type);
		item.editMeta(meta -> {
			meta.displayName(text(title, color));
			var lines = Arrays.stream(lore).flatMap(s -> wrap(s).stream()).map(s -> text(s, s.startsWith("›") ? YELLOW : GRAY)).toList();
			meta.lore(lines);
		});
		inv.setItem(slot, item);
		if (action != null) clicks.put(slot, action);
	}

	static int grid(int index) { return 10 + index / 7 * 9 + index % 7; }

	void timer(java.util.function.Supplier<String> value, java.util.function.Consumer<String> render) {
		timers.add(new Runnable() {
			String previous;
			@Override public void run() {
				String current = value.get();
				if (!current.equals(previous)) {
					render.accept(current);
					previous = current;
				}
			}
		});
		timers.getLast().run();
	}

	void pages(int page, int count, int size, java.util.function.IntConsumer turn) {
		if (page > 0) button(46, PAPER, AQUA, "上一页", () -> turn.accept(page - 1));
		if ((page + 1) * size < count) button(52, PAPER, AQUA, "下一页", () -> turn.accept(page + 1));
		if (count > size) button(51, MAP, GRAY, "第 " + (page + 1) + " / " + ((count + size - 1) / size) + " 页", null);
	}

	void show(Runnable back) {
		if (back != null) button(45, ARROW, AQUA, "返回上级", back);
		button(53, BARRIER, RED, "关闭", player::closeInventory);
		player.openInventory(inv);
	}

	@Override public Inventory getInventory() { return inv; }
}
