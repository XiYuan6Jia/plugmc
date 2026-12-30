package com.xiyuan.plugmc.newyear;

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.bukkit.Material.*;

/** 四条街各用局部坐标作图。u 沿街面向右，d 从泉心向外，h 为距地板的高度。 */
final class LanternMarket {
	record Pos(int x, int h, int z) {}
	record Plaque(double x, double h, double z, int yaw, String text, float scale) {}
	final Map<Pos, Material> blocks = new LinkedHashMap<>();
	final List<Plaque> plaques = new ArrayList<>();
	private static final String[] GATES = {"瑞 雪 迎 春", "紫 气 东 来", "岁 岁 平 安", "灯 火 万 家"};
	private static final String[] SHOPS = {"梅 影 茶 楼", "瑞 雪 糕 团", "春 风 书 局", "金 玉 满 堂",
		"千 盏 灯 坊", "四 季 花 铺", "云 锦 绸 庄", "五 谷 丰 登"};
	private static final Material[][] WARES = {
		{FLOWER_POT, POTTED_FERN, FLOWER_POT}, {HONEYCOMB_BLOCK, PUMPKIN, HONEYCOMB_BLOCK},
		{BOOKSHELF, CHISELED_BOOKSHELF, BOOKSHELF}, {AMETHYST_CLUSTER, GOLD_BLOCK, EMERALD_BLOCK},
		{LANTERN, SHROOMLIGHT, LANTERN}, {POTTED_POPPY, POTTED_ALLIUM, POTTED_RED_TULIP},
		{RED_WOOL, ORANGE_WOOL, PINK_WOOL}, {MELON, HAY_BLOCK, PUMPKIN}
	};
	private int side;

	LanternMarket() {
		court();
		for (side = 0; side < 4; side++) {
			gate();
			shop(-1, side * 2);
			shop(1, side * 2 + 1);
			lantern(7, 7);
			tree();
			garland();
		}
	}

	static BlockData data(Material material) {
		BlockData data = material.createBlockData();
		if (data instanceof Leaves leaves) leaves.setPersistent(true);
		return data;
	}

	private Pos rotate(int u, int h, int d) {
		return switch (side) {
			case 0 -> new Pos(u, h, -d);
			case 1 -> new Pos(d, h, u);
			case 2 -> new Pos(-u, h, d);
			default -> new Pos(-d, h, -u);
		};
	}

	private void put(int u, int h, int d, Material m) {
		blocks.put(rotate(u, h, d), m);
	}

	private void sign(int u, int h, int d, String label, float size) {
		Pos p = rotate(u, h, d);
		Pos normal = rotate(0, 0, -1);
		plaques.add(new Plaque(p.x + .5 + normal.x * .53, h + .5 - .13 * size,
			p.z + .5 + normal.z * .53, side * 90, label, size));
	}

	private void court() {
		for (int x = -23; x <= 23; x++) {
			for (int z = -23; z <= 23; z++) {
				int a = Math.max(Math.abs(x), Math.abs(z));
				int b = Math.min(Math.abs(x), Math.abs(z));
				// 八角敞井，保留角柱上方的横梁
				if (a <= 15 && a + b <= 21) {
					put(x, 11, z, AIR);
				} else {
					put(x, 11, z, a == 16 || a + b == 22 ? STRIPPED_DARK_OAK_WOOD : DARK_OAK_PLANKS);
				}
				if (a <= 6 && a + b <= 9) continue;
				// 小游戏插件启动时会铺设北门中央三格宽的石英通道。
				if (Math.abs(x) <= 1 && z <= -20) continue;
				int r = Math.max(a, a + b - 4);
				Material tile = switch (r) {
					case 7 -> b == 0 || a == b ? OCHRE_FROGLIGHT : POLISHED_BLACKSTONE_BRICKS;
					case 8 -> RED_CONCRETE;
					case 9 -> b == 0 || a == b ? GOLD_BLOCK : CHISELED_STONE_BRICKS;
					default -> b < 2 ? RED_CONCRETE : b == 2 ? (a % 4 == 0 ? OCHRE_FROGLIGHT : YELLOW_TERRACOTTA)
						: b == 3 || a % 6 == 0 || b % 6 == 0 ? POLISHED_DEEPSLATE
						: (a + b) % 5 == 0 ? STONE_BRICKS : POLISHED_ANDESITE;
				};
				put(x, 0, z, tile);
			}
		}
	}

	private void gate() {
		for (int s : new int[]{-1, 1}) {
			int x = s * 5;
			for (int y = 1; y <= 8; y++) {
				put(x, y, 21, switch (y) {
					case 1 -> CHISELED_DEEPSLATE;
					case 2, 7 -> GOLD_BLOCK;
					default -> RED_CONCRETE;
				});
			}
			for (int i = -1; i <= 1; i++) {
				put(x + i, 7, 21, MANGROVE_PLANKS);
				put(x + i, 8, 20, WARPED_PLANKS);
			}
			put(x, 7, 20, OCHRE_FROGLIGHT);
			put(x, 6, 20, RED_GLAZED_TERRACOTTA);
			put(x, 5, 20, RED_CONCRETE);
			put(x, 4, 20, RED_CONCRETE);
			put(x, 3, 20, RED_CONCRETE);
			put(x, 2, 20, GOLD_BLOCK);
			sign(x, 4, 20, s < 0 ? "花\n开\n富\n贵" : "竹\n报\n平\n安", 1.9f);
		}
		for (int u = -7; u <= 7; u++) {
			int edge = Math.abs(u);
			put(u, 8, 21, STRIPPED_MANGROVE_WOOD);
			if (edge <= 4) put(u, 7, 21, edge == 4 ? GOLD_BLOCK : WARPED_PLANKS);
			int rise = edge >= 7 ? 2 : edge >= 5 ? 1 : 0;
			for (int d = 19; d <= 23; d++) {
				int slope = 2 - Math.abs(21 - d);
				put(u, Math.min(11, 9 + rise + slope), d,
					edge == 7 || d == 21 ? POLISHED_BLACKSTONE : slope == 0 ? DEEPSLATE_TILE_SLAB : DEEPSLATE_TILES);
				if (slope > 0) put(u, 9, d, DEEPSLATE_TILES);
			}
			if (edge == 6) put(u, 9, 19, GOLD_BLOCK);
		}
		sign(0, 7, 21, GATES[side], 3.3f);
	}

