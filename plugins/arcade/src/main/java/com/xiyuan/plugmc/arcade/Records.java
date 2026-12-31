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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;

final class Records {
	record Row(String name, int games, int wins, int streak, int rank, long seconds, String last) {}
	private final Path file;
	private static class Data {
		Map<String,Map<UUID,Map<String,Long>>> details = new HashMap<>();
		 Map<String,Map<UUID,Row>> scores = new HashMap<>(); }
	private Data data = new Data();

	Records(Arcade plugin) {
		file = plugin.getDataFolder().toPath().resolve("statistics.json");
		if (Files.exists(file)) try {
			data = Objects.requireNonNull(Disk.JSON.fromJson(Files.readString(file), Data.class));
		} catch (Exception ex) { throw new IllegalStateException("战绩读取失败，拒绝覆盖", ex); }
	}

	Map<UUID,Row> rows(String game) { return data.scores.getOrDefault(game, Map.of()); }

	Map<String,Long> details(String game, UUID id) {
		return data.details.getOrDefault(game, Map.of()).getOrDefault(id, Map.of());
	}

	void settle(Rooms.Room room) throws IOException {
		String key = room.game.info().id();
		var ranks = Map.copyOf(room.round.result());
		long duration = room.ticks / 20;
		String last = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0).toString().replace('T', ' ');
		Map<UUID,Row> rows = data.scores.computeIfAbsent(key, k -> new HashMap<>());
		List<String> winners = new ArrayList<>();
		for (var entry : ranks.entrySet()) {
			UUID id = entry.getKey();
			String name = Bukkit.getOfflinePlayer(id).getName();
			boolean win = room.round.won(id);
			var stats = data.details.computeIfAbsent(key, k -> new HashMap<>()).computeIfAbsent(id, k -> new HashMap<>());
			room.round.metrics(id).forEach((k,v) -> stats.merge(k, v, (a,b) ->
				k.startsWith("max.") ? Math.max(a,b) : k.startsWith("min.") ? Math.min(a,b) : a+b));
			if (win) winners.add(name);
			var old = rows.getOrDefault(id, new Row(name, 0, 0, 0, 0, 0, ""));
			rows.put(id, new Row(name, old.games + 1, old.wins + (win ? 1 : 0), room.round.practice() ? old.streak : win ? old.streak + 1 : 0,
				entry.getValue(), old.seconds + duration, last));
		}
		Disk.write(file, Disk.JSON.toJson(data));
		for (var rank : ranks.entrySet()) {
			var player = Bukkit.getPlayer(rank.getKey());
			if (player != null) player.sendMessage(Component.text((winners.isEmpty() ? "" : "获胜 " + String.join("、", winners) + " · ") +
				room.round.summary(rank.getKey()) + " · " + duration + " 秒 ", GOLD).append(Arcade.link("查看战绩", "stats")));
		}
		Bukkit.getPluginManager().callEvent(new GameResultEvent(key, room.id, ranks, duration, ranks.keySet().stream().filter(room.round::won).collect(java.util.stream.Collectors.toSet())));
	}
}
