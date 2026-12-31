package com.xiyuan.plugmc.newyear;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

import static com.xiyuan.plugmc.newyear.FestivalClock.MIDNIGHT;

/** 只认连续运行期间的正式跨点。启动已过零点时永远不从当时在线列表倒推。 */
final class MidnightLedger {
	record Snapshot(int year, long target, long observed, boolean missed, Set<UUID> present) {}
	private final Path path;
	private final Gson json = new Gson();
	private long previous;
	private Snapshot record;
	private boolean saved;

	MidnightLedger(Path path, long started) throws IOException {
		this.path = path;
		previous = started;
		if (Files.exists(path)) {
			var old = json.fromJson(Files.readString(path), Snapshot.class);
			if (old == null || old.year != 2027 || old.target != MIDNIGHT || old.observed < MIDNIGHT
				|| old.present == null || old.missed && !old.present.isEmpty()) throw new IOException("正式零点存档无效");
			record = new Snapshot(old.year, old.target, old.observed, old.missed, Set.copyOf(old.present));
			saved = true;
		} else if (started >= MIDNIGHT) {
			record = new Snapshot(2027, MIDNIGHT, started, true, Set.of());
		}
	}

	boolean observe(long now, Set<UUID> online) {
		if (record != null) return false;
		boolean crossed = previous < MIDNIGHT && now >= MIDNIGHT;
		previous = now;
		if (crossed) record = new Snapshot(2027, MIDNIGHT, now, false, Set.copyOf(online));
		return crossed;
	}

	boolean needsSave() { return !saved && record != null; }
	boolean missed() { return record != null && record.missed; }
	boolean present(UUID id) { return saved && !record.missed && record.present.contains(id); }

	void save() throws IOException {
		if (!needsSave()) return;
		Path temp = path.resolveSibling(path.getFileName() + ".tmp");
		Files.writeString(temp, json.toJson(record));
		try (var ch = FileChannel.open(temp, StandardOpenOption.WRITE)) { ch.force(true); }
		// 同目录，不覆盖任何已存在的正式名单。
		Files.move(temp, path);
		saved = true;
	}

	String status() {
		if (record == null) return "守岁记录 · 等待正式跨点";
		return "守岁记录 · " + (saved ? "" : "待写入 · ")
			+ (record.missed ? "启动时已过零点，未采集名单" : "正式跨点 " + record.present.size() + " 人")
			+ " · " + FestivalSettings.time(record.observed);
	}
}
