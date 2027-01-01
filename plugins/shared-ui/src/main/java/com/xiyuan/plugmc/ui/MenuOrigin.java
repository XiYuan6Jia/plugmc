package com.xiyuan.plugmc.ui;

import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;

import java.util.Map;

/** 用 Bukkit 元数据跨插件传递一次性返回操作，避免依赖各插件独立的类加载器。 */
public final class MenuOrigin {
	private static final String KEY = "plugmc-menu-origin";
	private MenuOrigin() {}

	public static void remember(Plugin owner, Player player, String target, Runnable back) {
		player.setMetadata(KEY, new FixedMetadataValue(owner, Map.entry(target, back)));
	}

	public static void clear(Plugin owner, Player player) {
		player.removeMetadata(KEY, owner);
	}

	public static boolean back(Player player, String... targets) {
		for (var value : player.getMetadata(KEY)) {
			var owner = value.getOwningPlugin();
			if (owner == null || !owner.isEnabled() || !owner.getName().equals("server-menu")) continue;
			if (!(value.value() instanceof Map.Entry<?, ?> entry) || !(entry.getValue() instanceof Runnable back)) continue;
			for (String target : targets) {
				if (!target.equals(entry.getKey())) continue;
				clear(owner, player);
				back.run();
				return true;
			}
		}
		return false;
	}
}
