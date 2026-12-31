package com.xiyuan.plugmc.bulletin;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.nio.file.*;
import java.util.*;

import static com.xiyuan.plugmc.bulletin.Board.*;
import static com.xiyuan.plugmc.bulletin.Bulletin.link;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Readers {
	final YamlConfiguration data = new YamlConfiguration();
	private final Path file;
	private final Board board;
	private boolean dirty;

	Readers(Path path, Board board) throws Exception {
		this.file = path;
		this.board = board;
		if (Files.exists(path)) data.load(path.toFile());
	}

	void save() throws java.io.IOException {
		if (dirty) {
			Board.save(data, file);
			dirty = false;
		}
	}

	void set(String path, Object value) {
		if (Objects.equals(data.get(path), value)) return;
		data.set(path, value);
		dirty = true;
	}

	boolean muted(UUID id) { return data.getBoolean("settings." + id + ".mute"); }
	void toggle(UUID id) { set("settings." + id + ".mute", !muted(id)); }
	boolean unread(Post p, UUID id) { return !data.getBoolean("read." + p.key() + "." + id); }
	void seen(Post p, UUID id) { set("audience." + p.key() + "." + id, true); }
	void read(Post p, UUID id) {
		seen(p, id);
		set("read." + p.key() + "." + id, true);
	}

	String stats(Post p) {
		int readers = keys(data, "read." + p.key()).size();
		int players = keys(data, "audience." + p.key()).size();
		return "已读 " + readers + " / " + players + " 人 · " + (players == 0 ? "暂无访问" : Math.round(100.0 * readers / players) + "%");
	}

	void participate(UUID player, String id, String guide) {
		set("activity." + id + "." + player + "." + guide, System.currentTimeMillis());
	}

	int participants(Post post) {
		Set<UUID> ids = new HashSet<>();
		for (String key : keys(data, "activity." + post.id())) ids.add(UUID.fromString(key));
		if (post.linked()) ids.addAll(FestivalLink.players());
		return ids.size();
	}

	String progress(Post post, Player p, String guide, Map<String,String> fields) {
		if (fields.containsKey(guide)) return fields.get(guide);
		String path = "activity." + post.id() + "." + p.getUniqueId();
		if ("progress".equals(guide)) return "已参与 " + keys(data, path).size() + " 项";
		long last = data.getLong(path + "." + guide);
		return last == 0 ? "暂无参与记录" : "已参与 · " + time(last);
	}

	static String stage(Post post, long now, int before, int ending) {
		String state = post.state(now);
		if (post.event() && SOON.equals(state) && before > 0 && post.start() - now <= before * 60000L) return "before";
		if (post.event() && LIVE.equals(state) && ending > 0 && post.end() - now <= ending * 60000L) return "ending";
		return "new";
	}

	void later(UUID id) {
		set("settings." + id + ".later", System.currentTimeMillis() + 3_600_000L);
		set("sent." + id, null);
	}

	void party(Player p, Post post, String key, long now) {
		UUID id = p.getUniqueId();
		if (!board.data.getBoolean("reminders",true) || !post.c().getBoolean("remind",true)
			|| muted(id) || data.getLong("settings." + id + ".later") > now) return;
		var pair = post.c().getStringList("schedule." + key);
		String path = "party." + id + "." + key + "." + parse(pair.getFirst());
		if (data.getBoolean(path)) return;
		var route = board.route("arcade-home");
		if (route == null || !route.available()) return;
		set(path,true);
		Component message = Component.text("老友游戏局 · " + pair.get(1), GOLD);
		if (key.equals("start") || key.equals("meet"))
			message = message.append(Component.text(" [组局]", GREEN)
				.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/arcade")));
		if ((key.equals("return") || key.equals("finish")) && org.bukkit.Bukkit.getPluginManager().isPluginEnabled("ceremony"))
			message = message.append(Component.text(" [典礼会场]", GREEN)
				.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/ceremony guest")));
		p.sendMessage(message.append(Component.text(" [安全回城]", AQUA)
			.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/arcade hub"))));
	}

	void remind(Player player, long now) {
		UUID id = player.getUniqueId();
		var candidates = new ArrayList<Post>();
		boolean muted = muted(id);
		boolean later = data.getLong("settings." + id + ".later") > now;
		String prefix = "sent." + id + ".";
		int updates = 0;
		for (Post post : board.visible(now)) {
			if (!post.published() || ENDED.equals(post.state(now))) continue;
			seen(post, id);
			boolean unread = unread(post, id);
			if (!post.event() && unread) updates++;
			if (!board.data.getBoolean("reminders", true) || !post.c().getBoolean("remind", true)
				|| muted && !post.important() || later) continue;
			String phase = stage(post, now, board.data.getInt("before-minutes"), board.data.getInt("ending-minutes"));
			if ("new".equals(phase) && !unread) continue;
			if (data.getBoolean(prefix + post.key() + "." + phase)) continue;
			set(prefix + post.key() + "." + phase, true);
			set(prefix + post.key() + ".new", true);
			candidates.add(post);
		}
		if (candidates.isEmpty()) return;
		var main = candidates.stream().filter(Post::important).findFirst().orElse(candidates.getFirst());
		Component message = Component.text("◆ 服务器活动公告", GOLD);
		for (var post : candidates) {
			if (post.important()) message = message.append(Component.newline())
				.append(link("重要 · " + post.title(), "view " + post.id(), RED));
		}
		if (!main.important() || main.event()) message = message.append(Component.newline())
			.append(Component.text(main.title() + (main.event() ? " · " + main.clock(now) : ""), YELLOW));
		message = message.append(Component.newline()).append(Component.text(main.summary(), WHITE));
		if (updates > 0) message = message.append(Component.text("  未读更新 " + updates + " 条", AQUA));
		var topic = candidates.stream().filter(Post::event).findFirst();
		player.sendMessage(message.append(Component.newline())
			.append(link("查看活动", topic.map(p -> "view " + p.id()).orElse("current"), GOLD))
			.append(link("查看更新", "updates", AQUA)).append(link("稍后再看", "later", GRAY)));
	}
}
