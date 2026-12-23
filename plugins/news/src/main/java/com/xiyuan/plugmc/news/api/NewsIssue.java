package com.xiyuan.plugmc.news.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 一期新闻的快照。{@code publishedAt == 0} 表示这是当前周的实时预览，尚未发布。
 * {@code coveredFrom} 是这一期真正开始采集数据的时刻；若晚于本周开始，{@code complete} 为 false。
 * {@code finance} 是这一期的财经新闻（由交易所真实行情/经营/分红数据自动生成）；旧数据或数据源不可用时为空列表。
 */
public record NewsIssue(NewsWeek week, long publishedAt, long coveredFrom, boolean complete, List<NewsSection> sections,
		List<FinanceItem> finance) {
	public NewsIssue {
		Objects.requireNonNull(week, "week");
		Objects.requireNonNull(sections, "sections");
		sections = List.copyOf(sections);
		finance = finance == null ? List.of() : List.copyOf(finance);
	}

	/** 兼容旧调用：不带财经新闻的周报。 */
	public NewsIssue(NewsWeek week, long publishedAt, long coveredFrom, boolean complete, List<NewsSection> sections) {
		this(week, publishedAt, coveredFrom, complete, sections, List.of());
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

	/** 返回一份附带了指定财经新闻的快照，其余字段不变。 */
	public NewsIssue withFinance(List<FinanceItem> finance) {
		return new NewsIssue(week, publishedAt, coveredFrom, complete, sections, finance);
	}
}
