package com.xiyuan.plugmc.arcade;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class Arcade extends JavaPlugin implements Listener {
	final Worlds worlds = new Worlds(this);

	@Override public void onEnable() {
		getDataFolder().mkdirs();
		Bukkit.getPluginManager().registerEvents(this, this);
		worlds.install();
		getLogger().info("小游戏中心 已启用 · " + worlds.report());
	}

	@Override public void onDisable() {
		worlds.release();
	}

	boolean busy() { return false; }

	@Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		String action = args.length == 0 ? "" : args[0].toLowerCase(java.util.Locale.ROOT);
		if (!sender.hasPermission("arcade.admin")) {
			sender.sendMessage("小游戏中心正在筹备中");
			return true;
		}
		if (sender instanceof Player p && !action.equals("check")) worlds.show(p, 0);
		else sender.sendMessage(worlds.report());
		return true;
	}

	@EventHandler public void click(InventoryClickEvent e) {
		if (!(e.getView().getTopInventory().getHolder(false) instanceof Page page)) return;
		e.setCancelled(true);
		if (!(e.getWhoClicked() instanceof Player p) || !(e.isLeftClick() || e.isRightClick())) return;
		int slot = e.getRawSlot();
		Bukkit.getScheduler().runTask(this, () -> {
			if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder(false) == page
					&& p.hasPermission("arcade.admin")) page.select(p, slot);
		});
	}

	@EventHandler public void drag(InventoryDragEvent e) {
		if (e.getView().getTopInventory().getHolder(false) instanceof Page) e.setCancelled(true);
	}
}
