package com.xiyuan.plugmc.hub;

import org.bukkit.Material;

import static com.xiyuan.plugmc.hub.CityPlan.SIDES;
import static org.bukkit.Material.*;

final class CityGardens {
	private final CityPlan p;

	CityGardens(CityPlan plan) {
		p = plan;
	}

	void paving() {
		for (int x = -CityPlan.EDGE; x <= CityPlan.EDGE; x++) {
			for (int z = -CityPlan.EDGE; z <= CityPlan.EDGE; z++) {
				int a = Math.max(Math.abs(x), Math.abs(z)), b = Math.min(Math.abs(x), Math.abs(z));
				int u = Math.abs(x) % 12, v = Math.abs(z) % 12;
				Material m = a > CityPlan.PLAZA ? u == 0 || v == 0 ? DARK_OAK_PLANKS : SPRUCE_PLANKS
					: a >= 119 ? a == 121 ? WAXED_CUT_COPPER : POLISHED_BLACKSTONE_BRICKS
					: u == 0 || v == 0 ? POLISHED_DEEPSLATE
					: (u == 1 || u == 11) && (v == 1 || v == 11) ? CHISELED_STONE_BRICKS
					: (x + z) % 4 == 0 ? ANDESITE : POLISHED_ANDESITE;
				if (u == 0 && v == 0) m = OCHRE_FROGLIGHT;
				if (b <= 9 && a < 119) {
					m = switch (b) {
						case 9 -> POLISHED_BLACKSTONE_BRICKS;
						case 8 -> a % 6 == 0 ? OCHRE_FROGLIGHT : YELLOW_TERRACOTTA;
						case 7, 6 -> RED_NETHER_BRICKS;
						case 5 -> POLISHED_BLACKSTONE;
						default -> (a + b) % 7 == 0 ? RED_CONCRETE : RED_WOOL;
					};
				}
				double r = Math.hypot(x, z);
				if (r < 21) m = medallion(x, z, r);
				p.put(x, 0, z, m);
			}
		}
	}

	private Material medallion(int x, int z, double r) {
		double wave = Math.cos(8 * Math.atan2(z, x));
		if (r >= 20) return POLISHED_BLACKSTONE;
		if (r >= 19) return wave > .87 ? OCHRE_FROGLIGHT : GOLD_BLOCK;
		if (r >= 17) return DARK_PRISMARINE;
		if (r >= 16) return YELLOW_TERRACOTTA;
		if (r <= 2) return OCHRE_FROGLIGHT;
		if (r < 4) return GOLD_BLOCK;
		double edge = r - (10 + 5 * wave);
		return Math.abs(edge) < 1 ? GOLD_BLOCK : edge < 0 ? RED_CONCRETE : RED_NETHER_BRICKS;
	}

	// 池底不通虚空。水面齐地，纵向拱桥两端用半砖过渡。
	void lake(int x, int z) {
		for (int i = -24; i <= 24; i++) {
			for (int j = -18; j <= 18; j++) {
				double r = Math.hypot(i / 24.0, j / 18.0);
				if (r > 1) continue;
				p.put(x + i, -1, z + j, (i*i + j*j) % 31 == 0 ? SEA_LANTERN : PRISMARINE);
				p.put(x + i, 0, z + j, r > .91 ? POLISHED_DEEPSLATE : WATER);
				if (r < .88 && Math.abs(i) > 5 && Math.floorMod(i * 37 + j * 23, 53) == 0)
					p.put(x + i, 1, z + j, LILY_PAD);
			}
		}
		for (int j = -18; j <= 18; j++) {
			int steps = Math.min(8, 18 - Math.abs(j));
			int y = steps / 2;
			p.box(x - 3, y, z + j, x + 3, y, z + j, STRIPPED_DARK_OAK_WOOD);
			if (steps % 2 != 0) p.box(x - 3, y + 1, z + j, x + 3, y + 1, z + j, MANGROVE_SLAB);
			for (int s : SIDES) {
				p.box(x + 3 * s, y + 1, z + j, x + 3 * s, y + 1, z + j, RED_CONCRETE);
				if (j % 6 == 0) {
					p.box(x + 3 * s, 0, z + j, x + 3 * s, y + 2, z + j, STRIPPED_MANGROVE_WOOD);
					p.put(x + 3 * s, y + 3, z + j, OCHRE_FROGLIGHT);
				}
			}
		}
		for (int s : SIDES) {
			tree(x + s * 20, z + 14, s, true);
			tree(x + s * 21, z - 13, -s, false);
		}
	}

