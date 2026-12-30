package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

final class YearBooks {
	record Page(String heading, String caption, String body) {
		Component render() {
			return Component.text(heading + "\n", TextColor.color(0x962b20))
				.append(Component.text(caption + "\n\n", TextColor.color(0x83571c)))
				.append(Component.text(body, TextColor.color(0x291f20)));
		}
	}

	static List<Page> chronicle() {
		try (InputStream stream = YearBooks.class.getResourceAsStream("/chronicle.txt")) {
			String raw = new String(java.util.Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8);
			return Arrays.stream(raw.strip().replace("\r", "").split("\n---\n"))
				.map(section -> {
					String[] parts = section.split("\n", 3);
					return new Page(parts[0], parts[1], parts[2]);
				}).toList();
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	static Book book(String title, List<Page> pages) {
		return Book.book(Component.text(title), Component.text("服务器新闻"),
			pages.stream().map(Page::render).toList());
	}

	private YearBooks() {}
}
