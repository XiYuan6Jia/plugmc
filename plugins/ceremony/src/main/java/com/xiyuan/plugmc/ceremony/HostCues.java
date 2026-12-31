package com.xiyuan.plugmc.ceremony;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.xiyuan.plugmc.ceremony.Registry.Show;

/** Shortcuts live for one visit to a step, independently of saves, votes and reading. */
final class HostCues {
	private record Visit(Show show, int index, String host, String award, String key) {
		boolean matches(Show current, UUID player) {
			return current == show && !current.closed() && current.index == index
				&& host.equals(current.host) && host.equals(player.toString())
				&& award.equals(current.step().award);
		}
	}
	private final Map<UUID, Visit> visits = new HashMap<>();

	String key(UUID player, Show show) {
		if (!player.toString().equals(show.host) || show.closed())
			throw new IllegalStateException("仅当前场次主持人可使用提词");
		Visit v = visits.get(player);
		if (v == null || !v.matches(show, player)) {
			v = new Visit(show, show.index, show.host, show.step().award, UUID.randomUUID().toString().replace("-", ""));
			visits.put(player, v);
		}
		return v.key;
	}

	boolean valid(UUID player, Show show, String key) {
		Visit v = visits.get(player);
		return v != null && v.matches(show, player) && v.key.equals(key);
	}

	void leave(UUID player) { visits.remove(player); }
	void invalidate(Show show) { visits.values().removeIf(v -> v.show == show); }

	static String command(String args) {
		String tail = args.strip();
		return tail.isEmpty() ? "/ceremony" : "/ceremony " + tail;
	}
}
