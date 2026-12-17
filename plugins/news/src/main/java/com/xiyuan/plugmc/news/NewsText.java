package com.xiyuan.plugmc.news;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class NewsText {
	private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

	private NewsText() {
	}

	static Component component(String text) {
		return LEGACY.deserialize(text == null ? "" : text);
	}
}
