package com.xiyuan.plugmc.ui;

import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/** 仅读写玩家自己的静音偏好。音效使用客户端已有的原版声音。 */
public enum MenuSound {
	OPEN(Sound.UI_BUTTON_CLICK, 0.32f, 1.25f),
	BACK(Sound.UI_BUTTON_CLICK, 0.3f, 0.8f),
	PAGE(Sound.ITEM_BOOK_PAGE_TURN, 0.45f, 1.2f),
	CLOSE(Sound.BLOCK_WOODEN_BUTTON_CLICK_OFF, 0.25f, 0.9f),
	REFRESH(Sound.BLOCK_NOTE_BLOCK_HAT, 0.38f, 1.3f),
	PROMPT(Sound.BLOCK_NOTE_BLOCK_PLING, 0.3f, 1.1f),
	CONFIRM(Sound.BLOCK_NOTE_BLOCK_BELL, 0.32f, 1.15f),
	CANCEL(Sound.BLOCK_NOTE_BLOCK_BASS, 0.32f, 1.1f),
	UP(Sound.BLOCK_NOTE_BLOCK_BIT, 0.32f, 1.5f),
	DOWN(Sound.BLOCK_NOTE_BLOCK_BIT, 0.32f, 0.85f),
	SUCCESS(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 1.3f),
	FAIL(Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 0.55f);

	private static final NamespacedKey MUTED = new NamespacedKey("plugmc", "menu_muted");
	private final Sound sound;
	private final float volume;
	private final float pitch;

	MenuSound(Sound sound, float volume, float pitch) {
		this.sound = sound;
		this.volume = volume;
		this.pitch = pitch;
	}

	public static boolean enabled(Player player) {
		return !player.getPersistentDataContainer().has(MUTED, PersistentDataType.BYTE);
	}

	public static void toggle(Player player) {
		if (enabled(player)) {
			DOWN.play(player);
			player.getPersistentDataContainer().set(MUTED, PersistentDataType.BYTE, (byte) 1);
		} else {
			player.getPersistentDataContainer().remove(MUTED);
			UP.play(player);
		}
	}

	public void play(Player player) {
		if (player.isOnline() && enabled(player)) {
			player.playSound(player, sound, SoundCategory.PLAYERS, volume, pitch);
		}
	}

	public static boolean result(Player player, boolean ok) {
		(ok ? SUCCESS : FAIL).play(player);
		return ok;
	}

	public static void change(Player player, double before, double after) {
		(after > before ? UP : after < before ? DOWN : FAIL).play(player);
	}
}
