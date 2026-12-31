package com.xiyuan.plugmc.hub;

import org.bukkit.Material;

import static com.xiyuan.plugmc.hub.CityPlan.SIDES;
import static org.bukkit.Material.*;

/** 殿堂、塔、牌坊与街廊共享的庑殿顶和檐下斗拱。 */
final class CityRoofs {
	private final CityPlan p;

	CityRoofs(CityPlan plan) {
		p = plan;
	}

	// 以离最近檐口的距离决定瓦面高度。向脊部逐渐变陡，四角单独起翘。
	void roof(int x, int h, int z, int rx, int rz, int rise, boolean jade) {
		int depth = Math.min(rx, rz);
		Material tiles = jade ? DARK_PRISMARINE : DEEPSLATE_TILES;
		Material half = jade ? DARK_PRISMARINE_SLAB : DEEPSLATE_TILE_SLAB;
		for (int u = -rx; u <= rx; u++) {
			for (int v = -rz; v <= rz; v++) {
				int a = rx - Math.abs(u), b = rz - Math.abs(v);
				int d = Math.min(a, b);
				double t = d / (double) depth;
				double corner = Math.max(0, 1 - Math.max(a, b) / (double) Math.min(7, depth));
				int level = (int) Math.round(2 * (rise * (.35 * t + .65 * t * t) + Math.min(3, rise) * corner * corner));
				int y = h + level / 2;
				boolean hip = a == b || d == depth;
				Material base = d == 0 ? STRIPPED_MANGROVE_WOOD : d == 1 ? WARPED_PLANKS : DARK_OAK_PLANKS;
				p.put(x + u, y - 1, z + v, base);
				p.put(x + u, y, z + v, hip ? POLISHED_BLACKSTONE_BRICKS : level % 2 == 0 ? tiles : half);
				if (hip) p.put(x + u, y + 1, z + v, d == depth ? POLISHED_BLACKSTONE : POLISHED_BLACKSTONE_SLAB);
				if (d == 0 && Math.max(a, b) % 4 == 0)
					p.put(x + u, y - 1, z + v, Math.max(a, b) % 8 == 0 ? GOLD_BLOCK : OCHRE_FROGLIGHT);
				if (a == 0 && b == 0 || a == depth && b == depth) {
					p.put(x + u, y + 1, z + v, GOLD_BLOCK);
					p.put(x + u, y + 2, z + v, POLISHED_BLACKSTONE_WALL);
					p.put(x + u, y + 3, z + v, GOLD_BLOCK);
				}
			}
		}
	}

	// 檐下横梁，向外挑出的三层斗拱与灯带。
	private void bracket(int x, int top, int z, int nx, int nz) {
		for (int k = 0; k <= 3; k++) {
			int r = k == 0 ? 1 : 2;
			for (int j = -r; j <= r; j++) {
				p.put(x + nx * k + nz * j, top - 2 + k, z + nz * k + nx * j,
					j == 0 ? (k == 1 ? OCHRE_FROGLIGHT : GOLD_BLOCK) : k % 2 == 0 ? DARK_PRISMARINE : MANGROVE_PLANKS);
			}
		}
	}

	private void hall(int x, int h, int z, int rx, int rz, int height, int spacing, boolean open) {
		for (int s : SIDES) {
			for (int i = -rx; i <= rx; i++) {
				boolean post = Math.abs(i) == rx || (Math.abs(i) - spacing / 2) % spacing == 0;
				if (post) {
					p.column(x + i, h, z + rz * s, h + height, height >= 13 ? 1 : 0);
					bracket(x + i, h + height, z + rz * s, 0, s);
				}
				if (Math.abs(i) > 4 && !open) {
					windows(x + i, h, z + (rz - 3) * s, height, i);
				}
				p.put(x + i, h + height - 1, z + rz * s, STRIPPED_DARK_OAK_WOOD);
				p.put(x + i, h + height, z + rz * s, MANGROVE_PLANKS);
			}
			for (int j = -rz; j <= rz; j++) {
				if (j % 8 == 0 && Math.abs(j) < rz - 2) {
					p.column(x + s * rx, h, z + j, h + height, height >= 13 ? 1 : 0);
					bracket(x + s * rx, h + height, z + j, s, 0);
				}
				if (!open && Math.abs(j) <= rz - 3 && Math.abs(j) > 2)
					windows(x + s * (rx - 3), h, z + j, height, j);
				p.put(x + s * rx, h + height, z + j, STRIPPED_MANGROVE_WOOD);
			}
		}
	}

