package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.REWARD;
import static com.xiyuan.plugmc.newyear.FestivalGoods.Period.EVENT;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class FestivalPhoto implements Listener {
	private final NewYearPlugin plugin;
	private final FestivalTokens tokens;
	private final Map<UUID,Session> sessions = new HashMap<>();

	FestivalPhoto(NewYearPlugin plugin, FestivalTokens tokens) {
		this.plugin = plugin;
		this.tokens = tokens;
		Bukkit.getPluginManager().registerEvents(this, plugin);
	}

	static boolean inside(double x, double y, double z) {
		return x >= 3 && x <= 10.5 && z >= 26 && z <= 34.5 && y >= 65 && y <= 67;
	}

	static boolean near(Location loc) {
		return loc.getWorld().getName().equals("hub") && inside(loc.getX(), loc.getY(), loc.getZ());
	}

	private boolean received(Player p) {
		return tokens.purchased(p.getUniqueId(), REWARD, "photo", EVENT) > 0;
	}

	void open(Player p) {
		boolean got = received(p);
		var page = new FestivalPage(p, tokens.settings, false, "岁华城 2027 · 一起入镜");
		page.button(4, PAINTING, GOLD, "灯下四个金边站位 · 单人也能拍", null,
			"站位朝南看镜头。独自拍可用 F5 切正面。", "摄影者站在 5 65 33，朝北略微仰望。");
		page.button(22, CLOCK, GREEN, "自愿开始 · 3 秒倒数", () -> start(p),
			"倒数消失后 F1 隐藏界面，F2 自行截图", "服务器不拍照，也不保存照片",
			"只有自己打卡，朋友需要各自点一次", got ? "已领奖，可重拍" : "首次打卡 " + tokens.settings.rewards().get("photo").amount() + " 枚通宝",
			"离开合影区取消 · 满包整理后可重拍补领");
		page.show(() -> FestivalSpots.back(p));
	}

	private void start(Player p) {
		p.closeInventory();
		if (!near(p.getLocation()) || !tokens.open()) {
			p.sendMessage("请在灯市开放期间到合影区打卡。");
			return;
		}
		var session = new Session(p);
		if (sessions.putIfAbsent(p.getUniqueId(), session) != null) return;
		session.runTaskTimer(plugin, 1, 1);
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void move(PlayerMoveEvent event) {
		var s = sessions.get(event.getPlayer().getUniqueId());
		if (s != null && !near(event.getTo())) s.stop();
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void teleport(PlayerTeleportEvent event) { move(event); }

	@EventHandler
	public void quit(PlayerQuitEvent event) {
		var s = sessions.get(event.getPlayer().getUniqueId());
		if (s != null) s.stop();
	}

	private final class Session extends BukkitRunnable {
		final Player player;
		final FestivalSettings config = tokens.settings;
		int tick;

		Session(Player player) { this.player = player; }

		void stop() {
			sessions.remove(player.getUniqueId(), this);
			cancel();
			if (player.isOnline()) player.sendActionBar(EventCurrency.text("已取消合影", GRAY));
		}

		@Override public void run() {
			long now = FestivalClock.now();
			if (!player.isOnline() || !near(player.getLocation()) || !config.open(now) || config != tokens.settings) {
				stop();
				return;
			}
			if (tick < 60) {
				if (tick % 20 == 0) player.sendActionBar(EventCurrency.text("准备截图  ✦  " + (3 - tick / 20), GOLD));
				tick++;
				return;
			}
			sessions.remove(player.getUniqueId(), this);
			cancel();
			player.sendActionBar(Component.empty());
			if (received(player)) return;
			var result = tokens.earned(player, "photo", "plaza", now);
			// 让截图画面先保持干净，通宝已经结算。
			Bukkit.getScheduler().runTaskLater(plugin, () -> {
				if (!player.isOnline()) return;
				FestivalShop.report(player, result, "合影打卡成功 · +" + resultAmount(result) + " 枚");
				if (!result.success()) player.sendMessage(NewYearPlugin.link("整理后重新打卡", "newyear photo"));
			}, 90);
		}

		private int resultAmount(EventTokenService.Result result) {
			return result.success() ? result.entry().amount() : 0;
		}
	}
}
