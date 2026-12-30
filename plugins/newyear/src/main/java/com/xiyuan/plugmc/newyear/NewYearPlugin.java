package com.xiyuan.plugmc.newyear;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.logging.Level;

public final class NewYearPlugin extends JavaPlugin {
	private MarketInstallation market;

	@Override
	public void onEnable() {
		market = new MarketInstallation(getDataFolder().toPath());
		var hub = Bukkit.getWorld("hub");
		if (market.active() && hub != null) hub.setTime(14000);
		getLogger().info("newyear 已启用 · 岁华灯市 " + market.active());
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (args.length == 1 && sender.hasPermission("newyear.admin")) {
			try {
				sender.sendMessage(market.run(Bukkit.getWorld("hub"), args[0]));
			} catch (IOException ex) {
				getLogger().log(Level.SEVERE, "灯市快照操作失败", ex);
				sender.sendMessage("请检查灯市快照与日志");
			}
		} else {
			sender.sendMessage(net.kyori.adventure.text.Component.text("🏮 岁华灯市  [前往主城]",
				net.kyori.adventure.text.format.NamedTextColor.GOLD)
				.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/hub")));
		}
		return true;
	}
}
