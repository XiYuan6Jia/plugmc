package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsStat;
import com.xiyuan.plugmc.news.api.NewsWeek;
import com.xiyuan.plugmc.news.api.FinanceItem;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 周报的纯数据逻辑（不依赖 Bukkit）：维护本周实时计数与已发布的周报快照。
 * 所有时间以 epoch 毫秒传入，周界按传入的时区计算。
 */
final class NewsLedger {
	static final String MINERALS = "minerals";
	static final String CROPS = "crops";

	private long trackedSince;
	private NewsWeek currentWeek;
	private final Map<String, Long> minerals = new LinkedHashMap<>();
	private final Map<String, Long> crops = new LinkedHashMap<>();
	private final List<NewsIssue> published = new ArrayList<>();

	private NewsLedger(long trackedSince, NewsWeek currentWeek) {
		this.trackedSince = trackedSince;
		this.currentWeek = currentWeek;
	}

	static NewsLedger create(long now, ZoneId zone) {
		return new NewsLedger(now, NewsWeek.current(Instant.ofEpochMilli(now), zone));
	}

	/** 从持久化数据恢复；周已过期时由后续 rollIfDue 结算。 */
	static NewsLedger restore(long trackedSince, String weekKey, Map<String, Long> mineralCounts,
			Map<String, Long> cropCounts, List<NewsIssue> published) {
		NewsWeek week = NewsWeek.fromKey(weekKey);
		NewsLedger ledger = new NewsLedger(trackedSince, week);
		ledger.minerals.putAll(nonNegative(mineralCounts));
		ledger.crops.putAll(nonNegative(cropCounts));
		for (NewsIssue issue : published) {
			if (issue.published() && issue.week().key().compareTo(week.key()) < 0) {
				ledger.published.add(issue);
			}
		}
		ledger.published.sort(Comparator.comparing(issue -> issue.week().key()));
		return ledger;
	}

