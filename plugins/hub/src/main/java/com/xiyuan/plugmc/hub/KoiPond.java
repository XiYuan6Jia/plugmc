package com.xiyuan.plugmc.hub;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

public enum KoiPond {
	SPRING(53, 63, "东南", "迎春池", "樱红", "春风得意", 0xff799c, Material.PINK_STAINED_GLASS),
	GOLDEN(-53, 63, "西南", "聚宝池", "黄金", "财源广进", 0xffbd32, Material.ORANGE_STAINED_GLASS),
	MOON(103, -78, "东北", "映月池", "银月", "平安顺遂", 0x9ddfff, Material.LIGHT_BLUE_STAINED_GLASS),
	JADE(-103, -78, "西北", "纳福池", "翡翠", "福运绵长", 0x46df99, Material.LIME_STAINED_GLASS);

	public final int x, z, rgb;
	public final String direction, title, fish, wish;
	final Material glass;

	KoiPond(int x, int z, String direction, String title, String fish, String wish, int rgb, Material glass) {
		this.x = x;
		this.z = z;
		this.direction = direction;
		this.title = title;
		this.fish = fish;
		this.wish = wish;
		this.rgb = rgb;
		this.glass = glass;
	}

	public int bank() { return z - 19 * Integer.signum(z); }

	public boolean contains(int bx, int bz) {
		return Math.abs(bx - x) > 3 && Math.hypot((bx - x) / 24.0, (bz - z) / 18.0) <= .91;
	}

	public boolean ready(World w) {
		return w != null && w.getName().equals("hub") && w.getPersistentDataContainer().has(GrandCity.KEY)
			&& w.getBlockAt(x + 9, 64, z).getType() == Material.WATER
			&& w.getBlockAt(x, 68, z).getType() == Material.STRIPPED_DARK_OAK_WOOD;
	}

	public boolean near(Location at) {
		return at.getWorld().getName().equals("hub") && at.getY() >= 63 && at.getY() <= 73
			&& Math.hypot((at.getX() - x - .5) / 29, (at.getZ() - z - .5) / 24) <= 1;
	}
}
