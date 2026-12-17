package com.xiyuan.plugmc.shopkeeper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 店主记忆：按玩家 UUID 持久化（privateMemories / profiles），另有全店公共记忆（shopFacts）。
 * 公共记忆只允许模型从 sharedFacts 输出或系统写入成交统计，不会复制别的玩家的私聊。
 */
final class MemoryStore {
	private final Path file;
	private final Object lock = new Object();
	private Data data = new Data();

	static final class Data {
		int schema = 1;
		LinkedHashMap<String, PlayerMemory> players = new LinkedHashMap<>();
		List<String> sharedFacts = new ArrayList<>();
	}

	static final class PlayerMemory {
		String name = "";
		String lastSeen = "";
		List<String> facts = new ArrayList<>();
		List<Turn> recent = new ArrayList<>();
		List<String> purchaseLog = new ArrayList<>();
	}

	static final class Turn {
		String user = "";
		String assistant = "";
		String at = "";
		public Turn() {
		}
		Turn(String user, String assistant, String at) {
			this.user = user;
			this.assistant = assistant;
			this.at = at;
		}
	}

	MemoryStore(Path file) {
		this.file = file;
	}

	void load() {
		synchronized (lock) {
			if (!Files.isRegularFile(file)) {
				return;
			}
			try {
				String json = Files.readString(file, StandardCharsets.UTF_8);
				Data loaded = Json.MAPPER.fromJson(json, Data.class);
				if (loaded == null) {
					loaded = new Data();
				}
				if (loaded.players == null) {
					loaded.players = new LinkedHashMap<>();
				}
				if (loaded.sharedFacts == null) {
					loaded.sharedFacts = new ArrayList<>();
				}
				for (PlayerMemory player : loaded.players.values()) {
					if (player.facts == null) {
						player.facts = new ArrayList<>();
					}
					if (player.recent == null) {
						player.recent = new ArrayList<>();
					}
					if (player.purchaseLog == null) {
						player.purchaseLog = new ArrayList<>();
					}
				}
				data = loaded;
			} catch (Exception exception) {
				// 坏文件不覆盖；留一个备份方便管理员人工处理。
				try {
					Files.move(file, file.resolveSibling("memory.corrupt-" + System.currentTimeMillis() + ".json"),
						StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {
				}
				data = new Data();
			}
		}
	}

	PlayerMemory forUser(UUID playerId, String currentName) {
		String key = playerId.toString();
		PlayerMemory memory = data.players.get(key);
		if (memory == null) {
			memory = new PlayerMemory();
			memory.name = currentName == null ? "" : currentName;
			data.players.put(key, memory);
		}
		return memory;
	}

	/** 返回深拷贝快照，网络线程读快照时主线程可继续改内存。 */
	PlayerMemory snapshot(UUID playerId, String currentName) {
		synchronized (lock) {
			PlayerMemory source = data.players.get(playerId.toString());
			if (source == null) {
				PlayerMemory empty = new PlayerMemory();
				empty.name = currentName == null ? "" : currentName;
				return empty;
			}
			PlayerMemory copy = new PlayerMemory();
			copy.name = currentName != null && !currentName.isBlank() ? currentName : source.name;
			copy.lastSeen = source.lastSeen;
			copy.facts = new ArrayList<>(source.facts);
			copy.recent = new ArrayList<>();
			for (Turn turn : source.recent) {
				copy.recent.add(new Turn(turn.user, turn.assistant, turn.at));
			}
			copy.purchaseLog = new ArrayList<>(source.purchaseLog);
			return copy;
		}
	}

	List<String> snapshotShared() {
		synchronized (lock) {
			return new ArrayList<>(data.sharedFacts);
		}
	}

	/**
	 * 互通记忆：所有顾客自己的长期 facts 去掉姓名后汇总（用户要求每个用户的记忆要互通）。
	 * 请求者的自己的 facts 不重复放进公共池；不复制聊天原文，只复制模型提炼的长期记忆。
	 */
	List<String> sharedUserFacts(UUID requesterId, int limit) {
		synchronized (lock) {
			List<String> out = new ArrayList<>();
			String self = requesterId == null ? "" : requesterId.toString();
			for (Map.Entry<String, PlayerMemory> entry : data.players.entrySet()) {
				if (entry.getKey().equals(self)) {
					continue;
				}
				for (String fact : entry.getValue().facts) {
					String cleaned = Brain.sanitizeMemory(fact, 160);
					if (!cleaned.isBlank() && !out.contains(cleaned)) {
						out.add(cleaned);
					}
					if (out.size() >= Math.max(0, limit)) {
						return out;
					}
				}
			}
			return out;
		}
	}

	int userCount() {
		synchronized (lock) {
			return data.players.size();
		}
	}

	String getName(UUID id) {
		synchronized (lock) {
			PlayerMemory memory = data.players.get(id.toString());
			return memory == null ? "" : memory.name;
		}
	}

	/** 主线程：记录本轮对话、模型给该用户的记忆、近期成交，按上限裁剪并落盘。 */
	void recordTurn(UUID playerId, String playerName, String userText, String reply, List<String> newFacts,
		String at, int conversationTurns, int perUserFactLimit, int globalFactLimit, List<String> newSharedFacts) {
		synchronized (lock) {
			PlayerMemory memory = forUser(playerId, playerName);
			memory.name = playerName == null ? memory.name : playerName;
			memory.lastSeen = at;
			memory.recent.add(new Turn(LlmClient.truncate(userText, 240), LlmClient.truncate(reply, 320), at));
			trim(memory.recent, Math.max(0, conversationTurns) * 2);
			for (String fact : newFacts) {
				String safe = Brain.sanitizeMemory(fact, 160);
				if (!safe.isBlank() && !memory.facts.contains(safe)) {
					memory.facts.add(safe);
				}
			}
			trim(memory.facts, Math.max(0, perUserFactLimit));
			for (String fact : newSharedFacts) {
				String safe = Brain.sanitizeMemory(fact, 160);
				if (!safe.isBlank() && !data.sharedFacts.contains(safe)) {
					data.sharedFacts.add(safe);
				}
			}
			trim(data.sharedFacts, Math.max(0, globalFactLimit));
			saveLocked();
		}
	}

	void addPurchase(UUID playerId, String playerName, String line, String at) {
		synchronized (lock) {
			PlayerMemory memory = forUser(playerId, playerName);
			memory.name = playerName == null ? memory.name : playerName;
			memory.lastSeen = at;
			memory.purchaseLog.add(LlmClient.truncate(line, 160));
			trim(memory.purchaseLog, 8);
			saveLocked();
		}
	}

	/** 成交后记一条供下次讨价还价参考的长期记忆（按商品类别，不加敏感信息）。 */
	void recordPurchaseNote(UUID playerId, String playerName, String note) {
		synchronized (lock) {
			PlayerMemory memory = forUser(playerId, playerName);
			memory.name = playerName == null ? memory.name : playerName;
			String safe = Brain.sanitizeMemory(note, 80);
			if (!safe.isBlank() && !memory.facts.contains(safe)) {
				memory.facts.add(safe);
			}
			while (memory.facts.size() > 20) {
				memory.facts.remove(0);
			}
			saveLocked();
		}
	}

	void forget(UUID playerId) {
		synchronized (lock) {
			data.players.remove(playerId.toString());
			saveLocked();
		}
	}

	/** 按 UUID 或最近使用的玩家名查找（用于管理员 /sk memory、/sk forget）；找不到返回 null。 */
	UUID findPlayerId(String query) {
		if (query == null || query.isBlank()) {
			return null;
		}
		String q = query.strip();
		try {
			return UUID.fromString(q);
		} catch (IllegalArgumentException ignored) {
			// fall through to name lookup
		}
		synchronized (lock) {
			for (Map.Entry<String, PlayerMemory> entry : data.players.entrySet()) {
				if (entry.getValue().name != null && entry.getValue().name.equalsIgnoreCase(q)) {
					try {
						return UUID.fromString(entry.getKey());
					} catch (IllegalArgumentException ignored) {
						return null;
					}
				}
			}
		}
		return null;
	}

	void clearShared() {
		synchronized (lock) {
			data.sharedFacts.clear();
			saveLocked();
		}
	}

	/** /npc clear：清空最近对话原文，保留长期 facts/purchaseLog/公共记忆。 */
	void clearRecentAll() {
		synchronized (lock) {
			for (PlayerMemory memory : data.players.values()) {
				memory.recent.clear();
			}
			saveLocked();
		}
	}

	private static <T> void trim(List<T> list, int max) {
		while (list.size() > Math.max(0, max)) {
			list.remove(0);
		}
	}

	private void saveLocked() {
		try {
			Path parent = file.toAbsolutePath().getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(temp, Json.MAPPER.toJson(data),
				StandardCharsets.UTF_8);
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException ignored) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException ignored) {
			// 调用方日志在 Plugin 侧；这里不抛异常以免聊天请求被 IO 失败打断。
		}
	}
}