	// 两层店面，暖窗、斗拱、双檐，柜台留侧面通道。
	private void shop(int s, int index) {
		int mid = s * 13;
		for (int i = -5; i <= 5; i++) {
			int u = mid + i;
			int a = Math.abs(i);
			boolean post = a == 5 || a == 2;
			for (int h = 1; h <= 9; h++) {
				Material front = post ? (h == 1 ? CHISELED_STONE_BRICKS : STRIPPED_MANGROVE_WOOD)
					: h == 1 || h == 5 || h == 9 ? DARK_OAK_PLANKS
					: h == 2 || h == 4 || h == 6 ? MANGROVE_PLANKS
					: i % 2 == 0 ? DARK_OAK_FENCE : YELLOW_STAINED_GLASS;
				put(u, h, 21, front);
				if (!post && (h == 3 || h == 7 || h == 8)) put(u, h, 22, OCHRE_FROGLIGHT);
			}
			put(u, 5, 20, a < 3 ? WARPED_PLANKS : RED_CONCRETE);
			put(u, 6, 20, DEEPSLATE_TILES);
			put(u, 6 + (a == 5 ? 1 : 0), 19, DEEPSLATE_TILE_SLAB);
			put(u, 9, 20, a == 5 ? GOLD_BLOCK : MANGROVE_PLANKS);
			put(u, 10, 20, DEEPSLATE_TILES);
			put(u, 9 + (a >= 4 ? 1 : 0), 19, DEEPSLATE_TILE_SLAB);
			if (a <= 3) put(u, 1, 19, a == 3 ? POLISHED_BLACKSTONE_BRICKS : SPRUCE_PLANKS);
			if (a == 3) {
				put(u, 2, 19, LANTERN);
				put(u, 4, 20, SHROOMLIGHT);
				put(u, 3, 20, RED_STAINED_GLASS);
			}
			if (a <= 2 && i % 2 == 0) put(u, 2, 19, WARES[index][i / 2 + 1]);
		}
		sign(mid, 5, 20, SHOPS[index], 2.45f);
	}

	// 八棱宫灯，透光红纱、金盖与垂穗
	private void lantern(int u, int d) {
		for (int i = -1; i <= 1; i++) {
			for (int j = -1; j <= 1; j++) {
				int r = Math.abs(i) + Math.abs(j);
				for (int h = 6; h <= 8; h++) {
					put(u + i, h, d + j, r == 0 ? SHROOMLIGHT : r == 2 ? RED_CONCRETE
						: h == 7 ? RED_STAINED_GLASS : RED_WOOL);
				}
				if (r <= 1) {
					put(u + i, 9, d + j, r == 0 ? GOLD_BLOCK : DARK_OAK_SLAB);
					put(u + i, 5, d + j, r == 0 ? GOLD_BLOCK : RED_NETHER_BRICK_SLAB);
				}
			}
		}
		put(u, 4, d, CRIMSON_FENCE);
		put(u, 3, d, RED_NETHER_BRICK_WALL);
		put(u, 10, d, DARK_OAK_FENCE);
		for (int i = 7; i <= 12; i++) {
			put(i, 11, d, STRIPPED_DARK_OAK_WOOD);
			put(12, 11, i, STRIPPED_DARK_OAK_WOOD);
		}
		sign(u, 7, d - 1, "福", 3.2f);
	}

	private void garland() {
		for (int i = -12; i <= 12; i++) {
			int h = 9 + (Math.abs(i) >= 8 ? 1 : 0);
			put(i, h, 12, DARK_OAK_SLAB);
			if (i % 3 != 0 || Math.abs(i) == 12) continue;
			put(i, h - 1, 12, SHROOMLIGHT);
			put(i, h - 2, 12, RED_CONCRETE);
			put(i, h - 3, 12, RED_STAINED_GLASS);
			put(i, h - 4, 12, CRIMSON_FENCE);
		}
		for (int h = 2; h <= 10; h++) put(12, h, 12, h % 5 == 0 ? GOLD_BLOCK : RED_CONCRETE);
	}

	private void tree() {
		for (int u = 14; u <= 16; u++) {
			for (int d = 14; d <= 16; d++) {
				put(u, 1, d, u == 15 && d == 15 ? MOSS_BLOCK : POLISHED_BLACKSTONE_BRICK_SLAB);
			}
		}
		for (int y = 2; y <= 6; y++) put(15, y, 15, CHERRY_LOG);
		put(14, 5, 15, CHERRY_WOOD);
		put(16, 6, 15, CHERRY_WOOD);
		for (int i = -3; i <= 3; i++) {
			for (int j = -3; j <= 3; j++) {
				int r = i*i + j*j;
				if (r > 10) continue;
				int h = 7 - r / 6 + Integer.signum(i);
				put(15 + i, h, 15 + j, CHERRY_LEAVES);
				if (r <= 6) put(15 + i, h + 1, 15 + j, CHERRY_LEAVES);
				if (r == 5 && i > 0) put(15 + i, h - 1, 15 + j, SHROOMLIGHT);
			}
		}
	}
}
