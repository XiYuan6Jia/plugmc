package com.xiyuan.plugmc.hub;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static org.bukkit.Material.*;

/** 新城只在本服明确启用后建造一次。世界标记随区块存档，后续启服不重铺。 */
final class GrandCity {
	static final int COURSE_EDGE = 278;
	static final NamespacedKey KEY = new NamespacedKey("hub", "grand_city");
	private static final String SIGN = "plugmc_city_sign";
	private final HubPlugin plugin;
	private final World world;
	private final int floor;
	private final FestivalCrowd crowd;
	private final KoiGarden garden;

	GrandCity(HubPlugin plugin) {
		this.plugin = plugin;
		world = plugin.hubWorld().world();
		floor = plugin.settings().floorY();
		crowd = new FestivalCrowd(world, floor);
		garden = new KoiGarden(plugin, world);
	}

	boolean install() {
		world.setTime(14000);
		var version = world.getPersistentDataContainer().get(KEY, PersistentDataType.INTEGER);
		if (version != null) {
			if (version == 1) {
				// 旧城只补南匾，保留其余建筑和展示实体。
				var south = CityPlan.BELL_SOUTH;
				south.backing((x, y, z, m) -> world.getBlockAt(x, floor + y, z).setType(m, false));
				if (signCount(south) == 0) plaque(south);
				finishEntrance();
			}
			return false;
		}
		if (!world.getName().equals("hub") || floor != 64 || plugin.settings().radius() != 24)
			throw new IllegalStateException("新城仅适配 hub 原点 Y64 的测试服布局");
		long begin = System.currentTimeMillis();
		CityPlan plan = new CityPlan();
		var data = new EnumMap<Material, BlockData>(Material.class);
		int removed = clearLegacySigns();
		int placed = 0;
		// 按区块逐列处理。旧城实测边界为 x -58..121，z -43..62，y 63..76。
		for (int cx = -10; cx <= 9; cx++) {
			for (int cz = -10; cz <= 9; cz++) {
				var chunk = world.getChunkAt(cx, cz);
				for (int u = 0; u < 16; u++) {
					for (int v = 0; v < 16; v++) {
						int x = (cx << 4) + u, z = (cz << 4) + v;
						if (Math.abs(x) > CityPlan.EDGE || Math.abs(z) > CityPlan.EDGE) continue;
						boolean legacy = x >= -58 && x <= 121 && z >= -43 && z <= 62;
						for (int h = -3; h <= CityPlan.HEIGHT; h++) {
							Material m = plan.at(x, h, z);
							if (m == null && (!legacy || h < -1 || h > 12)) continue;
							var b = chunk.getBlock(u, floor + h, v);
							if (m == null) {
								if (!b.isEmpty()) b.setType(AIR, false);
							} else {
								b.setBlockData(data.computeIfAbsent(m, GrandCity::data), false);
								placed++;
							}
						}
					}
				}
			}
		}
		for (var sign : plan.signs) plaque(sign);
		finishEntrance();
		plugin.getLogger().info("岁华城建成，铺设 " + placed + " 格，匾额 " + plan.signs.size()
			+ " 块，清理旧展示 " + removed + " 个，用时 " + (System.currentTimeMillis() - begin) + " ms");
		return true;
	}

	private void finishEntrance() {
		HubConfig old = plugin.settings();
		if (old.spawnX() == .5 && old.spawnY() == 65 && old.spawnZ() == 8.5
				&& old.spawnYaw() == 180 && old.spawnPitch() == 0) {
			Location entry = new Location(world, .422, floor + 1, 127.102, -179.2f, -8.8f);
			if (!safe(entry)) {
				plugin.getLogger().warning("南门入口受阻，继续使用原主城落点");
				return;
			}
			plugin.setHubSpawn(entry);
		}
		world.getPersistentDataContainer().set(KEY, PersistentDataType.INTEGER, 2);
	}

	private boolean safe(Location at) {
		var feet = at.getBlock();
		return feet.getRelative(0, -1, 0).getType().isSolid() && feet.isPassable()
			&& feet.getRelative(0, 1, 0).isPassable();
	}

