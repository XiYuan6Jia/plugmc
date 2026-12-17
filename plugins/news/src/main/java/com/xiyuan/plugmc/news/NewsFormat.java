package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsWeek;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 周报的文本格式（聊天栏、书本与物品 Lore 共用）。 */
final class NewsFormat {
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT);
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

	private NewsFormat() {
	}

	static String weekLabel(NewsWeek week) {
		return week.key();
	}

	static String range(NewsWeek week) {
		return week.startDate().format(DATE) + " 至 " + week.endDate().format(DATE);
	}

	static String time(long epochMillis, ZoneId zone) {
		return DATE_TIME.format(Instant.ofEpochMilli(epochMillis).atZone(zone));
	}

	static String date(long epochMillis, ZoneId zone) {
		return DATE.format(Instant.ofEpochMilli(epochMillis).atZone(zone));
	}

	static String number(long amount) {
		DecimalFormat format = new DecimalFormat("#,###", DecimalFormatSymbols.getInstance(Locale.ROOT));
		return format.format(amount);
	}

	static String percent(long part, long total) {
		if (total <= 0) {
			return "0.0%";
		}
		return String.format(Locale.ROOT, "%.1f%%", part * 100.0 / total);
	}

	/** 聊天栏里的完整周报文本。 */
	static String chatReport(NewsIssue issue, ZoneId zone, boolean withHeader) {
		StringBuilder text = new StringBuilder();
		if (withHeader) {
			text.append("&6&l服务器周报 &7· &e").append(issue.week().key());
			if (!issue.published()) {
				text.append(" &7（本周实时，尚未发布）");
			}
			text.append('\n');
		}
		text.append("&7统计区间：&f").append(range(issue.week())).append('\n');
		if (issue.published()) {
			text.append("&7发布时间：&f").append(time(issue.publishedAt(), zone)).append('\n');
		} else {
			text.append("&7数据范围：&f").append(time(issue.coveredFrom(), zone)).append(" 起实时累计\n");
		}
		if (!issue.complete()) {
			text.append("&e注意：这一期从 ").append(time(issue.coveredFrom(), zone))
				.append(" 才开始记录，不是整周数据。\n");
		}
		for (NewsSection section : issue.sections()) {
			text.append("&6&l").append(section.title()).append(" &7· 共 &e")
				.append(number(section.total())).append(' ').append(section.unit()).append("\n");
			if (section.stats().isEmpty()) {
				text.append("&8  本期暂无记录\n");
				continue;
			}
			for (var stat : section.stats()) {
				text.append("&7  · &f").append(stat.label()).append(" &e")
					.append(number(stat.amount())).append(' ').append(section.unit())
					.append(" &8(").append(percent(stat.amount(), section.total())).append(")\n");
			}
		}
		return text.toString().stripTrailing();
	}
}
