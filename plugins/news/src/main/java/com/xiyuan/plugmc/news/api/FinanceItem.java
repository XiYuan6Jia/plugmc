package com.xiyuan.plugmc.news.api;

import java.util.List;
import java.util.Objects;

/**
 * 一条财经新闻：由真实市场数据自动生成的市场综述、公司新闻或分红公告。
 * 所有字段都是展示用的纯文本（不含颜色代码），界面/聊天栏负责着色与换行。
 *
 * @param id         同一条财经新闻的稳定标识，例如 {@code market}、{@code company:FARM}、{@code dividend}
 * @param category   分类：{@link #MARKET}、{@link #COMPANY} 或 {@link #DIVIDEND}
 * @param code       公司代码（仅公司新闻有值，其余为空字符串）
 * @param title      标题（一句话新闻）
 * @param icon       Bukkit {@code Material} 名称，用于界面图标；未知时回退到纸张
 * @param paragraphs 正文段落（按顺序展示）
 * @param tone       倾向：{@link #UP}（上涨/利好）、{@link #DOWN}（下跌/利空）、{@link #FLAT}（平盘）或 {@link #NEUTRAL}
 */
public record FinanceItem(String id, String category, String code, String title, String icon,
		List<String> paragraphs, String tone) {
	public static final String MARKET = "market";
	public static final String COMPANY = "company";
	public static final String DIVIDEND = "dividend";
	public static final String UP = "up";
	public static final String DOWN = "down";
	public static final String FLAT = "flat";
	public static final String NEUTRAL = "neutral";

	public FinanceItem {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(category, "category");
		Objects.requireNonNull(title, "title");
		code = code == null ? "" : code;
		icon = icon == null || icon.isBlank() ? "PAPER" : icon;
		paragraphs = paragraphs == null ? List.of() : List.copyOf(paragraphs);
		String normalized = tone == null ? NEUTRAL : tone.toLowerCase(java.util.Locale.ROOT);
		tone = switch (normalized) {
			case UP, DOWN, FLAT -> normalized;
			default -> NEUTRAL;
		};
	}

	/** 是否是行情综述/市场类新闻。 */
	public boolean isMarket() {
		return MARKET.equals(category);
	}
}
