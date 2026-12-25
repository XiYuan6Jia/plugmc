package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.model.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 轻量图形入口：总览自己的设计、专利档案；核心操作全部可用命令完成，菜单能直达。 */
public final class CloudGui implements Listener {
	private final CloudMachinePlugin plugin;
	private final CloudService service;

	public CloudGui(CloudMachinePlugin plugin, CloudService service) {
		this.plugin = plugin; this.service = service;
	}

	public static final class Holder implements InventoryHolder {
		public final String kind;
		public final String id;
		private Inventory inventory;
		Holder(String kind, String id) { this.kind = kind; this.id = id; }
		void inventory(Inventory inv) { this.inventory = inv; }
		@Override public Inventory getInventory() { return inventory; }
	}

	public void openMain(Player p) {
		Inventory inv = Bukkit.createInventory(new Holder("main", ""), 27, "§8云端机器");
		Workshop active = service.activeWorkshop(p.getUniqueId());
		ItemStack newBtn = icon(Material.LIME_CONCRETE, "§a开始新设计",
			active == null ? List.of("§7分配独立平坦工坊维度", "§7创造模式设计与保存") : List.of("§c已有未结案设计 " + active.id, "§7继续或删除后才能新建"));
		inv.setItem(10, newBtn);
		inv.setItem(12, icon(Material.OAK_DOOR, "§b继续设计",
			active == null ? List.of("§7当前没有进行中的设计") : List.of("§7" + active.id, "§7状态：" + active.status)));
		inv.setItem(14, icon(Material.ANVIL, "§6确认完工并验证",
			List.of("§7封存当前工坊，强制旁观", "§7按服务器时钟后台采样验证")));
		inv.setItem(16, icon(Material.LAVA_BUCKET, "§c放弃并删除设计",
			active == null ? List.of("§7没有可删除的设计") : List.of("§7删除 " + active.id + " 与其维度")));
		inv.setItem(19, icon(Material.PAPER, "§e我的专利与调用", List.of("§7专利档案只读保存，不再运行", "§7每个调用独立仓库、共享全局时钟")));
		inv.setItem(22, icon(Material.BOOK, "§f查看命令帮助", List.of("§7/new /continue /confirm /abandon", "§7/patents /calls /view")));
		inv.setItem(26, icon(Material.BARRIER, "§7关闭", List.of()));
		p.openInventory(inv);
	}

	private static ItemStack icon(Material mat, String name, List<String> lore) {
		ItemStack item = new ItemStack(mat);
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.setDisplayName(name);
			meta.setLore(lore);
			meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
			item.setItemMeta(meta);
		}
		return item;
	}

	@EventHandler
	public void onClick(InventoryClickEvent e) {
		if (!(e.getInventory().getHolder() instanceof Holder holder)) return;
		e.setCancelled(true);
		if (!(e.getWhoClicked() instanceof Player p)) return;
		int slot = e.getRawSlot();
		if (slot == 26) { p.closeInventory(); return; }
		if (holder.kind.equals("main")) {
			p.closeInventory();
			switch (slot) {
				case 10 -> p.performCommand("cloudmachine new");
				case 12 -> p.performCommand("cloudmachine continue");
				case 14 -> p.performCommand("cloudmachine confirm");
				case 16 -> p.performCommand("cloudmachine abandon");
				case 19 -> p.performCommand("cloudmachine patents");
				case 22 -> p.performCommand("cloudmachine help");
				default -> { }
			}
		}
	}
}
