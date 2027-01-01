package com.xiyuan.plugmc.arcade;

import com.xiyuan.plugmc.roles.PlayerRoleService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.io.IOException;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import org.bukkit.command.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.ServicePriority;

public final class Arcade extends JavaPlugin implements Listener, ArcadeService {
	final Worlds worlds = new Worlds(this);
	final Rooms rooms = new Rooms(this);
	final Map<String,Game> games = new LinkedHashMap<>();
	final Views ui = new Views(this);
	Sessions sessions;
	Records records;
	private final Lobby lobby = new Lobby(this);
	private boolean closing;

	@Override public void onEnable() {
		getDataFolder().mkdirs();
		sessions = new Sessions(this);
		Bukkit.getPluginManager().registerEvents(this, this);
		Bukkit.getPluginManager().registerEvents(new Protection(this), this);
		worlds.install();
		try { records = new Records(this); } catch (Exception ex) { worlds.fail(ex); }
		Bukkit.getServicesManager().register(ArcadeService.class, this, this, ServicePriority.Normal);
		register(new Pillars(this));
		try { register(new Builders(this)); }
		catch (Exception ex) { worlds.fail(ex); }
		register(new Guard(this));
		lobby.install();
		getLogger().info("小游戏中心 已启用 · " + report());
	}

	@Override public void onDisable() {
		closing = true;
		rooms.finish("服务器重启", false);
		lobby.clear();
		if (sessions != null) worlds.release();
	}

	@Override public boolean playing(UUID id) { return sessions.locked(id); }
	@Override public boolean isInstance(World world) { return Worlds.game(world); }
	@Override public void register(Game game) {
		if (!Bukkit.isPrimaryThread() || !game.info().id().matches("[a-z0-9_]+") ||
				games.putIfAbsent(game.info().id(), game) != null) throw new IllegalArgumentException("游戏注册失败");
	}
	boolean open(Game g) { return !closing && records != null && getConfig().getBoolean("enabled." + g.info().id(), true); }
	boolean busy() { return rooms.active != null || sessions.busy(); }
	boolean admin(CommandSender p) { return p.hasPermission("arcade.admin"); }
	String report() {
		return worlds.report() + " · 玩法 " + games.keySet() + " · 待恢复 " + sessions.pending().size()
			+ " · 房间 " + rooms.all.size() + " · 接待牌 " + lobby.count();
	}

	void exit(Player p, boolean hub) {
		var r = rooms.of(p.getUniqueId());
		if (r != null) rooms.leave(p.getUniqueId());
		else if (playing(p.getUniqueId())) sessions.recover(p);
		if (hub && !playing(p.getUniqueId()) && !Worlds.game(p.getWorld())) p.performCommand("hub");
	}

	void evacuate(Player admin) {
		if (closing || !admin(admin)) return;
		closing = true;
		var original = List.copyOf(rooms.all.values());
		for (var r : original) r.tell("管理员将在 10 秒后结束游戏并带大家回城");
		Bukkit.getScheduler().runTaskLater(this, () -> {
			for (var r : original) {
				if (r.state == Rooms.State.CLOSED) continue;
				var ids = List.copyOf(r.members.keySet());
				rooms.close(r);
				for (UUID id : ids) {
					var p = Bukkit.getPlayer(id);
					if (p != null && !playing(id) && !Worlds.game(p.getWorld())) p.performCommand("hub");
				}
			}
			closing = false;
		}, 200);
	}

	static Component link(String name, String args) {
		return Component.text(" [" + name + "] ", AQUA).clickEvent(ClickEvent.runCommand("/arcade " + args));
	}

	@Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		String op = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
		if (admin(sender)) {
			if (op.equals("check")) { lobby.inspect(); sender.sendMessage(report()); return true; }
			if (op.equals("stop")) { rooms.finish("管理员安全结束", false); return true; }
		}
		if (!(sender instanceof Player p)) return true;
		if (op.equals("leave") || op.equals("hub")) { exit(p, op.equals("hub")); return true; }
		if (playing(p.getUniqueId())) { ui.home(p); return true; }
		if (Worlds.cloud(p.getWorld())) { p.sendMessage("请先退出云端工坊"); return true; }
		switch (op) {
			case "worlds" -> { if (admin(p)) worlds.show(p, 0); }
			case "admin" -> ui.admin(p);
			case "accept", "deny" -> { if (args.length == 2) rooms.answer(p, args[1], op.equals("accept")); }
			case "game", "solo", "create" -> {
				Game g = args.length == 2 ? games.get(args[1]) : null;
				if (g == null) ui.games(p, false);
				else if (op.equals("solo")) ui.solo(p, g);
				else if (op.equals("create")) rooms.create(p, g, Rooms.Policy.PUBLIC);
				else ui.details(p, g);
			}
			case "invites" -> ui.invitations(p);
			case "stats" -> ui.stats(p, false);
			case "games" -> ui.home(p);
			case "list" -> ui.list(p, true, false);
			case "room" -> {
				var r = rooms.of(p.getUniqueId());
				if (r == null) ui.list(p, true, false); else ui.room(p, r);
			}
			default -> ui.home(p);
		}
		return true;
	}

	@EventHandler public void click(InventoryClickEvent e) {
		if (!(e.getView().getTopInventory().getHolder(false) instanceof Page page)) return;
		e.setCancelled(true);
		if (!(e.getWhoClicked() instanceof Player p) || !(e.isLeftClick() || e.isRightClick())) return;
		int slot = e.getRawSlot();
		Bukkit.getScheduler().runTask(this, () -> {
			if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder(false) == page
					&& (!page.admin || admin(p))) page.select(p, slot);
		});
	}

	@EventHandler public void drag(InventoryDragEvent e) {
		if (e.getView().getTopInventory().getHolder(false) instanceof Page) e.setCancelled(true);
	}
}
