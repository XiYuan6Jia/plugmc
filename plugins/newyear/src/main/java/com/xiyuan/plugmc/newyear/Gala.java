package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.FireworkExplodeEvent;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Gala implements Listener {
	private final NewYearPlugin plugin;
	private final BossBar bar = BossBar.bossBar(Component.empty(), 1, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
	private final Map<World, Location> stages = new LinkedHashMap<>();
	private final Map<String, Integer> bursts = new LinkedHashMap<>();
	private long target, nextPreview;
	private boolean rehearsal;
	private int lastBeat = Integer.MIN_VALUE;
	private int lastSecond = Integer.MIN_VALUE;

	Gala(NewYearPlugin plugin) {
		this.plugin = plugin;
	}

	private List<World> worlds() {
		return java.util.stream.Stream.of(Bukkit.getWorld(NamespacedKey.minecraft("overworld")),
			Bukkit.getWorld("hub"), Bukkit.getWorld(new NamespacedKey("plugmc", "mega")))
			.filter(java.util.Objects::nonNull).distinct().toList();
	}

	String status() {
		return "北京时间 2027-01-01 00:00 · " + worlds().stream()
			.map(w -> w.getKey() + " " + w.getSpawnLocation().toVector().toBlockVector()).toList()
			+ " · " + (target == 0 ? "待场" : rehearsal ? "预演中" : "庆典中");
	}

	String preview(Player player) {
		long now = System.currentTimeMillis();
		if (target != 0 || !FestivalClock.canRehearse(now)) return "庆典进行中或即将开始，请抬头向北看。";
		if (now < nextPreview) return "下一场还需 " + ((nextPreview - now + 999) / 1000) + " 秒。";
		if (player != null && !near(player)) return "请先到主城、主世界出生点或星际巨构观景台附近。";
		rehearsal = true;
		target = now + 10_000;
		nextPreview = now + 120_000;
		return "三地预演将在 10 秒后开始，朝北方天空看。";
	}

	private boolean near(Player p) {
		return worlds().contains(p.getWorld()) && p.getLocation().distanceSquared(p.getWorld().getSpawnLocation()) < 64 * 64;
	}

	void tick() {
		long now = System.currentTimeMillis();
		if (FestivalClock.live(now) && target != FestivalClock.MIDNIGHT) {
			if (target != 0) stop();
			target = FestivalClock.MIDNIGHT;
		}
		if (target == 0) return;
		long elapsed = now - target;
		if (elapsed >= FestivalClock.END) {
			stop();
			return;
		}
		if (elapsed >= -12_000 && stages.isEmpty()) prepare();
		int second = (int) Math.floorDiv(elapsed, 1000);
		if (second != lastSecond) {
			lastSecond = second;
			announce(second);
		}
		int beat = FestivalClock.beat(elapsed);
		if (beat < 0 || beat <= lastBeat) return;
		lastBeat = beat;
		var shots = FireworkScore.shots(beat);
		for (Location origin : stages.values()) {
			for (var shot : shots) FireworkScore.launch(origin, shot);
			FireworkScore.year(origin, beat);
		}
	}

	private void prepare() {
		Bukkit.getServer().allowPausing(plugin, false);
		for (World world : worlds()) {
			Location point = world.getSpawnLocation();
			stages.put(world, point);
			bursts.put(world.getKey().toString(), 0);
			for (int x = (point.getBlockX() - 22) >> 4; x <= (point.getBlockX() + 22) >> 4; x++) {
				for (int z = (point.getBlockZ() - 26) >> 4; z <= (point.getBlockZ() + 4) >> 4; z++)
					world.addPluginChunkTicket(x, z, plugin);
			}
		}
		plugin.getLogger().info("烟花就绪 · " + status());
		if (stages.size() != 3) plugin.getLogger().warning("烟花场地未全部加载");
	}

	private void announce(int second) {
		String prefix = rehearsal ? "预演 · " : "";
		if (second < 0) {
			bar.name(Component.text(prefix + "岁华灯市  ✦  距开演 %02d:%02d".formatted(-second / 60, -second % 60), GOLD));
			bar.progress(Math.min(1f, -second / 600f));
		}
		for (Player p : Bukkit.getOnlinePlayers()) {
			if (rehearsal && !near(p)) {
				p.hideBossBar(bar);
				continue;
			}
			if (second < 0) {
				p.showBossBar(bar);
				if (second == -600 || second == -60 || second == -10) plugin.invite(p);
				if (second >= -10) {
					p.showTitle(Title.title(Component.text(-second, GOLD), Component.text(prefix + "向北抬头看", YELLOW),
						Title.Times.times(Duration.ZERO, Duration.ofMillis(750), Duration.ofMillis(200))));
					p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BELL, .7f, second == -1 ? 1.5f : 1);
				}
			} else {
				p.hideBossBar(bar);
				if (second == 0) {
					if (near(p)) plugin.experience(p, "fireworks");
					p.showTitle(Title.title(Component.text(prefix + "2027", GOLD), Component.text("新年快乐 · 万事胜意", RED)));
				}
				if (second == 29 && near(p)) p.sendActionBar(Component.text("朝北仰望  ·  金色的年份即将亮起", GOLD));
			}
		}
	}

	@EventHandler
	public void protect(EntityDamageByEntityEvent event) {
		if (event.getDamager().getScoreboardTags().contains(FireworkScore.TAG)) event.setCancelled(true);
	}

	@EventHandler(ignoreCancelled = true)
	public void fired(FireworkExplodeEvent event) {
		if (event.getEntity().getScoreboardTags().contains(FireworkScore.TAG))
			bursts.merge(event.getEntity().getWorld().getKey().toString(), 1, Integer::sum);
	}

	void stop() {
		for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
		for (World w : stages.keySet()) w.removePluginChunkTickets(plugin);
		Bukkit.getServer().allowPausing(plugin, true);
		if (target != 0) plugin.getLogger().info((rehearsal ? "烟花预演" : "跨年烟花") + "结束 · 实际绽放 " + bursts);
		stages.clear();
		bursts.clear();
		target = 0;
		rehearsal = false;
		lastBeat = lastSecond = Integer.MIN_VALUE;
	}
}
