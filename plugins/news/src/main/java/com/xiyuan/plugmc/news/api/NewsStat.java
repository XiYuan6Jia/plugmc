package com.xiyuan.plugmc.news.api;

import java.util.Objects;

/** 一条统计：展示名与数量。{@code key} 在同一个统计分类内稳定且唯一。 */
public record NewsStat(String key, String label, long amount) {
	public NewsStat {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(label, "label");
		if (amount < 0) {
			throw new IllegalArgumentException("amount must not be negative");
		}
	}
}
