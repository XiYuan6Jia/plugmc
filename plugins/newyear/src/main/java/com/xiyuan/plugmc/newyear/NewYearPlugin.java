package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import static net.kyori.adventure.text.format.NamedTextColor.*;

public final class NewYearPlugin extends JavaPlugin implements Listener {
	private MarketInstallation market;
	private Gala gala;

	@Override
	public void onEnable() {
		market = new MarketInstallation(getDataFolder().toPath());
		var hub = Bukkit.getWorld("hub");
		if (market.active() && hub != null) hub.setTime(14000);
		gala = new Gala(this);
		Bukkit.getPluginManager().registerEvents(this, this);
		Bukkit.getPluginManager().registerEvents(gala, this);
		Bukkit.getScheduler().runTaskTimer(this, gala::tick, 1, 2);
		getLogger().info("newyear 已启用 · 岁华灯市 " + market.active() + " · " + gala.status());
	}

	@Override
	public void onDisable() {
		if (gala != null) gala.stop();
	}

	static Component link(String title, String command) {
		return Component.text(" [" + title + "]", YELLOW).clickEvent(ClickEvent.runCommand("/" + command));
	}

	void invite(Player player) {
		player.sendMessage(Component.text("岁华灯市  ✦  北京时间元旦零点，朝北仰望", GOLD)
			.append(Component.newline()).append(link("主城灯市", "hub")).append(link("星际巨构", "mega"))
			.append(link("烟花预演／回放", "newyear preview")));
	}

	@EventHandler
	public void join(PlayerJoinEvent event) {
		Player player = event.getPlayer();
		if (System.currentTimeMillis() < FestivalClock.MIDNIGHT + 7 * 86_400_000L)
			Bukkit.getScheduler().runTaskLater(this, () -> {
				if (player.isOnline()) invite(player);
			}, 50);
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		String action = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
		if (action.equals("preview")) {
			sender.sendMessage(gala.preview(sender instanceof Player p ? p : null));
		} else if (action.equals("status")) {
			sender.sendMessage(gala.status());
		} else if (List.of("install", "check", "remove").contains(action) && sender.hasPermission("newyear.admin")) {
			try {
				sender.sendMessage(market.run(Bukkit.getWorld("hub"), action));
			} catch (IOException ex) {
				getLogger().log(Level.SEVERE, "灯市快照操作失败", ex);
				sender.sendMessage("请检查灯市快照与日志");
			}
		} else if (sender instanceof Player p) {
			invite(p);
		} else sender.sendMessage(gala.status());
		return true;
	}
}