	private void windows(int x, int h, int z, int height, int i) {
		for (int y = 0; y < height; y++) {
			Material m = y < 2 ? POLISHED_BLACKSTONE_BRICKS
				: y == 2 || y == height - 2 || y % 5 == 0 ? STRIPPED_MANGROVE_WOOD
				: i % 3 == 0 ? DARK_OAK_PLANKS : (i + y) % 4 == 0 ? OCHRE_FROGLIGHT : BIRCH_PLANKS;
			p.put(x, h + y, z, m);
		}
	}

	void palace() {
		int z = -94;
		for (int h = 1; h <= 5; h++) {
			int r = 26 - h;
			p.box(-47 + h, h, z - r, 47 - h, h, z + r, h == 5 ? POLISHED_ANDESITE : CHISELED_STONE_BRICKS);
		}
		for (int s : SIDES) {
			for (int u = -37; u <= 37; u++) {
				if (Math.abs(u) <= 12) continue;
				p.put(u, 6, z + s * 21, POLISHED_DIORITE_SLAB);
				if (u % 4 == 0) {
					p.put(u, 6, z + s * 21, DIORITE_WALL);
					p.put(u, 7, z + s * 21, OCHRE_FROGLIGHT);
				}
			}
			for (int i = 0; i < 10; i++) {
				int y = i / 2;
				int at = z + s * (32 - i);
				p.box(-12, 1, at, 12, y, at, POLISHED_ANDESITE);
				p.box(-12, y + 1, at, 12, y + 1, at, i % 2 == 0 ? POLISHED_ANDESITE_SLAB : POLISHED_ANDESITE);
				for (int u : new int[]{-11, -9, 9, 11}) p.put(u, y + 1, at,
					i % 2 == 0 ? RED_NETHER_BRICK_SLAB : RED_NETHER_BRICKS);
			}
		}
		p.box(-38, 5, z - 16, 38, 5, z + 16, DARK_OAK_PLANKS);
		p.box(-4, 5, z - 21, 4, 5, z + 21, RED_WOOL);
		for (int x = -30; x <= 30; x += 10)
			for (int dz = -10; dz <= 10; dz += 5)
				p.put(x, 5, z + dz, OCHRE_FROGLIGHT);
		hall(0, 6, z, 36, 15, 15, 10, false);
		roof(0, 23, z, 42, 21, 9, false);
		// 上层重檐，内柱承托屋顶，前后贯通。
		hall(0, 26, z, 30, 11, 9, 10, false);
		roof(0, 37, z, 36, 17, 11, true);
		for (int s : SIDES) {
			for (int u : new int[]{-30, -20, -10, 10, 20, 30}) {
				p.lantern(u, 20, z + 19 * s, 2);
			}
			for (int i = -2; i <= 2; i++) {
				p.column(s * 10, 6, z + i * 6, 22, 1);
				p.lantern(s * 7, 20, z + i * 6, 1);
			}
			for (int j = -14; j <= 14; j++) p.put(s * 10, 22, z + j, STRIPPED_MANGROVE_WOOD);
		}
		for (int i = -12; i <= 12; i += 6)
			p.box(-35, 22, z + i, 35, 22, z + i, STRIPPED_DARK_OAK_WOOD);
		p.plaque(0, 18, z + 17, 0, "承 天 殿", 7.0f);
	}

