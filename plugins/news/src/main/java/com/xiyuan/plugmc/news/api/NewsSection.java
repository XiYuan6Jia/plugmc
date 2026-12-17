package com.xiyuan.plugmc.news.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 新闻里的一类统计（例如矿物开采、农作物产量）。 */
public record NewsSection(String id, String title, String unit, String description, List<NewsStat> stats) {
	public NewsSection {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(unit, "unit");
		Objects.requireNonNull(description, "description");
		stats = List.copyOf(stats);
	}

	/** 本节所有条目数量之和。 */
	public long total() {
		long sum = 0;
		for (NewsStat stat : stats) {
			sum = Math.addExact(sum, stat.amount());
		}
		return sum;
	}

	public Optional<NewsStat> stat(String key) {
		return stats.stream().filter(stat -> stat.key().equals(key)).findFirst();
	}
}
