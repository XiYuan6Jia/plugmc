package com.xiyuan.plugmc.hub;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

import static org.bukkit.Material.*;

/** 以主城地坪为零点。先在内存排好最终方块，重叠的屋面和梁柱只写入世界一次。 */
final class CityPlan {
	static final int PLAZA = 122;
	static final int EDGE = 150;
	static final int HEIGHT = 80;
	static final int[] SIDES = {-1, 1};
	private static final int SIZE = EDGE * 2 + 1;
	private final Material[][] columns = new Material[SIZE * SIZE][];
	final List<Sign> signs = new ArrayList<>();
	record Sign(int x, int y, int z, int yaw, String words, float scale) {
		void backing(Placement out) {
			int width = (int) Math.ceil(words.length() * scale * .095);
			for (int dx = -width - 1; dx <= width + 1; dx++)
				for (int dy = -1; dy <= 1; dy++)
					out.put(x + dx, y + dy, z, Math.abs(dx) > width ? GOLD_BLOCK : POLISHED_BLACKSTONE);
		}
	}

	@FunctionalInterface
	interface Placement {
		void put(int x, int h, int z, Material material);
	}

	static final Sign BELL_SOUTH = new Sign(0, 12, 73, 0, "鸣 钟 阁", 5);
	static final Sign BELL_NORTH = new Sign(0, 12, 43, 180, "鸣 钟 阁", 5);

	CityPlan() {
		CityGardens gardens = new CityGardens(this);
		gardens.paving();
		CityRoofs roofs = new CityRoofs(this);
		roofs.enclosure();
		roofs.palace();
		roofs.gate(0, -34, "岁 华 长 安", 0);
		roofs.gate(0, 108, "万 家 灯 火", 180);
		for (int s : SIDES) {
			roofs.pagoda(s * 57, -58, 6);
			roofs.pagoda(s * 97, 88, 4);
			roofs.tradingHall(s * 77, -21, s < 0 ? "西 市 · 万 宝 行" : "东 市 · 游 艺 楼");
			gardens.lake(s * 53, 63);
			gardens.lake(s * 103, -78);
		}
		roofs.streets();
		roofs.bellTower();
		gardens.festival();
	}

	void put(int x, int h, int z, Material material) {
		if (Math.abs(x) > EDGE || Math.abs(z) > EDGE || h < -3 || h > HEIGHT)
			throw new IllegalArgumentException(x + "," + h + "," + z);
		int key = (z + EDGE) * SIZE + x + EDGE;
		if (columns[key] == null) columns[key] = new Material[HEIGHT + 4];
		columns[key][h + 3] = material;
	}

	Material at(int x, int h, int z) {
		var col = columns[(z + EDGE) * SIZE + x + EDGE];
		return col == null ? null : col[h + 3];
	}

	void box(int x1, int h1, int z1, int x2, int h2, int z2, Material m) {
		for (int x = x1; x <= x2; x++)
			for (int z = z1; z <= z2; z++)
				for (int y = h1; y <= h2; y++) put(x, y, z, m);
	}

	void plaque(int x, int h, int z, int yaw, String label, float size) {
		plaque(new Sign(x, h, z, yaw, label, size));
	}

	void plaque(Sign sign) {
		sign.backing(this::put);
		signs.add(sign);
	}

	void column(int x, int h, int z, int top, int radius) {
		for (int y = h; y <= top; y++) {
			int r = radius + (radius > 0 && (y == h || y == top) ? 1 : 0);
			Material m = y == h ? CHISELED_DEEPSLATE : y == h + 1 || y == top - 2 ? GOLD_BLOCK
				: y == top ? DARK_PRISMARINE : y == top - 1 ? WARPED_PLANKS : RED_CONCRETE;
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (r == 2 && Math.abs(dx) + Math.abs(dz) == 4) continue;
					put(x + dx, y, z + dz, m == RED_CONCRETE && radius > 0 && dx * dz != 0 ? STRIPPED_MANGROVE_WOOD : m);
				}
			}
		}
	}

	/** 圆鼓红纱宫灯。h 为挂钩，灯身分八瓣，中央藏光，下面接金座与红穗。 */
	void lantern(int x, int h, int z, int r) {
		put(x, h, z, DARK_OAK_FENCE);
		int center = h - r - 2;
		for (int y = -r - 1; y <= r + 1; y++) {
			int ring = Math.abs(y) > r ? Math.max(0, r - 1) : r;
			for (int i = -ring; i <= ring; i++) {
				for (int j = -ring; j <= ring; j++) {
					double d = Math.hypot(i, j);
					if (d > ring + .28) continue;
					boolean rib = r > 1 && (i == 0 || j == 0 || Math.abs(i) == Math.abs(j));
					Material m = Math.abs(y) > r ? GOLD_BLOCK : d < r - .76 ? SHROOMLIGHT
						: rib ? RED_CONCRETE : Math.abs(y) == r ? RED_WOOL : RED_STAINED_GLASS;
					put(x + i, center + y, z + j, m);
				}
			}
		}
		for (int k = 1; k <= r + 1; k++)
			put(x, center - r - 1 - k, z, k == r + 1 ? RED_NETHER_BRICK_WALL : CRIMSON_FENCE);
	}

	void pendant(int x, int h, int z) {
		put(x, h, z, DARK_OAK_FENCE);
		put(x, h - 1, z, RED_CONCRETE);
		put(x, h - 2, z, SHROOMLIGHT);
		put(x, h - 3, z, RED_STAINED_GLASS);
		put(x, h - 4, z, CRIMSON_FENCE);
	}
}
