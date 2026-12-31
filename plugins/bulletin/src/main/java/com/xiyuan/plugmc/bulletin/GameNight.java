package com.xiyuan.plugmc.bulletin;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;

final class GameNight {
	static final String ID = "friends-2027";
	static final String ROOT = "posts." + ID + ".";
	static final List<String> TIMES = List.of("meet", "start", "late", "finish", "return", "countdown", "midnight");
	static final List<String> NOTIFY = TIMES.subList(0, 5);

	static void release(Board b, YamlConfiguration bundled) {
		if (b.data.contains(ROOT + "title") && b.data.contains("posts.arcade-launch.title")) return;
		b.change(y -> {
			for (String id : Board.keys(bundled, "posts")) {
				if (y.contains("posts." + id) || y.contains("drafts." + id))
					throw new IllegalArgumentException("已有同名内容 " + id);
			}
			for (String route : Board.keys(bundled, "routes")) {
				String path = "routes." + route;
				if (y.contains(path) && !y.getStringList(path).equals(bundled.getStringList(path)))
					throw new IllegalArgumentException("同名入口 " + route);
			}
			bundled.getValues(true).forEach((key, value) -> {
				if (!(value instanceof ConfigurationSection)) y.set(key, value);
			});
			for (String id : Board.keys(bundled, "posts"))
				y.set("posts." + id + ".published", Board.time(System.currentTimeMillis()));
		});
	}

	static void validate(ConfigurationSection data) {
		if (!data.contains(ROOT + "schedule")) return;
		long prev = Long.MIN_VALUE;
		for (String id : TIMES) {
			var pair = data.getStringList(ROOT + "schedule." + id);
			if (pair.size() != 2 || pair.get(1).isBlank() || Board.parse(pair.getFirst()) <= prev)
				throw new IllegalArgumentException("请依时间顺序填写聚会日程 " + id);
			prev = Board.parse(pair.getFirst());
		}
	}

	static String plan(ConfigurationSection c) {
		var lines = new StringBuilder("北京时间");
		for (String id : TIMES) {
			var pair = c.getStringList("schedule." + id);
			if (pair.size() == 2) lines.append("\n").append(pair.get(0)).append("  ").append(pair.get(1));
		}
		return lines.toString();
	}

	static String due(Board.Post post, long now) {
		if (post == null || !post.published() || post.publishedAt() > now || !Board.LIVE.equals(post.state(now))
				|| !post.c().getBoolean("party-reminders", true)) return null;
		for (var key : NOTIFY) {
			var entry = post.c().getStringList("schedule." + key);
			if (entry.size() != 2) continue;
			long elapsed = now - Board.parse(entry.getFirst());
			if (elapsed >= 0 && elapsed < 60000) return key;
		}
		return null;
	}

	private GameNight() {}
}