	private static BlockData data(Material m) {
		var value = m.createBlockData();
		if (value instanceof Leaves leaves) leaves.setPersistent(true);
		return value;
	}

	private int clearLegacySigns() {
		int removed = 0;
		for (int cx = -4; cx <= 7; cx++) {
			for (int cz = -3; cz <= 3; cz++) {
				for (var entity : world.getChunkAt(cx, cz).getEntities()) {
					var loc = entity.getLocation();
					int x = loc.getBlockX(), z = loc.getBlockZ();
					var tags = entity.getScoreboardTags();
					boolean old = tags.contains("plugmc_newyear_plaque") || tags.contains(ParkourBoard.BOARD_TAG)
						|| tags.contains("plugmc_bazaar") || tags.contains(SIGN)
						|| entity instanceof TextDisplay && (
							(z == -40 && (x == -14 || x == 0 || x == 14))
							|| x == 0 && (z == 0 || z == 11)
							|| z == 0 && (x == 34 || x == 118));
					if (old) {
						entity.remove();
						removed++;
					}
				}
			}
		}
		return removed;
	}

	private Location signPosition(CityPlan.Sign sign) {
		double dz = sign.yaw() == 0 ? .54 : -.54;
		double height = sign.scale() * .13 * sign.words().lines().count();
		return new Location(world, sign.x() + .5, floor + sign.y() + .5 - height,
			sign.z() + .5 + dz, sign.yaw(), 0);
	}

	private int signCount(CityPlan.Sign sign) {
		var at = signPosition(sign);
		int count = 0;
		for (var e : at.getChunk().getEntities()) {
			if (e instanceof TextDisplay && e.getScoreboardTags().contains(SIGN)
					&& e.getLocation().distanceSquared(at) < .01) count++;
		}
		return count;
	}

