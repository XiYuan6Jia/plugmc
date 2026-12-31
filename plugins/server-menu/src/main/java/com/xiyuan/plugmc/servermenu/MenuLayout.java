package com.xiyuan.plugmc.servermenu;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 仅重排已知的内置布局，自定义位置、新增按钮和配置文件均保持原样。 */
final class MenuLayout {
	private MenuLayout() {}

	private static final Map<Integer, String> BUILTIN = Map.ofEntries(
		Map.entry(4, "none"), Map.entry(19, "hub_economy"), Map.entry(21, "hub_community"),
		Map.entry(23, "hub_world"), Map.entry(25, "shopkeeper_panel"), Map.entry(27, "cloudmachine_panel"),
		Map.entry(29, "toggle_hud"), Map.entry(31, "balance"), Map.entry(33, "daily"), Map.entry(40, "close"),
		Map.entry(24, "cosmetic_panel"), Map.entry(41, "plugin_list"), Map.entry(42, "vault_panel"),
		Map.entry(45, "mega_panel"), Map.entry(46, "train_panel"), Map.entry(20, "overworld_spawn")
	);

	static Map<Integer, MenuButton> main(int size, Map<Integer, MenuButton> configured) {
		if (size != 54 || !configured.keySet().containsAll(List.of(4, 19, 21, 23, 29, 31, 33, 40))
			|| configured.entrySet().stream().anyMatch(e -> !e.getValue().action().equals(BUILTIN.get(e.getKey())))) {
			return Map.copyOf(configured);
		}
		Map<Integer, MenuButton> result = new LinkedHashMap<>();
		result.put(4, configured.get(4));
		result.put(11, configured.get(19));
		result.put(13, configured.get(21));
		result.put(15, configured.get(23));
		List<Integer> shortcuts = List.of(20, 25, 42, 24, 46, 45, 27, 41).stream().filter(configured::containsKey).toList();
		for (int i = 0; i < shortcuts.size(); i++) {
			result.put(22 - shortcuts.size() / 2 + i, configured.get(shortcuts.get(i)));
		}
		result.put(38, configured.get(29));
		result.put(40, configured.get(31));
		result.put(42, configured.get(33));
		result.put(49, configured.get(40));
		return Map.copyOf(result);
	}

	/** 4 行 × 7 列，短行居中，两侧留空。 */
	static int content(int index, int count) {
		int row = index / 7;
		int width = Math.min(7, count - row * 7);
		int firstRow = count <= 14 ? 2 : 1;
		return (firstRow + row) * 9 + (9 - width) / 2 + index % 7;
	}
}
