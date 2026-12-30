package com.xiyuan.plugmc.adminmenu;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.EnumMap;
import java.util.Locale;

import static net.kyori.adventure.text.format.NamedTextColor.*;

/** 玩家持久数据按活动年份和稳定的项目名分开。新增或调整顺序不影响已有记录。 */
final class ReviewProgress {
	enum Mark {
		PENDING("待验", YELLOW), PASSED("通过", GREEN), ISSUE("待修", RED);

		final String label;
		final NamedTextColor color;

		Mark(String label, NamedTextColor color) {
			this.label = label;
			this.color = color;
		}
	}

	private final EnumMap<Review, Mark> marks = new EnumMap<>(Review.class);

	private static NamespacedKey key(Review item) {
		return new NamespacedKey("admin-menu", "ny2027_" + item.name().toLowerCase(Locale.ROOT));
	}

	static ReviewProgress read(Player p) {
		var result = new ReviewProgress();
		var data = p.getPersistentDataContainer();
		for (Review item : Review.values()) {
			String saved = data.get(key(item), PersistentDataType.STRING);
			for (Mark mark : Mark.values())
				if (mark.name().equals(saved)) result.marks.put(item, mark);
		}
		return result;
	}

	static void save(Player p, Review item, Mark mark) {
		var data = p.getPersistentDataContainer();
		if (mark == Mark.PENDING) data.remove(key(item));
		else data.set(key(item), PersistentDataType.STRING, mark.name());
	}

	Mark get(Review item) {
		return marks.getOrDefault(item, Mark.PENDING);
	}

	java.util.List<Review> items(Mark filter) {
		return java.util.Arrays.stream(Review.values()).filter(item -> filter == null || get(item) == filter).toList();
	}

	Review next(Review after, Mark wanted) {
		Review[] all = Review.values();
		int start = after == null ? 0 : after.ordinal() + 1;
		for (int i = 0; i < all.length; i++) {
			var item = all[(start + i) % all.length];
			if (get(item) == wanted) return item;
		}
		return null;
	}

	String summary() {
		int passed = 0, issues = 0;
		for (var status : marks.values()) {
			if (status == Mark.PASSED) passed++;
			if (status == Mark.ISSUE) issues++;
		}
		return "通过 " + passed + "/" + Review.values().length + "  ·  待修 " + issues;
	}
}