	private void plaque(CityPlan.Sign sign) {
		world.spawn(signPosition(sign), TextDisplay.class, text -> {
			text.addScoreboardTag(SIGN);
			text.text(Component.text(sign.words(), TextColor.color(0xffdf88)));
			text.setBrightness(new Display.Brightness(15, 15));
			text.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
			text.setShadowed(true);
			text.setViewRange(2);
			text.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(sign.scale()), new AxisAngle4f()));
		});
	}

	void start() {
		garden.start();
		plugin.getServer().getPluginManager().registerEvents(crowd, plugin);
		plugin.getServer().getScheduler().runTaskTimer(plugin, crowd::tick, 30, 40);
		plugin.getServer().getScheduler().runTaskTimer(plugin, crowd::animate, 32, 2);
	}

	void stop() {
		garden.close();
		crowd.clear();
	}

	enum Stop {
		PLAZA("灯市", 0, 8, 180), PALACE("承天殿", 0, -57, 180),
		MARKET("西市商街", -77, -4, 180), GAMES("游艺楼", 77, -4, 180),
		GARDEN("花桥", 53, 42, 0), BELL_TOWER("钟阁", 0, 39, 0), OVERLOOK("登楼", 0, 41, 180),
		RIDDLE("入口谜灯", -14, 6, 90), WEST_LAMP("西市谜灯", -42, 6, 90), BRIDGE_LAMP("桥头谜灯", -50, 42, 0),
		FORTUNE("茶楼签筒", 55, 14, 0),
		PHOTO("合影区", 7, 33, 180),
		WISH("许愿树", -31, 35, 0),
		SPRING(KoiPond.SPRING), GOLDEN(KoiPond.GOLDEN), MOON(KoiPond.MOON), JADE(KoiPond.JADE);

		Stop(KoiPond pond) {
			this(pond.title, pond.x, pond.bank() - Integer.signum(pond.z) * 2, pond.z > 0 ? 0 : 180);
		}

		int height() {
			return this == OVERLOOK ? 22 : 0;
		}

		final String title;
		final int x, z, yaw;

		Stop(String title, int x, int z, int yaw) {
			this.title = title;
			this.x = x;
			this.z = z;
			this.yaw = yaw;
		}
	}

	static void guide(Player player) {
		Component line = HubText.component("&6岁华城 &8·");
		for (var dest : Stop.values()) {
			line = line.append(HubText.component(" &e[" + dest.title + "]")
				.clickEvent(ClickEvent.runCommand("hub visit " + dest.name())));
		}
		player.sendMessage(line);
		if (!player.getAllowFlight()) player.sendActionBar(HubText.component("&6登高观景 &8· &f连按两次跳跃向前弹射，抬头跳得更高"));
	}

	Location landing(Stop dest) {
		int y = floor + dest.height();
		if (!world.getBlockAt(dest.x, y, dest.z).getType().isSolid()
			|| !world.getBlockAt(dest.x, y + 1, dest.z).isPassable()
			|| !world.getBlockAt(dest.x, y + 2, dest.z).isPassable()) return null;
		return new Location(world, dest.x + .5, y + 1, dest.z + .5, dest.yaw, dest == Stop.OVERLOOK ? 10 : -12);
	}

	void visit(Player player, String name) {
		for (var dest : Stop.values()) {
			if (!dest.name().equalsIgnoreCase(name)) continue;
			if (player.getWorld() != world) plugin.teleports().request(player, dest);
			else {
				var target = landing(dest);
				if (target != null) player.teleport(target);
				else player.sendMessage(HubText.component("&e落脚点被遮挡，请换个地点。"));
				guide(player);
			}
			return;
		}
		guide(player);
	}

	List<String> check() {
		var lines = new ArrayList<String>();
		lines.add("&6岁华城 · 245×245 露天广场 · 外郭 301×301");
		verify(lines, "花心", 0, 0, 0, OCHRE_FROGLIGHT);
		verify(lines, "承天殿正脊", 0, 48, -94, POLISHED_BLACKSTONE_BRICKS);
		verify(lines, "双塔金顶", 57, 76, -58, GOLD_BLOCK);
		verify(lines, "西市廊柱", -107, 1, 1, CHISELED_DEEPSLATE);
		verify(lines, "东市柜台", 77, 1, -21, LODESTONE);
		verify(lines, "钟阁", 0, 2, 58, BELL);
		var entry = plugin.hubWorld().spawn(plugin.settings());
		lines.add((safe(entry) ? "&a✔ " : "&c✘ ") + "主城落点 " + entry.getX() + "," + entry.getY() + "," + entry.getZ());
		for (var sign : List.of(CityPlan.BELL_SOUTH, CityPlan.BELL_NORTH)) {
			int count = signCount(sign);
			boolean backed = world.getBlockAt(sign.x(), floor + sign.y(), sign.z()).getType() == POLISHED_BLACKSTONE;
			lines.add((count == 1 && backed ? "&a✔ " : "&c✘ ") + "鸣钟阁" + (sign.yaw() == 0 ? "南" : "北") + "匾 ×" + count);
		}
		verify(lines, "花桥", 53, 4, 63, STRIPPED_DARK_OAK_WOOD);
		for (int s : CityPlan.SIDES) {
			verify(lines, "外郭", 150 * s, 3, 0, POLISHED_BLACKSTONE_BRICKS);
			verify(lines, "广场边缘", 0, 0, 122 * s, POLISHED_BLACKSTONE_BRICKS);
		}
		int pass = 0;
		for (Stop dest : Stop.values()) {
			if (landing(dest) != null) pass++;
		}
		lines.add((pass == Stop.values().length ? "&a✔ " : "&c✘ ") + "城内落脚点 " + pass + "/" + Stop.values().length);
		lines.add(crowd.check());
		lines.add(garden.status());
		return lines;
	}

	private void verify(List<String> lines, String title, int x, int h, int z, Material expected) {
		var actual = world.getBlockAt(x, floor + h, z).getType();
		lines.add((actual == expected ? "&a✔ " : "&c✘ ") + title + " (" + x + "," + (floor + h) + "," + z + " " + actual + ")");
	}
}
