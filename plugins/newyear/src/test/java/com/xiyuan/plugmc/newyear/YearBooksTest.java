package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class YearBooksTest {
	@Test void specialFitsBook() {
		var pages = YearBooks.chronicle();
		assertEquals(23, pages.size());
		assertEquals("今夜，三处天空", pages.get(21).heading());
		assertEquals(pages.size(), YearBooks.book("年终特刊", pages).pages().size());
		pages.forEach(YearBooksTest::fits);
	}

	@Test void reportUsesTicksCentimetresAndOreBlocks() {
		var data = new YearRecord(FestivalClock.MIDNIGHT - 1, 73200, 120000, 5100,
			0, 0, 42, 12, 6, 3, 200, 3000, 4, 2);
		var pages = data.pages("LongPlayerName16", true);
		assertEquals(4, pages.size());
		assertTrue(pages.getFirst().body().contains("1 小时 1 分"));
		assertTrue(pages.getFirst().body().contains("2026 年 12 月 31 日"));
		assertTrue(pages.get(1).body().contains("1.20 千米"));
		assertTrue(pages.get(2).body().contains("含深层 12 块"));
		assertTrue(pages.getLast().body().contains("3 次钟"));
		assertTrue(data.pages("Player", false).getFirst().caption().contains("年末留存"));
		pages.forEach(YearBooksTest::fits);
	}

	private static void fits(YearBooks.Page page) {
		var lines = (page.heading() + "\n" + page.caption() + "\n\n" + page.body()).split("\n");
		assertTrue(lines.length <= 14, page.heading());
		for (String line : lines) {
			int width = line.codePoints().map(c -> c == ' ' ? 4 : c < 128 ? 6 : 9).sum();
			assertTrue(width <= 114, line + " " + width);
		}
	}
}
