package com.xiyuan.plugmc.newyear;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.FestivalClock.MIDNIGHT;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Midnight implements Listener {
	private final NewYearPlugin plugin;
	private final Set<UUID> online = new HashSet<>();
	private MidnightLedger ledger;
	private long retry;

	Midnight(NewYearPlugin plugin) {
		this.plugin = plugin;
		try {
			ledger = new MidnightLedger(plugin.getDataFolder().toPath().resolve("midnight-2027.json"), FestivalClock.now());
		} catch (Exception ex) {
			plugin.getLogger().log(Level.SEVERE, "无法核对守岁记录，保持原件，红包独立开放", ex);
			return;
		}
		Bukkit.getOnlinePlayers().forEach(p -> online.add(p.getUniqueId()));
		Bukkit.getPluginManager().registerEvents(this, plugin);
		Bukkit.getScheduler().runTaskTimer(plugin, this::poll, 1, 1);
		if (ledger.missed()) plugin.getLogger().warning(ledger.status());
		poll();
	}

	// 事件也检查边界。跳 tick 后本秒新来的不能算，刚跨点退出的人不能丢。
	@EventHandler(priority = EventPriority.LOWEST)
	public void join(PlayerJoinEvent e) {
		poll();
		online.add(e.getPlayer().getUniqueId());
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void quit(PlayerQuitEvent e) {
		poll();
		online.remove(e.getPlayer().getUniqueId());
	}

	boolean present(UUID id) { return ledger != null && ledger.present(id); }
	String status() { return ledger == null ? "守岁记录异常，请查日志" : ledger.status(); }

	void poll() {
		if (ledger == null) return;
		long now = FestivalClock.now();
		boolean crossed = ledger.observe(now, online);
		if (ledger.needsSave() && now >= retry) {
			try {
				ledger.save();
				Bukkit.getScheduler().runTask(plugin, plugin::syncWatchTitles);
				plugin.getLogger().info(ledger.status());
			} catch (IOException ex) {
				retry = now + 5000;
				plugin.getLogger().log(Level.SEVERE, "守岁名单写入失败，将按原名单重试", ex);
			}
		}
		if (crossed) for (UUID id : online) {
			var player = Bukkit.getPlayer(id);
			if (player != null) player.sendMessage(EventCurrency.text("新年快乐！愿岁岁相逢。", GOLD)
				.append(NewYearPlugin.link("零点红包", "newyear midnight")));
		}
	}

	static Entry claimed(List<Entry> history) {
		return history.stream().filter(e -> e.action() == Action.REWARD && e.source().equals("midnight")).findFirst().orElse(null);
	}

	static String state(Entry receipt, FestivalSettings settings, long now) {
		if (receipt != null) return "已领取 " + receipt.amount() + " 枚岁华通宝";
		if (now >= settings.midnightEnd()) return "领取已结束";
		if (now < Math.max(MIDNIGHT, settings.start())) return "待领取 · " + FestivalSettings.time(Math.max(MIDNIGHT, settings.start())) + " 开放";
		return "红包可领 · 尚未领取";
	}

	void open(Player p, FestivalTokens tokens) {
		long now = FestivalClock.now();
		var cfg = tokens.settings;
		var receipt = claimed(tokens.history(p.getUniqueId()));
		String amount = cfg.rewards().get("midnight").amount();
		var page = new FestivalPage(p, cfg, false, "岁华灯市 · 零点红包");
		page.button(4, CLOCK, GOLD, "北京时间 · 新年第一份礼", null,
			FestivalSettings.time(Math.max(MIDNIGHT, cfg.start())) + " 起", FestivalSettings.time(cfg.midnightEnd()) + " 前",
			"错过零点也能领 · 每人一次", "只发岁华通宝，不发金币");
		boolean can = cfg.open(now) && now >= MIDNIGHT && now < cfg.midnightEnd() && receipt == null;
		page.button(22, can ? RED_BUNDLE : PAPER, can ? GREEN : YELLOW,
			can ? "点击领取 " + amount + " 枚岁华通宝" : state(receipt, cfg, now), () -> {
				if (can) {
					var result = tokens.earned(p, "midnight", "envelope", FestivalClock.now());
					FestivalShop.report(p, result, "新年快乐 · 已领取 " + amount + " 枚");
				}
				open(p, tokens);
			}, can ? "留出背包空间，满包可重试" : "点击刷新领取状态");
		page.button(31, LANTERN, AQUA, now < MIDNIGHT ? "正式跨点在线才记录守岁" :
			present(p.getUniqueId()) ? "你在正式零点守岁" : "暂无正式守岁记录", null, "领取红包不影响守岁记录");
		page.button(49, BARREL, GOLD, "去兑换", () -> FestivalSpots.run(p, "newyear shop"));
		page.show(() -> FestivalSpots.back(p));
		long change = now < Math.max(MIDNIGHT, cfg.start()) ? Math.max(MIDNIGHT, cfg.start()) : cfg.midnightEnd();
		if (receipt == null && now < change) {
			new org.bukkit.scheduler.BukkitRunnable() {
				@Override public void run() {
					if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != page) { cancel(); return; }
					if (FestivalClock.now() >= change || tokens.settings != cfg) {
						cancel();
						open(p, tokens);
					}
				}
			}.runTaskTimer(plugin, 10, 10);
		}
	}
}
