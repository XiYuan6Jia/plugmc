package com.xiyuan.plugmc.ui;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;

/** Also covers countdown and restore even if the destination is not loaded yet. */
public final class ArcadeGuard {
	private static final NamespacedKey TICKET = new NamespacedKey("arcade", "session");

	public static boolean active(Player player) {
		return player != null && (player.getWorld().getName().startsWith("arcade_")
			|| player.getPersistentDataContainer().has(TICKET));
	}

	private ArcadeGuard() {}
}
