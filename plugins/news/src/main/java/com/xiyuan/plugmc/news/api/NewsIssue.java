package com.xiyuan.plugmc.news.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 一期新闻的快照。{@code publishedAt == 0} 表示这是当前周的实时预览，尚未发布。
 * {@code coveredFrom} 是这一期真正开始采集数据的时刻；若晚于本周开始，{@code complete} 为 false。
 */
public record NewsIssue(NewsWeek week, long publishedAt, long coveredFrom, boolean complete, List<NewsSection> sections) {
	public NewsIssue {
		Objects.requireNonNull(week, "week");
		Objects.requireNonNull(sections, "sections");
		sections = List.copyOf(sections);
	}

	public boolean published() {
		return publishedAt > 0;
	}

	public Optional<NewsSection> section(String id) {
		return sections.stream().filter(section -> section.id().equals(id)).findFirst();
	}

	public long total(String sectionId) {
		return section(sectionId).map(NewsSection::total).orElse(0L);
	}
}
