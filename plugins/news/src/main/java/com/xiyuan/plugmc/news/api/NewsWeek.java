package com.xiyuan.plugmc.news.api;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;
import java.util.Optional;

/**
 * 一个自然周。开始日期为周一，结束日期为周日（都按服务器配置的时区计算）。
 * {@code key} 是 ISO 周标识，例如 {@code 2026-W50}。
 */
public record NewsWeek(String key, LocalDate startDate, LocalDate endDate) {
	public NewsWeek {
		Objects.requireNonNull(key, "key");
		Objects.requireNonNull(startDate, "startDate");
		Objects.requireNonNull(endDate, "endDate");
		if (startDate.getDayOfWeek() != DayOfWeek.MONDAY || !endDate.equals(startDate.plusDays(6))) {
			throw new IllegalArgumentException("news week must span Monday through Sunday: " + key);
		}
	}

	/** 由周一日期生成本周标识。 */
	public static NewsWeek of(LocalDate monday) {
		Objects.requireNonNull(monday, "monday");
		LocalDate mondayOfWeek = monday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		int week = mondayOfWeek.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
		int year = mondayOfWeek.get(IsoFields.WEEK_BASED_YEAR);
		return new NewsWeek(String.format("%04d-W%02d", year, week), mondayOfWeek, mondayOfWeek.plusDays(6));
	}

	/** 某一时刻所在的周。 */
	public static NewsWeek current(Instant instant, ZoneId zone) {
		return of(instant.atZone(zone).toLocalDate());
	}

	/** 解析 ISO 周标识（2026-W50）或周一日期（2026-12-07）。 */
	public static Optional<NewsWeek> parse(String text) {
		if (text == null || text.isBlank()) {
			return Optional.empty();
		}
		String value = text.trim();
		try {
			if (value.matches("\\d{4}-\\d{2}-\\d{2}")) {
				LocalDate date = LocalDate.parse(value);
				if (date.getDayOfWeek() == DayOfWeek.MONDAY) {
					return Optional.of(of(date));
				}
				return Optional.empty();
			}
			return Optional.of(fromKey(value));
		} catch (DateTimeParseException | IllegalArgumentException exception) {
			return Optional.empty();
		}
	}

	/** 解析 ISO 周标识；不是合法周时抛出 IllegalArgumentException。 */
	public static NewsWeek fromKey(String key) {
		if (key == null || !key.matches("[0-9]{4}-W[0-9]{2}")) {
			throw new IllegalArgumentException("invalid news week key: " + key);
		}
		int year = Integer.parseInt(key.substring(0, 4));
		int week = Integer.parseInt(key.substring(6));
		try {
			LocalDate monday = LocalDate.of(year, 1, 4)
				.with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week)
				.with(DayOfWeek.MONDAY);
			NewsWeek result = of(monday);
			if (!result.key.equals(key)) {
				throw new IllegalArgumentException("invalid news week key: " + key);
			}
			return result;
		} catch (java.time.DateTimeException exception) {
			throw new IllegalArgumentException("invalid news week key: " + key, exception);
		}
	}

	public NewsWeek previous() {
		return of(startDate.minusWeeks(1));
	}

	public NewsWeek next() {
		return of(startDate.plusWeeks(1));
	}

	public boolean contains(Instant instant, ZoneId zone) {
		LocalDate date = instant.atZone(zone).toLocalDate();
		return !date.isBefore(startDate) && !date.isAfter(endDate);
	}
}
