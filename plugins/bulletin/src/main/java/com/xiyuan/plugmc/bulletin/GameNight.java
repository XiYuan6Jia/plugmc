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
		if (b.data.contains(ROOT + "title") && b.data.contains("posts.arcade-launch.title")) {
			if (b.data.contains("posts.arcade-second.title")) {
				if (!b.data.contains("posts.arcade-sounds.title")) b.change(y -> addSounds(y, bundled));
				return;
			}
			b.change(y -> {
				if (y.contains("drafts.arcade-second") || y.contains("posts.arcade-second"))
					throw new IllegalArgumentException("已有同名二期内容");
				for (String key : List.of("builders","gourd_guard","build-solo","build-room","guard-solo","guard-room")) {
					String path="routes."+key;
					if (y.contains(path) && !y.getStringList(path).equals(bundled.getStringList(path)))
						throw new IllegalArgumentException("已有同名入口 "+key);
					y.set(path,bundled.getStringList(path));
				}
				for (String path : List.of(ROOT+"guides.builders",ROOT+"guides.gourd_guard","posts.arcade-second")) {
					if (y.contains(path)) throw new IllegalArgumentException("已有同名指南 "+path);
					bundled.getConfigurationSection(path).getValues(false).forEach((key,value)->{
						if (value instanceof ConfigurationSection section)
							section.getValues(false).forEach((sub,v)->y.set(path+"."+key+"."+sub,v));
						else y.set(path+"."+key,value);
					});
				}
				String rules=y.getString(ROOT+"rules","");
				y.set(ROOT+"rules",rules.replace("北京时间。2～12 人，","北京时间。幸运之柱 2～12 人，极速建造 1～8 人，南瓜保卫战 1～4 人，"));
				y.set(ROOT+"revision",y.getInt(ROOT+"revision",1)+1);
				y.set("posts.arcade-second.published",Board.time(System.currentTimeMillis()));
				if (!y.contains("posts.arcade-sounds.title")) addSounds(y, bundled);
			});
			return;
		}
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

	private static void addSounds(YamlConfiguration y, YamlConfiguration bundled) {
		String update = "posts.arcade-sounds";
		if (y.contains(update) || y.contains("drafts.arcade-sounds"))
			throw new IllegalArgumentException("已有同名音效公告或草稿");
		var src = java.util.Objects.requireNonNull(bundled.getConfigurationSection(update));
		src.getValues(true).forEach((k,v) -> {
			if (!(v instanceof ConfigurationSection)) y.set(update + "." + k, v);
		});
		y.set(update + ".published", Board.time(System.currentTimeMillis()));
		for (String id : List.of("pillars","builders","gourd_guard")) {
			String guide = ROOT + "guides." + id;
			String key = guide + ".sound-tip";
			if (y.contains(guide) && !y.contains(key)) y.set(key, bundled.getString(key));
		}
		y.set(ROOT+"revision", y.getInt(ROOT+"revision",1)+1);
	}

	static void honors(Board board, YamlConfiguration party, YamlConfiguration notice) {
		if (board.data.contains("posts.honors-2026")) {
			String event = "posts.honors-2026.", update = "posts.honors-launch.";
			if (board.data.getBoolean(event+"schedule-adjusted") || board.data.getString(event+"rules","").contains("23:28 合影闭幕")) return;
			board.change(y -> {
				for(String path : List.of(event+"title",event+"rules",update+"sections.活动更新")){
					if(y.contains(path)) y.set(path,notice.getString(path));
				}
				for(String post : List.of(event,update))if(y.contains(post+"title"))
					y.set(post+"revision",y.getInt(post+"revision",1)+1);
				y.set(event+"schedule-adjusted",true);
			});
			return;
		}
		board.change(y -> {
			if (y.contains("drafts.honors-2026") || y.contains("drafts.honors-launch") || y.contains("posts.honors-launch"))
				throw new IllegalArgumentException("典礼公告已有同名内容");
			String now = Board.time(System.currentTimeMillis());
			for (String key : Board.keys(notice, "routes")) {
				String path = "routes." + key;
				if (y.contains(path) && !y.getStringList(path).equals(notice.getStringList(path)))
					throw new IllegalArgumentException("同名入口 " + path);
			}
			notice.getValues(true).forEach((path,value) -> {
				if (!(value instanceof ConfigurationSection)) y.set(path,value);
			});
			for (String id : Board.keys(notice,"posts")) y.set("posts." + id + ".published",now);
			if (y.contains(ROOT + "title")) {
				for (String slot : List.of("late","finish","return")) {
					String path = ROOT+"schedule."+slot;
					y.set(path,party.getStringList(path));
				}
				String path = ROOT+"rules";
				y.set(path,y.getString(path,"").replace("23 点只提醒回城","22 时 45 分提醒回城"));
				y.set(ROOT+"revision",y.getInt(ROOT+"revision",1)+1);
			}
			String old = "posts.arcade-launch.sections.活动更新";
			if (y.contains(old)) y.set(old,y.getString(old).replace("23 点建议一起回岁华城","22 时 45 分打完本局，22 时 50 分入场"));
		});
	}

	/** 主世界出生点入口公告：仅合并启动器菜单更新，保留线上其他公告与草稿。 */
	static void releaseMenuSpawn(Board board, YamlConfiguration notice) {
		releaseMenuUpdate(board, notice, "menu-spawn");
	}

	static void releaseMenuUpdate(Board board, YamlConfiguration notice, String id) {
		String path = "posts." + id;
		if (board.data.contains(path)) {
			if (!java.util.Objects.equals(board.data.getString(path + ".title"), notice.getString("title")))
				throw new IllegalArgumentException("同名公告冲突");
			return;
		}
		board.change(y -> {
			if (y.contains("drafts." + id) || y.contains("posts." + id))
				throw new IllegalArgumentException("已有同名公告或草稿");
			notice.getValues(true).forEach((key, value) -> {
				if (!(value instanceof ConfigurationSection)) y.set(path + "." + key, value);
			});
			y.set(path + ".published", Board.time(System.currentTimeMillis()));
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