	void gate(int x, int z, String name, int yaw) {
		for (int s : SIDES) {
			for (int k : new int[]{10, 21}) {
				int u = x + s * k;
				int top = k == 10 ? 19 : 13;
				p.column(u, 1, z, top, 1);
				bracket(u, top, z, 0, 1);
				bracket(u, top, z, 0, -1);
				for (int face : SIDES) {
					p.box(u - 1, 4, z + 2 * face, u + 1, top - 4, z + 2 * face, RED_NETHER_BRICKS);
					p.signs.add(new CityPlan.Sign(u, 9, z + 2 * face, face > 0 ? 0 : 180,
						s < 0 ? "四\n海\n迎\n春" : "九\n州\n同\n庆", 4));
				}
			}
			p.box(x + s * 16 - 5, 12, z - 1, x + s * 16 + 5, 14, z + 1, STRIPPED_MANGROVE_WOOD);
			roof(x + 16 * s, 15, z, 10, 5, 4, false);
			for (int face : SIDES) p.lantern(x + s * 16, 13, z + face * 4, 2);
		}
		p.box(x - 11, 16, z - 1, x + 11, 19, z + 1, MANGROVE_PLANKS);
		for (int i = -9; i <= 9; i++) {
			int y = 15 - Math.max(0, Math.abs(i) - 5);
			p.box(x + i, y, z, x + i, 16, z, DARK_PRISMARINE);
			p.put(x + i, y, z, i % 3 == 0 ? OCHRE_FROGLIGHT : GOLD_BLOCK);
		}
		roof(x, 21, z, 15, 7, 6, true);
		p.plaque(x, 17, z + 2, 0, yaw == 0 ? name : "福 满 人 间", 6.5f);
		p.plaque(x, 17, z - 2, 180, yaw == 180 ? name : "花 灯 如 海", 6.5f);
	}

	void pagoda(int x, int z, int floors) {
		for (int level = 0; level < floors; level++) {
			int r = 11 - level;
			int h = level * 10;
			if (level != 0) p.box(x - r, h, z - r, x + r, h, z + r, DARK_OAK_PLANKS);
			hall(x, h + 1, z, r, r, 7, 8, level == 0);
			roof(x, h + 10, z, r + 4, r + 4, 5, level % 2 == 1);
			for (int a : SIDES) {
				for (int b : SIDES) p.pendant(x + (r + 2) * a, h + 9, z + (r + 2) * b);
				if (level == 0) p.lantern(x + a * 6, 8, z, 1);
			}
		}
		int y = floors * 10 + 6;
		for (int i = 0; i <= 10; i++) {
			int r = i < 5 ? (i % 2 == 0 ? 2 : 1) : 0;
			p.box(x - r, y + i, z - r, x + r, y + i, z + r,
				i % 2 == 0 ? GOLD_BLOCK : OCHRE_FROGLIGHT);
		}
	}

	void bellTower() {
		hall(0, 1, 58, 15, 13, 13, 12, true);
		roof(0, 16, 58, 20, 18, 7, false);
		hall(0, 19, 58, 11, 9, 10, 8, false);
		roof(0, 31, 58, 16, 14, 9, true);
		p.plaque(CityPlan.BELL_NORTH);
		p.plaque(CityPlan.BELL_SOUTH);
		// 北露台正对灯市和烟花，前排矮栏不遮挡视野。
		p.box(-8, 22, 40, 8, 22, 48, SPRUCE_PLANKS);
		p.box(-8, 23, 40, 8, 23, 40, RED_NETHER_BRICKS);
		p.box(-8, 23, 48, 8, 23, 48, RED_NETHER_BRICKS);
		for (int s : SIDES) {
			p.box(s * 8, 23, 40, s * 8, 23, 48, RED_NETHER_BRICKS);
			for (int z : new int[]{41, 47}) {
				p.column(s * 8, 17, z, 21, 0);
				p.put(s * 8, 24, z, OCHRE_FROGLIGHT);
			}
			for (int i : SIDES) p.lantern(s * 11, 14, 58 + i * 16, 2);
			p.column(s * 5, 1, 58, 8, 0);
		}
		p.box(-5, 8, 58, 5, 8, 58, STRIPPED_DARK_OAK_WOOD);
		p.put(0, 1, 58, POLISHED_BLACKSTONE);
		p.put(0, 2, 58, BELL);
	}

	void tradingHall(int x, int z, String name) {
		p.box(x - 30, 0, z - 13, x + 30, 0, z + 13, SPRUCE_PLANKS);
		hall(x, 1, z, 30, 12, 14, 10, true);
		roof(x, 17, z, 35, 16, 8, false);
		hall(x, 21, z, 21, 7, 7, 8, false);
		roof(x, 30, z, 25, 11, 6, true);
		p.plaque(x, 13, z + 14, 0, name, 5.4f);
		for (int u = -30; u <= 30; u++) {
			windows(x + u, 1, z - 9, 14, u);
			p.put(x + u, 15, z, STRIPPED_DARK_OAK_WOOD);
		}
		for (int u = -20; u <= 20; u += 20) {
			p.box(x + u - 6, 0, z - 3, x + u + 6, 0, z + 11, RED_NETHER_BRICKS);
			for (int s : SIDES) {
				p.column(x + u + s * 6, 1, z, 14, 0);
				p.lantern(x + u + s * 6, 14, z + 9, 1);
			}
			p.box(x + u - 6, 9, z, x + u + 6, 9, z, STRIPPED_MANGROVE_WOOD);
		}
		for (int u : new int[]{-25, -15, 15, 25}) p.lantern(x + u, 15, z + 14, 2);
	}

