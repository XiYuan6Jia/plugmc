package com.xiyuan.plugmc.cloudmachine;

import org.bukkit.Material;

import java.util.LinkedHashMap;
import java.util.Map;

/** 云端仓库中的物品键统一为 Bukkit Material 名；支持从文本/配置解析与名称格式化。 */
public final class CloudItems {
	private CloudItems() {}

	public static Material material(String key) {
		if (key == null) return null;
		return Material.matchMaterial(key.trim().toUpperCase(java.util.Locale.ROOT));
	}

	public static String key(Material material) { return material.name(); }

	public static Map<Material, Long> toMaterials(Map<String, Long> stock) {
		Map<Material, Long> out = new LinkedHashMap<>();
		for (var e : stock.entrySet()) {
			Material m = material(e.getKey());
			if (m != null && !m.isAir() && e.getValue() != null && e.getValue() > 0) out.merge(m, e.getValue(), Long::sum);
		}
		return out;
	}

	public static String display(String material) {
		Material m = material(material);
		return m == null ? material : m.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
	}
}
