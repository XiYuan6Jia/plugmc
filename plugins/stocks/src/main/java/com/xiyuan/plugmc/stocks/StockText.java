package com.xiyuan.plugmc.stocks;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class StockText {
	private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

	private StockText() {
	}

	static Component component(String text) {
		return LEGACY.deserialize(text == null ? "" : text);
	}
}