	void streets() {
		// 西市六开间，四条平行、南向的交易廊。每间预留 5×3 给动态摊位。
		for (int row = 0; row < 4; row++) {
			int z = 1 + row * 10;
			p.box(-108, 0, z - 3, -46, 0, z + 3, SPRUCE_PLANKS);
			for (int x = -102; x <= -52; x += 10) {
				p.put(x, 0, z + 3, OCHRE_FROGLIGHT);
				p.pendant(x, 9, z - 2);
			}
			for (int i = -107; i <= -47; i += 10) {
				p.column(i, 1, z, 8, 0);
				p.pendant(i, 8, z + 3);
				p.box(i, 7, z - 3, i, 7, z + 3, STRIPPED_DARK_OAK_WOOD);
			}
			p.box(-108, 8, z, -46, 8, z, MANGROVE_PLANKS);
			roof(-77, 9, z, 32, 4, 3, row % 2 == 0);
		}
		// 东市茶楼与花楼，沿游艺楼前的街道排开。
		for (int x : new int[]{59, 95}) {
			hall(x, 1, 19, 12, 10, 11, 8, false);
			roof(x, 14, 19, 16, 14, 7, false);
			hall(x, 17, 19, 8, 6, 7, 8, false);
			roof(x, 26, 19, 12, 10, 5, true);
			p.plaque(x, 9, 7, 180, x == 59 ? "梅 影 茶 楼" : "四 季 花 铺", 4);
			for (int s : SIDES) {
				p.lantern(x + s * 9, 11, 7, 1);
				p.box(x + s * 6 - 1, 1, 16, x + s * 6 + 1, 1, 22, SPRUCE_PLANKS);
				for (int j = 16; j <= 22; j += 3)
					p.put(x + s * 6, 2, j, x == 59 ? FLOWER_POT : POTTED_RED_TULIP);
			}
		}
	}

	void enclosure() {
		// 城台、外郭、四角楼，外缘不留直通虚空的门洞。
		for (int i = -150; i <= 150; i++) {
			for (int s : SIDES) {
				for (int h = -3; h <= 11; h++) {
					Material wall = h == 11 ? DEEPSLATE_TILE_SLAB : h == 10 ? DEEPSLATE_TILES
						: h == 9 ? STRIPPED_MANGROVE_WOOD : h == 3 ? POLISHED_BLACKSTONE_BRICKS
						: h < 3 ? DEEPSLATE_BRICKS : i % 8 == 0 ? MANGROVE_PLANKS : LIGHT_GRAY_TERRACOTTA;
					p.put(i, h, 150 * s, wall);
					p.put(150 * s, h, i, wall);
				}
				if (i % 8 == 0 && Math.abs(i) <= 112) {
					p.column(i, 1, 128 * s, 9, 0);
					p.column(128 * s, 1, i, 9, 0);
					p.pendant(i, 9, 125 * s);
					p.pendant(125 * s, 9, i);
				}
				if (Math.abs(i) <= 116) {
					p.put(i, 9, 128 * s, STRIPPED_MANGROVE_WOOD);
					p.put(128 * s, 9, i, STRIPPED_MANGROVE_WOOD);
				}
			}
		}
		for (int s : SIDES) {
			roof(0, 11, 134 * s, 117, 10, 6, false);
			roof(134 * s, 11, 0, 10, 117, 6, false);
			for (int i : SIDES) {
				int x = 132 * s, z = 132 * i;
				hall(x, 1, z, 11, 11, 13, 8, true);
				roof(x, 16, z, 17, 17, 8, false);
				hall(x, 19, z, 8, 8, 9, 8, false);
				roof(x, 30, z, 13, 13, 8, true);
			}
		}
	}
}
