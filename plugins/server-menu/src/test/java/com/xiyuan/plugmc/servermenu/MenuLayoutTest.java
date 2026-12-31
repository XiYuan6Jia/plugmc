package com.xiyuan.plugmc.servermenu;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MenuLayoutTest {
	@Test
	void categoriesNeverOverlapNavigationOrBorders() {
		for (int count = 1; count <= 28; count++) {
			var seen = new HashSet<Integer>();
			for (int index = 0; index < count; index++) {
				int slot = MenuLayout.content(index, count);
				assertTrue(slot >= 9 && slot < 45);
				assertTrue(slot % 9 >= 1 && slot % 9 <= 7);
				assertTrue(seen.add(slot));
			}
		}
	}

	@Test
	void legacyShortcutsAndPermissionsSurviveReflow() {
		var old = new HashMap<Integer, MenuButton>();
		int[] slots = {4, 19, 21, 23, 25, 27, 29, 31, 33, 40, 24, 41, 42, 45, 46};
		String[] actions = {"none", "hub_economy", "hub_community", "hub_world", "shopkeeper_panel",
			"cloudmachine_panel", "toggle_hud", "balance", "daily", "close", "cosmetic_panel",
			"plugin_list", "vault_panel", "mega_panel", "train_panel"};
		for (int i = 0; i < slots.length; i++) {
			old.put(slots[i], new MenuButton(null, "custom" + i, List.of(), actions[i], "", "permission" + i));
		}
		Map<Integer, MenuButton> layout = MenuLayout.main(54, old);
		assertEquals(old.size(), layout.size());
		assertTrue(layout.values().containsAll(old.values()));
		assertSame(old.get(19), layout.get(11));
		assertSame(old.get(40), layout.get(49));
		assertFalse(layout.containsKey(53));
		old.put(53, new MenuButton(null, "自定义", List.of(), "player_command", "help", ""));
		assertEquals(old, MenuLayout.main(54, old));
		assertEquals(old, MenuLayout.main(45, old));
	}

	@Test
	void overworldSpawnShortcutIsKeptInMainMenuReflow() {
		var old = new HashMap<Integer, MenuButton>();
		int[] slots = {4, 19, 21, 23, 27, 29, 31, 33, 40, 20};
		String[] actions = {"none", "hub_economy", "hub_community", "hub_world",
			"cloudmachine_panel", "toggle_hud", "balance", "daily", "close", "overworld_spawn"};
		for (int i = 0; i < slots.length; i++) {
			old.put(slots[i], new MenuButton(null, "custom" + i, List.of(), actions[i], "", ""));
		}
		Map<Integer, MenuButton> layout = MenuLayout.main(54, old);
		assertEquals(old.size(), layout.size());
		assertTrue(layout.values().containsAll(old.values()));
	}
}
