package com.xiyuan.plugmc.stocks;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.xiyuan.plugmc.stocks.core.MarketState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** state.json 的读写：临时文件 + 原子替换，写前保留最近备份。 */
final class StockStore {
	private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
	private static final int BACKUPS = 14;
	private static final DateTimeFormatter BACKUP_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

	private final Path file;
	private final Path backupDir;
	private final java.util.logging.Logger logger;

	StockStore(Path dataFolder, java.util.logging.Logger logger) {
		this.file = dataFolder.resolve("state.json");
		this.backupDir = dataFolder.resolve("backup");
		this.logger = logger;
	}

	Path file() {
		return file;
	}

	/** 读取状态；不存在返回全新状态。损坏时抛异常拒绝启动，避免覆盖旧数据。 */
	MarketState load() {
		if (!Files.isRegularFile(file)) {
			return new MarketState();
		}
		try {
			String json = Files.readString(file, StandardCharsets.UTF_8);
			MarketState state = GSON.fromJson(json, MarketState.class);
			if (state == null) {
				throw new IllegalStateException("state.json 为空");
			}
			if (state.schema != MarketState.SCHEMA) {
				throw new IllegalStateException("未知的数据版本：" + state.schema);
			}
			if (state.companies == null) state.companies = new java.util.LinkedHashMap<>();
			if (state.players == null) state.players = new java.util.LinkedHashMap<>();
			if (state.feed == null) state.feed = new java.util.ArrayList<>();
			if (state.newsMinerals == null) state.newsMinerals = new java.util.LinkedHashMap<>();
			if (state.newsCrops == null) state.newsCrops = new java.util.LinkedHashMap<>();
			for (var company : state.companies.values()) {
				if (company.klines == null) company.klines = new java.util.LinkedHashMap<>();
				if (company.recentTrades == null) company.recentTrades = new java.util.ArrayList<>();
				if (company.lastCycleDistributed == null) company.lastCycleDistributed = new java.util.LinkedHashMap<>();
			}
			return state;
		} catch (IOException | RuntimeException exception) {
			logger.severe("读取 state.json 失败：" + exception.getMessage());
			throw new IllegalStateException("stocks 的 state.json 无法读取，为避免覆盖旧数据已停止加载，请检查该文件", exception);
		}
	}

	void save(MarketState state) {
		state.lastSavedAt = System.currentTimeMillis();
		try {
			Files.createDirectories(file.getParent());
			if (Files.isRegularFile(file)) {
				Files.createDirectories(backupDir);
				String stamp = LocalDateTime.now().format(BACKUP_STAMP);
				Files.copy(file, backupDir.resolve("state-" + stamp + ".json"), StandardCopyOption.REPLACE_EXISTING);
				pruneBackups();
			}
			Path temp = file.resolveSibling("state.json.tmp");
			Files.writeString(temp, GSON.toJson(state), StandardCharsets.UTF_8);
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException exception) {
			logger.severe("保存 state.json 失败：" + exception.getMessage());
			throw new IllegalStateException("无法保存交易所状态", exception);
		}
	}

	private void pruneBackups() {
		try (var stream = Files.list(backupDir)) {
			var files = stream.filter(p -> p.getFileName().toString().startsWith("state-") && p.getFileName().toString().endsWith(".json"))
				.sorted(java.util.Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
				.toList();
			for (int i = BACKUPS; i < files.size(); i++) {
				Files.deleteIfExists(files.get(i));
			}
		} catch (IOException ignored) {
		}
	}
}