	private static Map<String, Long> nonNegative(Map<String, Long> source) {
		Map<String, Long> result = new LinkedHashMap<>();
		for (Map.Entry<String, Long> entry : source.entrySet()) {
			if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
				result.put(entry.getKey(), entry.getValue());
			}
		}
		return result;
	}

	long trackedSince() {
		return trackedSince;
	}

	NewsWeek currentWeek() {
		return currentWeek;
	}

	Map<String, Long> currentMinerals() {
		return Collections.unmodifiableMap(minerals);
	}

	Map<String, Long> currentCrops() {
		return Collections.unmodifiableMap(crops);
	}

	List<NewsIssue> publishedIssues() {
		return Collections.unmodifiableList(published);
	}

	void addMineral(String material, long amount) {
		add(minerals, material, amount);
	}

	void addCrop(String material, long amount) {
		add(crops, material, amount);
	}

	private static void add(Map<String, Long> counts, String material, long amount) {
		if (amount <= 0) {
			return;
		}
		try {
			counts.merge(material, amount, Math::addExact);
		} catch (ArithmeticException ignored) {
			counts.put(material, Long.MAX_VALUE);
		}
	}

	/**
	 * 跨过自然周后，把上周数据定格为已发布周报，并为当前周开一份新的空统计。
	 * 若服务器离线跨了整周，缺失的周不会伪造空周报；重新开服的那周从开服时刻起记录，并标记为不完整。
	 * @return 是否发生了结算（调用方需要持久化）
	 */
	boolean rollIfDue(long now, ZoneId zone) {
		return rollIfDue(now, zone, week -> List.of());
	}

	/**
	 * 跨周结算，并让调用方提供的财经数据源为刚结束的一周生成财经新闻快照。
	 * 数据源抛异常或不可用时，只影响财经板块，不阻断矿物/农作物周报的发布。
	 */
	boolean rollIfDue(long now, ZoneId zone, java.util.function.Function<NewsWeek, List<FinanceItem>> finance) {
		NewsWeek due = NewsWeek.current(Instant.ofEpochMilli(now), zone);
		if (!due.startDate().isAfter(currentWeek.startDate())) {
			return false;
		}
		long start = weekStartMillis(currentWeek, zone);
		published.add(buildIssue(
			currentWeek, now, Math.max(start, trackedSince), trackedSince <= start, minerals, crops,
			financeFor(finance, currentWeek)
		));
		published.sort(Comparator.comparing(issue -> issue.week().key()));
		boolean missedWholeWeek = due.startDate().isAfter(currentWeek.next().startDate());
		currentWeek = due;
		if (missedWholeWeek) {
			trackedSince = now;
		}
		minerals.clear();
		crops.clear();
		return true;
	}

	private static long weekStartMillis(NewsWeek week, ZoneId zone) {
		return week.startDate().atStartOfDay(zone).toInstant().toEpochMilli();
	}

	/** 当前周的实时预览；需要时区来计算数据覆盖起点。 */
	NewsIssue preview(ZoneId zone) {
		return preview(zone, week -> List.of());
	}

	/** 当前周的实时预览，附带实时财经新闻（按需生成，不写入快照）。 */
	NewsIssue preview(ZoneId zone, java.util.function.Function<NewsWeek, List<FinanceItem>> finance) {
		long start = weekStartMillis(currentWeek, zone);
		return buildIssue(currentWeek, 0L, Math.max(start, trackedSince),
			trackedSince <= start, minerals, crops, financeFor(finance, currentWeek));
	}

	/** 安全调用财经数据源：空列表表示该周暂无/数据源不可用；绝不让财经数据影响周报本身。 */
	static List<FinanceItem> financeFor(java.util.function.Function<NewsWeek, List<FinanceItem>> finance, NewsWeek week) {
		if (finance == null) {
			return List.of();
		}
		try {
			List<FinanceItem> items = finance.apply(week);
			if (items == null || items.isEmpty()) {
				return List.of();
			}
			List<FinanceItem> clean = new ArrayList<>();
			for (FinanceItem item : items) {
				if (item != null) {
					clean.add(item);
				}
			}
			return List.copyOf(clean);
		} catch (RuntimeException exception) {
			return List.of();
		}
	}

	private static NewsIssue buildIssue(NewsWeek week, long publishedAt, long coveredFrom,
			boolean complete, Map<String, Long> minerals, Map<String, Long> crops, List<FinanceItem> finance) {
		return new NewsIssue(week, publishedAt, coveredFrom, complete,
			List.of(section(MINERALS, "矿物开采", "块", "统计玩家挖掉的矿石方块数量。", minerals),
				section(CROPS, "农作物产量", "个", "统计玩家收获的农作物产物数量。", crops)),
			finance);
	}

	/**
	 * 给已发布但还没有财经快照的周报补上财经新闻（用于启用财经板块前发布的历史周，或数据源比 news 晚启用的情况）。
	 * @return 是否有快照被更新
	 */
	boolean updateFinance(String weekKey, List<FinanceItem> finance) {
		if (weekKey == null || finance == null || finance.isEmpty()) {
			return false;
		}
		for (int index = 0; index < published.size(); index++) {
			NewsIssue issue = published.get(index);
			if (issue.week().key().equals(weekKey)) {
				if (!issue.finance().isEmpty()) {
					return false;
				}
				published.set(index, issue.withFinance(finance));
				return true;
			}
		}
		return false;
	}

	static NewsSection section(String id, String title, String unit, String description, Map<String, Long> counts) {
		List<NewsStat> stats = new ArrayList<>();
		for (Map.Entry<String, Long> entry : counts.entrySet()) {
			if (entry.getValue() == null || entry.getValue() <= 0) {
				continue;
			}
			String label = label(id, entry.getKey());
			if (label != null) {
				stats.add(new NewsStat(entry.getKey(), label, entry.getValue()));
			}
		}
		stats.sort(Comparator.comparingLong(NewsStat::amount).reversed().thenComparing(NewsStat::label));
		return new NewsSection(id, title, unit, description, stats);
	}

	private static String label(String sectionId, String key) {
		try {
			org.bukkit.Material material = org.bukkit.Material.valueOf(key);
			if (MINERALS.equals(sectionId)) {
				return NewsCatalog.mineralLabel(material);
			}
			return NewsCatalog.cropLabel(material);
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}

	NewsIssue publishedFor(String key) {
		for (NewsIssue issue : published) {
			if (issue.week().key().equals(key)) {
				return issue;
			}
		}
		return null;
	}

	List<NewsIssue> recent(int limit) {
		int amount = Math.max(0, Math.min(limit, published.size()));
		List<NewsIssue> result = new ArrayList<>(amount);
		for (int index = published.size() - 1; index >= published.size() - amount; index--) {
			result.add(published.get(index));
		}
		return result;
	}
}
