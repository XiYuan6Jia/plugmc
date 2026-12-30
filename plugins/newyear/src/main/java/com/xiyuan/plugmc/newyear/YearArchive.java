package com.xiyuan.plugmc.newyear;

import com.google.gson.Gson;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

final class YearArchive implements Listener {
	private final NewYearPlugin plugin;
	private final Map<UUID, YearRecord> records = new HashMap<>();
	private final Path file;
	private final Gson json = new Gson();
	private boolean closed;
	private boolean dirty;
	private long nextCheckpoint;

	YearArchive(NewYearPlugin plugin) {
		this.plugin = plugin;
		file = plugin.getDataFolder().toPath().resolve("year-2026.json");
		closed = System.currentTimeMillis() >= FestivalClock.MIDNIGHT;
		if (Files.exists(file)) {
			try {
				var old = json.fromJson(Files.readString(file), Entry[].class);
				for (Entry entry : old) records.put(entry.id, entry.record);
			} catch (IOException | RuntimeException ex) {
				throw new IllegalStateException("年报存档读取失败，保留原文件", ex);
			}
		}
		if (!closed) {
			for (OfflinePlayer player : Bukkit.getOfflinePlayers()) remember(player);
			save();
		}
	}

	private record Entry(UUID id, YearRecord record) {}

	private void remember(OfflinePlayer player) {
		try {
			records.put(player.getUniqueId(), YearRecord.capture(player));
			dirty = true;
		} catch (RuntimeException ex) {
			plugin.getLogger().log(Level.WARNING, "跳过无法读取的年报记录", ex);
		}
	}

	private void save() {
		if (!dirty) return;
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling("year-2026.tmp");
			Files.writeString(tmp, json.toJson(records.entrySet().stream()
				.map(e -> new Entry(e.getKey(), e.getValue())).toList()));
			Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			dirty = false;
		} catch (IOException ex) {
			plugin.getLogger().log(Level.SEVERE, "保存年报快照失败", ex);
		}
	}

	void tick(long now) {
		if (closed || now < nextCheckpoint && now < FestivalClock.MIDNIGHT) return;
		nextCheckpoint = now + 60_000;
		checkpoint();
	}

	void checkpoint() {
		if (!closed) {
			for (Player p : Bukkit.getOnlinePlayers()) remember(p);
			if (System.currentTimeMillis() >= FestivalClock.MIDNIGHT) {
				closed = true;
				plugin.getLogger().info("年报已定格 · " + records.size() + " 份");
			}
		}
		save();
	}

	@EventHandler
	public void quit(PlayerQuitEvent event) {
		if (!closed && System.currentTimeMillis() < FestivalClock.MIDNIGHT) {
			remember(event.getPlayer());
			save();
		}
	}

	YearRecord get(Player p) {
		if (!closed && System.currentTimeMillis() < FestivalClock.MIDNIGHT) remember(p);
		return records.get(p.getUniqueId());
	}

	String summary() {
		return "年报 " + records.size() + " 份 · 有游戏时长 " + records.values().stream().filter(r -> r.ticks() > 0).count()
			+ " 份 · " + (closed ? "已定格" : "预览中") + (dirty ? " · 待保存" : "");
	}

	int checkedPages() {
		int count = 0;
		for (var record : records.values()) {
			var pages = record.pages("Player", !closed);
			YearBooks.book("个人年报", pages);
			count += pages.size();
		}
		return count;
	}
}
