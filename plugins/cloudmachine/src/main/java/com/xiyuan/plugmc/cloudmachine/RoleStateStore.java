package com.xiyuan.plugmc.cloudmachine;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.xiyuan.plugmc.cloudmachine.world.PlayerRoleService;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 玩家主服角色快照 + 工坊角色快照分开落盘；快照切换先写盘，断线/重启不会丢主服状态。 */
public final class RoleStateStore {
	private final Path file;
	private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private final Type mapType = new TypeToken<LinkedHashMap<UUID, Entry>>() {}.getType();

	public static final class Entry {
		public PlayerRoleService.Snapshot mainSnapshot;
		public PlayerRoleService.Snapshot workshopSnapshot;
		/** 专利档案只读查看期间临时保存的“进入档案前的主服角色”，离开档案时用它恢复，不覆盖工坊快照。 */
		public PlayerRoleService.Snapshot archiveMainSnapshot;
		/** 档案只读角色快照（仅查看用，离开即丢弃）。 */
		public PlayerRoleService.Snapshot archiveSnapshot;
		public Entry() {}
		public Entry(PlayerRoleService.Snapshot mainSnapshot, PlayerRoleService.Snapshot workshopSnapshot) {
			this.mainSnapshot = mainSnapshot; this.workshopSnapshot = workshopSnapshot;
		}
	}

	private Map<UUID, Entry> entries = new LinkedHashMap<>();

	public RoleStateStore(JavaPlugin plugin) { this.file = plugin.getDataFolder().toPath().resolve("roles.json"); }

	public void load() {
		try {
			Files.createDirectories(file.getParent());
			if (!Files.isRegularFile(file)) { entries = new LinkedHashMap<>(); return; }
			Map<UUID, Entry> loaded = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), mapType);
			entries = loaded == null ? new LinkedHashMap<>() : new LinkedHashMap<>(loaded);
		} catch (IOException | RuntimeException e) {
			throw new IllegalStateException("roles.json 读取失败：" + e.getMessage(), e);
		}
	}

	public void save() {
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling("roles.json.tmp");
			Files.writeString(tmp, gson.toJson(entries), StandardCharsets.UTF_8);
			if (Files.isRegularFile(file)) Files.copy(file, file.resolveSibling("roles.json.bak"), StandardCopyOption.REPLACE_EXISTING);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new IllegalStateException("roles.json 保存失败", e);
		}
	}

	public Entry get(UUID player) { return entries.get(player); }
	public void put(UUID player, Entry entry) { entries.put(player, entry); }
	public void remove(UUID player) { entries.remove(player); }
	public Map<UUID, Entry> all() { return entries; }
}
