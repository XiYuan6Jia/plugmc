package com.xiyuan.plugmc.hub;

import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;

import static org.bukkit.Bukkit.getPluginManager;

/** 与 CityGardens.stand 的正反两排、CityRoofs.streets 的两座铺面对应。 */
enum FestivalStall {
	FLOWERS("flowers", "迎春花市"), TEA("tea", "梅影茶楼"),
	CAKE("cake", "桂花糕"), CANDY("candy", "糖葫芦");

	final String id;
	final String title;

	FestivalStall(String id, String title) {
		this.id = id;
		this.title = title;
	}

	static FestivalStall vendor(int x, int z) {
		if (x == 59 && z == 13) return TEA;
		if (x == 95 && z == 14) return FLOWERS;
		if ((z != -14 && z != 21) || (Math.abs(x) != 25 && Math.abs(x) != 38)) return null;
		boolean flowers = (Math.abs(x) == 25) == (z == -14);
		boolean alt = z == -14 ? x < 0 : x > 0;
		if (flowers) return alt ? FLOWERS : TEA;
		return alt ? CAKE : CANDY;
	}

	static FestivalStall counter(int x, int height, int z) {
		if (height < 1 || height > 3) return null;
		if (z >= 16 && z <= 22 && height <= 2) {
			if (Math.abs(Math.abs(x - 59) - 6) <= 1) return TEA;
			if (Math.abs(Math.abs(x - 95) - 6) <= 1) return FLOWERS;
		}
		for (int row : new int[]{-14, 21}) {
			if (Math.abs(z - row) != 2) continue;
			for (int center : new int[]{-38, -25, 25, 38})
				if (Math.abs(x - center) <= 3) return vendor(center, row);
		}
		return null;
	}

	void open(Player p, EquipmentSlot hand) {
		if (hand != EquipmentSlot.HAND) return;
		if (getPluginManager().isPluginEnabled("newyear")) p.performCommand("newyear shop " + id);
		else p.sendMessage(HubText.component("&7店铺暂未营业。"));
	}
}
