package com.xiyuan.plugmc.cloudmachine;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonIOException;
import com.google.gson.JsonSyntaxException;
import com.xiyuan.plugmc.cloudmachine.model.PluginState;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;

/** state.json 持久化：临时文件写完再原子替换，并保留上一版 .bak。 */
public final class CloudStore {
	private final JavaPlugin plugin;
	private final Path dir;
	private final Path file;
	private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public CloudStore(JavaPlugin plugin) {
		this.plugin = plugin;
		this.dir = plugin.getDataFolder().toPath();
		this.file = dir.resolve("state.json");
	}

	public Path dataDir() { return dir; }
	public Path file() { return file; }

	public PluginState load() {
		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			throw new IllegalStateException("无法创建插件数据目录 " + dir, e);
		}
		if (!Files.isRegularFile(file)) return new PluginState();
		try {
			String json = Files.readString(file, StandardCharsets.UTF_8);
			PluginState state = gson.fromJson(json, PluginState.class);
			if (state == null) throw new IllegalStateException("state.json 为空");
			if (state.workshops == null) state.workshops = new java.util.LinkedHashMap<>();
			if (state.patents == null) state.patents = new java.util.LinkedHashMap<>();
			if (state.calls == null) state.calls = new java.util.LinkedHashMap<>();
			if (state.pendingDeletes == null) state.pendingDeletes = new java.util.ArrayList<>();
			return state;
		} catch (IOException | JsonSyntaxException | JsonIOException | IllegalStateException e) {
			Path broken = dir.resolve("state.corrupt.json");
			try {
				Files.copy(file, broken, StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException ignored) { }
			throw new IllegalStateException("state.json 读取失败，已保留损坏副本 " + broken, e);
		}
	}

	public void save(PluginState state) {
		try {
			Files.createDirectories(dir);
			String json = gson.toJson(state);
			Path tmp = dir.resolve("state.json.tmp");
			Files.writeString(tmp, json, StandardCharsets.UTF_8);
			if (Files.isRegularFile(file)) {
				Files.copy(file, dir.resolve("state.json.bak"), StandardCopyOption.REPLACE_EXISTING);
			}
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new IllegalStateException("保存 state.json 失败", e);
		}
	}
}
