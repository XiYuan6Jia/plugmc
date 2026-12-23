package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsWeek;
import com.xiyuan.plugmc.news.api.FinanceItem;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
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

	/** 聊天栏里的完整周报文本（不含财经新闻）。 */
	static String chatReport(NewsIssue issue, ZoneId zone, boolean withHeader) {
		return chatReport(issue, zone, withHeader, List.of());
	}

	/** 聊天栏里的完整周报文本：矿物/农作物统计 + 财经新闻头条。 */
	static String chatReport(NewsIssue issue, ZoneId zone, boolean withHeader, List<FinanceItem> finance) {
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
		if (finance != null && !finance.isEmpty()) {
			text.append("&6&l财经新闻 &7· 共 &e").append(finance.size()).append(" 条\n");
			for (FinanceItem item : finance) {
				text.append("&7  · ").append(toneColor(item.tone())).append(clean(item.title())).append('\n');
			}
			text.append("&8  在新闻界面「财经新闻」或 /news finance 查看全文\n");
		}
		return text.toString().stripTrailing();
	}

	// ==================== 财经新闻 ====================

	/** 财经新闻标题按倾向着色：红涨、绿跌、黄平/公告、金综述。 */
	static String toneColor(String tone) {
		if (tone == null) {
			return "&e";
		}
		return switch (tone) {
			case FinanceItem.UP -> "&c";
			case FinanceItem.DOWN -> "&a";
			case FinanceItem.FLAT -> "&e";
			default -> "&6";
		};
	}

	/** 去掉正文里可能混入的旧版颜色符号，避免玩家文本注入/错色。 */
	static String clean(String text) {
		if (text == null) {
			return "";
		}
		// 旧版格式符是「§ + 一个格式字符」，整对去掉；& 改成全角，避免被 Adventure 当成颜色代码。
		return text.replaceAll("§.", "").replace('&', '＆').strip();
	}

	/** 单条财经新闻的聊天栏纯文本（不含外层标题）。 */
	static String financeItem(FinanceItem item) {
		StringBuilder text = new StringBuilder();
		text.append(toneColor(item.tone())).append("■ &l").append(clean(item.title())).append('\n');
		for (String paragraph : item.paragraphs()) {
			text.append("  &7").append(clean(paragraph)).append('\n');
		}
		return text.toString();
	}

	/** 一组财经新闻的聊天栏文本；{@code label} 例如「本周财经」或「2026-W51 财经」。 */
	static String financeReport(String label, List<FinanceItem> items) {
		StringBuilder text = new StringBuilder();
		text.append("&6&l财经新闻 &7· &e").append(clean(label)).append('\n');
		if (items == null || items.isEmpty()) {
			text.append("&8  暂无财经新闻。财经新闻由虚拟公司交易所的真实行情、经营与分红数据自动生成。\n");
			return text.toString().stripTrailing();
		}
		for (FinanceItem item : items) {
			text.append(financeItem(item));
		}
		text.append("&8数据来源：虚拟公司交易所（行情/经营/分红），全部为服务器真实记录。");
		return text.toString().stripTrailing();
	}

	/** 把长段落按显示宽度折行：中文/全角按 2 个单位，英文数字按 1 个单位（适合箱子界面 Lore 与书本）。 */
	static List<String> wrap(String text, int maxUnits) {
		List<String> lines = new java.util.ArrayList<>();
		if (text == null || text.isEmpty()) {
			return lines;
		}
		int limit = Math.max(8, maxUnits);
		StringBuilder line = new StringBuilder();
		int units = 0;
		for (int offset = 0; offset < text.length(); ) {
			int cp = text.codePointAt(offset);
			offset += Character.charCount(cp);
			if (cp == '\n') {
				lines.add(line.toString());
				line.setLength(0);
				units = 0;
				continue;
			}
			int width = cp > 0x2E7F ? 2 : 1;
			if (units + width > limit && line.length() > 0) {
				lines.add(line.toString());
				line.setLength(0);
				units = 0;
			}
			line.appendCodePoint(cp);
			units += width;
		}
		if (line.length() > 0) {
			lines.add(line.toString());
		}
		return lines;
	}
}