	// 主干分出高低不同的斜枝，冠层由多团不等大的叶簇组成。
	private void tree(int x, int z, int lean, boolean blossom) {
		Material trunk = blossom ? CHERRY_WOOD : DARK_OAK_WOOD;
		Material leaf = blossom ? CHERRY_LEAVES : FLOWERING_AZALEA_LEAVES;
		for (int i = -4; i <= 4; i++) {
			for (int j = -4; j <= 4; j++) {
				double r = Math.hypot(i, j);
				if (r <= 4) p.put(x + i, 1, z + j, r >= 3.4 ? POLISHED_BLACKSTONE_BRICK_SLAB : MOSS_BLOCK);
				if (r < 3 && (i * i + j) % 3 == 0) p.put(x + i, 2, z + j, blossom ? RED_TULIP : ALLIUM);
			}
		}
		p.box(x - 1, 2, z, x, 9, z + 1, trunk);
		for (int branch = 0; branch < 5; branch++) {
			double theta = branch * 2.4 + lean;
			int h = branch == 0 ? 15 : 8 + branch;
			int dx = (int) Math.round(Math.cos(theta) * (branch == 0 ? 2 : 5));
			int dz = (int) Math.round(Math.sin(theta) * (branch == 0 ? 2 : 5));
			for (int n = 0; n <= 6; n++) {
				p.box(x + dx * n / 6, h - 6 + n, z + dz * n / 6, x + dx * n / 6, h - 5 + n, z + dz * n / 6, trunk);
			}
			for (int i = -5; i <= 5; i++) {
				for (int j = -5; j <= 5; j++) {
					int variation = Math.floorMod(x * i + z * j + branch, 7);
					for (int y = -2; y <= 3; y++) {
						if (i*i + j*j + 3*y*y + variation < 26)
							p.put(x + dx + i, h + y, z + dz + j, leaf);
					}
				}
			}
			p.put(x + dx, h - 1, z + dz, SHROOMLIGHT);
		}
	}

	void festival() {
		for (int s : SIDES) {
			// 灯市两侧挂灯，中央的焰火观赏方向保持清空。
			for (int x : new int[]{17 * s, 45 * s}) {
				for (int z = -24; z <= 36; z += 20)
					p.column(x, 1, z, 18, 0);
				for (int z = -24; z <= 36; z++) {
					int d = Math.abs((z + 24) % 20 - 10);
					int y = 15 + (d * d) / 25;
					p.put(x, y, z, STRIPPED_DARK_OAK_WOOD);
					if (d == 10) p.put(x, y - 1, z, GOLD_BLOCK);
					if (d == 0) p.lantern(x, y - 1, z, 2);
					if (d == 6) p.lantern(x, y - 1, z, 1);
				}
			}
			for (int u : new int[]{25, 38}) {
				stand(s * u, -14, 1, u == 25, s < 0);
				stand(s * u, 21, -1, u != 25, s > 0);
			}
			for (int z : new int[]{-115, -97, -79, -53, -39, 41, 86, 104, 119})
				tree(s * (z < -70 ? 56 : 31), z, s, z % 2 != 0);
			for (int z : new int[]{-108, -49, -29, -9, 11, 31, 52, 74, 96, 115})
				tree(s * 117, z, -s, z % 3 != 0);
			for (int x : new int[]{51, 71, 91}) tree(s * x, 112, s, true);
			for (int z : new int[]{-58, -45, 33, 83, 95, 118}) {
				int x = s * 13;
				p.column(x, 1, z, 13, 0);
				p.box(x - 3, 13, z, x + 3, 13, z, STRIPPED_DARK_OAK_WOOD);
				p.lantern(x - s * 3, 12, z, 1);
			}
		}
	}

	private void stand(int x, int z, int front, boolean flowers, boolean alt) {
		for (int s : SIDES) {
			for (int t : SIDES) p.column(x + 4 * s, 1, z + 2 * t, 6, 0);
			p.pendant(x + s * 4, 6, z + front * 3);
		}
		for (int i = -5; i <= 5; i++) {
			for (int j = -3; j <= 3; j++) {
				int h = 7 + (3 - Math.abs(j)) / 2;
				p.put(x + i, h, z + j, (i + 6) % 3 == 0 ? WHITE_WOOL : flowers ? PINK_WOOL : RED_WOOL);
			}
		}
		p.box(x - 3, 1, z + 2 * front, x + 3, 1, z + 2 * front, SPRUCE_PLANKS);
		p.box(x - 3, 1, z - 2 * front, x + 3, 2, z - 2 * front, DARK_OAK_PLANKS);
		Material[] goods = flowers ? new Material[]{POTTED_ALLIUM, POTTED_POPPY, POTTED_BLUE_ORCHID, POTTED_RED_TULIP}
			: new Material[]{PUMPKIN, MELON, HAY_BLOCK, HONEYCOMB_BLOCK};
		for (int i = 0; i < 4; i++) {
			p.put(x - 3 + i * 2, 2, z + 2 * front, goods[i]);
			p.put(x - 3 + i * 2, 3, z - 2 * front, goods[3 - i]);
		}
		p.plaque(x, 5, z + 3 * front, front > 0 ? 0 : 180,
			flowers ? (alt ? "迎 春 花 市" : "梅 兰 花 坞") : (alt ? "桂 花 糕" : "糖 葫 芦"), 2.4f);
	}
}
