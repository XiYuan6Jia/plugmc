package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.FinanceItem;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** state.yml 的读写。所有错误在这里转成带中文说明的 IllegalStateException。 */
final class NewsStore {
	private static final int SCHEMA = 1;
	private final java.util.logging.Logger logger;
	private final Path file;

	NewsStore(NewsPlugin plugin) {
		this(plugin.getDataFolder().toPath().resolve("state.yml"), plugin.getLogger());
	}

	NewsStore(Path file, java.util.logging.Logger logger) {
		this.file = file;
		this.logger = logger;
	}

	Path path() {
		return file;
	}

	NewsLedger load(ZoneId zone) {
		if (!Files.isRegularFile(file)) {
			return NewsLedger.create(System.currentTimeMillis(), zone);
		}
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.load(file.toFile());
			if (yaml.getInt("schema", 0) != SCHEMA) {
				throw new IllegalStateException("未知的数据版本：" + yaml.getInt("schema", 0));
			}
			return restore(yaml);
		} catch (IOException | InvalidConfigurationException | RuntimeException exception) {
			logger.severe("读取 state.yml 失败：" + exception.getMessage());
			throw new IllegalStateException("news 的 state.yml 无法读取，为了避免覆盖旧数据已停止加载，请检查该文件", exception);
		}
	}

	private static NewsLedger restore(YamlConfiguration yaml) {
		long trackedSince = yaml.getLong("tracked-since");
		String weekKey = yaml.getString("current-week", "");
		Map<String, Long> minerals = counts(yaml.getConfigurationSection("counts.minerals"));
		Map<String, Long> crops = counts(yaml.getConfigurationSection("counts.crops"));
		List<NewsIssue> published = new ArrayList<>();
		for (Map<?, ?> row : yaml.getMapList("published")) {
			String key = string(row.get("week"));
			long publishedAt = number(row.get("published-at"));
			long coveredFrom = number(row.get("covered-from"));
			boolean complete = Boolean.TRUE.equals(row.get("complete"));
			Map<String, Long> savedMinerals = countMap(row.get("minerals"));
			Map<String, Long> savedCrops = countMap(row.get("crops"));
			var week = com.xiyuan.plugmc.news.api.NewsWeek.fromKey(key);
			published.add(new NewsIssue(week, publishedAt, coveredFrom, complete, List.of(
				NewsLedger.section(NewsLedger.MINERALS, "矿物开采", "块", "统计玩家挖掉的矿石方块数量。", savedMinerals),
				NewsLedger.section(NewsLedger.CROPS, "农作物产量", "个", "统计玩家收获的农作物产物数量。", savedCrops)
			), financeRows(row.get("finance"))));
		}
		return NewsLedger.restore(trackedSince, weekKey, minerals, crops, published);
	}

	/** 持久化的财经新闻快照；格式不合法/旧数据的条目直接跳过，不影响周报加载。 */
	private static List<FinanceItem> financeRows(Object raw) {
		if (!(raw instanceof List<?> list) || list.isEmpty()) {
			return List.of();
		}
		List<FinanceItem> items = new ArrayList<>();
		for (Object element : list) {
			if (!(element instanceof Map<?, ?> map)) {
				continue;
			}
			Object title = map.get("title");
			if (title == null || String.valueOf(title).isBlank()) {
				continue;
			}
			List<String> paragraphs = new ArrayList<>();
			if (map.get("paragraphs") instanceof List<?> lines) {
				for (Object line : lines) {
					if (line != null) {
						paragraphs.add(String.valueOf(line));
					}
				}
			}
			items.add(new FinanceItem(
				String.valueOf(map.get("id") == null ? "finance:" + items.size() : map.get("id")),
				String.valueOf(map.get("category") == null ? FinanceItem.NEUTRAL : map.get("category")),
				map.get("code") == null ? "" : String.valueOf(map.get("code")),
				String.valueOf(title),
				map.get("icon") == null ? "PAPER" : String.valueOf(map.get("icon")),
				paragraphs,
				map.get("tone") == null ? FinanceItem.NEUTRAL : String.valueOf(map.get("tone"))
			));
		}
		return List.copyOf(items);
	}

	void save(NewsLedger ledger) {
		try {
			Files.createDirectories(file.getParent());
			YamlConfiguration yaml = new YamlConfiguration();
			yaml.set("schema", SCHEMA);
			yaml.set("tracked-since", ledger.trackedSince());
			yaml.set("current-week", ledger.currentWeek().key());
			writeCounts(yaml, "counts.minerals", ledger.currentMinerals());
			writeCounts(yaml, "counts.crops", ledger.currentCrops());
			List<Map<String, Object>> rows = new ArrayList<>();
			for (NewsIssue issue : ledger.publishedIssues()) {
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("week", issue.week().key());
				row.put("published-at", issue.publishedAt());
				row.put("covered-from", issue.coveredFrom());
				row.put("complete", issue.complete());
				row.put("minerals", sectionCounts(issue, NewsLedger.MINERALS));
				row.put("crops", sectionCounts(issue, NewsLedger.CROPS));
				row.put("finance", financeMaps(issue.finance()));
				rows.add(row);
			}
			yaml.set("published", rows);
			Path temp = file.resolveSibling("state.yml.tmp");
			yaml.save(temp.toFile());
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException exception) {
			logger.severe("保存 state.yml 失败：" + exception.getMessage());
		}
	}

	private static Map<String, Long> sectionCounts(NewsIssue issue, String sectionId) {
		Map<String, Long> counts = new LinkedHashMap<>();
		issue.section(sectionId).ifPresent(section -> {
			for (var stat : section.stats()) {
				counts.put(stat.key(), stat.amount());
			}
		});
		return counts;
	}

	private static List<Map<String, Object>> financeMaps(List<FinanceItem> finance) {
		List<Map<String, Object>> result = new ArrayList<>();
		for (FinanceItem item : finance) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", item.id());
			row.put("category", item.category());
			row.put("code", item.code());
			row.put("title", item.title());
			row.put("icon", item.icon());
			row.put("tone", item.tone());
			row.put("paragraphs", item.paragraphs());
			result.add(row);
		}
		return result;
	}

	private static void writeCounts(YamlConfiguration yaml, String path, Map<String, Long> counts) {
		for (Map.Entry<String, Long> entry : counts.entrySet()) {
			yaml.set(path + "." + entry.getKey(), entry.getValue());
		}
	}

	private static Map<String, Long> counts(ConfigurationSection section) {
		Map<String, Long> result = new LinkedHashMap<>();
		if (section == null) {
			return result;
		}
		for (String key : section.getKeys(false)) {
			long amount = section.getLong(key, 0L);
			if (amount > 0) {
				result.put(key, amount);
			}
		}
		return result;
	}

	private static Map<String, Long> countMap(Object value) {
		Map<String, Long> result = new LinkedHashMap<>();
		if (value instanceof Map<?, ?> map) {
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				long amount = number(entry.getValue());
				if (amount > 0) {
					result.put(String.valueOf(entry.getKey()), amount);
				}
			}
		}
		return result;
	}

	private static String string(Object value) {
		if (value == null) {
			throw new IllegalArgumentException("state.yml 的已发布周报缺少 week");
		}
		return String.valueOf(value);
	}

	private static long number(Object value) {
		if (value instanceof Number number) {
			return number.longValue();
		}
		return 0L;
	}
}
