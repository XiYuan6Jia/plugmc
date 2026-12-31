package com.xiyuan.plugmc.hub;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.xiyuan.plugmc.hub.FestivalMotion.*;
import static org.bukkit.Material.*;

/** 跨年两天的街景人偶。不创建玩家档案，不占摊位，区块卸载后由下一轮补回。 */
final class FestivalCrowd implements Listener {
	private static final String TAG = "plugmc_city_festival";
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final int[] COATS = {0xad2635, 0x407672, 0xd7762d, 0x49558d, 0x853e65, 0x426946, 0xa76737, 0xdcab51};
	record Guest(int x, int height, int z, float yaw, Material item, int color, FestivalMotion motion) {
		Guest(int x, int z, float yaw, Material item, int color) {
			this(x, 0, z, yaw, item, color, LOOK);
		}
		int range() {
			return motion == WALK ? 2 : 0;
		}

		int phase() {
			return Math.floorMod(x * 37 + z * 53, 719);
		}
	}
	private record Cell(int x, int y, int z) {
		static Cell of(LivingEntity model) {
			var at = model.getLocation();
			return new Cell(at.getBlockX(), at.getBlockY(), at.getBlockZ());
		}
	}

	private int ticks;
	private int removed;
	private final Map<Cell, Guest> routes = new HashMap<>();
	private final Map<Long, List<Guest>> districts = new HashMap<>();
	private final World world;
	private final int floor;
	private final Map<Guest, LivingEntity> living = new HashMap<>();
	private final List<Guest> scene = layout();

	FestivalCrowd(World world, int floor) {
		this.world = world;
		this.floor = floor;
		for (Guest g : scene) {
			long key = Chunk.getChunkKey(g.x >> 4, g.z >> 4);
			districts.computeIfAbsent(key, ignored -> new ArrayList<>()).add(g);
			// 整段步道对应同一个角色。原位空着时也不能补出第二个人。
			for (int z = g.z - g.range(); z <= g.z + g.range(); z++) {
				var cell = new Cell(g.x, floor + g.height + 1, z);
				if (z >> 4 != g.z >> 4 || routes.putIfAbsent(cell, g) != null)
					throw new IllegalArgumentException("人偶路线跨区块或重叠 " + cell);
			}
		}
	}

	static boolean active(LocalDate day) {
		return day.equals(LocalDate.of(2026, 12, 31)) || day.equals(LocalDate.of(2027, 1, 1));
	}

	static List<Guest> layout() {
		List<Guest> people = new ArrayList<>();
		for (int s : CityPlan.SIDES) {
			for (int dir : CityPlan.SIDES) {
				int z = dir > 0 ? -14 : 21;
				int yaw = dir > 0 ? 0 : 180;
				for (int offset : new int[]{25, 38}) {
					int x = s * offset;
					boolean flowers = (offset == 25) == (dir > 0);
					int tint = people.size() % COATS.length;
					people.add(new Guest(x, 0, z, yaw + s * 12, flowers ? PEONY : PUMPKIN_PIE, tint, offset == 25 ? OFFER : SHOW));
					people.add(new Guest(x - s, 0, z + 4 * dir, yaw + 180 + s * 14, EMERALD, (tint + 3) % 8, offset == 25 ? FestivalMotion.BOW : LOOK));
					if (offset == 25 || s != dir)
						people.add(new Guest(x + 2 * s, z + 5 * dir, yaw + 180 - s * 25, flowers ? SUNFLOWER : COOKIE, (tint + 5) % 8));
				}
			}
			// 灯市游人、进城客商与看景的同伴
			people.add(new Guest(s * 8, 0, 3, s * 112, LANTERN, s + 1, WAVE));
			people.add(new Guest(s * 6, 2, -s * 58, PINK_TULIP, s + 3));
			people.add(new Guest(s * 14, 0, -19, 164, PAPER, s + 5, WALK));
			people.add(new Guest(s * 7, -29, 180, BUNDLE, s + 4));
			people.add(new Guest(s * 12, 0, 27, -s * 33, FIREWORK_ROCKET, s + 6, WALK));
			people.add(new Guest(s * 22, 0, 4, s * 90, BREAD, s + 2, SHOW));
			people.add(new Guest(s * 46, -3, -s * 80, MAP, s + 4));
			people.add(new Guest(s * 10, 0, 49, -s * 35, LANTERN, s + 3, WAVE));
			// 南面两桥各两人，北面两桥各一人。桥中央留给通行。
			people.add(new Guest(55 * s, 4, 60, 0, LANTERN, s + 3, WALK));
			people.add(new Guest(51 * s, 4, 68, 90 * s, FISHING_ROD, s + 5, LOOK));
			people.add(new Guest(105 * s, 4, -76, -90 * s, FISHING_ROD, s + 2, LOOK));
			// 钟阁露台、四塔、东西市楼上和承天殿前廊。
			people.add(new Guest(5 * s, 22, 43, 160 * s, FIREWORK_ROCKET, s + 2, s > 0 ? SHOW : WAVE));
			people.add(new Guest(55 * s, 11, -49, 20 * s, LANTERN, s + 3, WAVE));
			people.add(new Guest(95 * s, 11, 79, 150 * s, SPYGLASS, s + 4, LOOK));
			people.add(new Guest(75 * s, 20, -14, 5 * s, MAP, s + 1, SHOW));
			people.add(new Guest(79 + 18 * s, 16, 11, 180, s > 0 ? ROSE_BUSH : POTION, s + 6, LOOK));
			people.add(new Guest(11 * s, 5, -76, 20 * s, LANTERN, s + 1, FestivalMotion.BOW));
			// 外街和两侧花园留白，每段步道只放一位。
			people.add(new Guest(80 * s, 0, 52, 0, BUNDLE, s + 4, WALK));
			people.add(new Guest(32 * s, 0, 93, -75 * s, PINK_TULIP, s + 6, LOOK));
			people.add(new Guest(73 * s, 0, -99, 0, BOOK, s + 2, WALK));
			people.add(new Guest(29 * s, 0, 112, 90 * s, LANTERN, s + 5, WAVE));
		}
		people.add(new Guest(-75, -15, 165, EMERALD, 7));
		people.add(new Guest(-98, -14, 194, GOLD_INGOT, 5));
		people.add(new Guest(-94, 6, 150, BUNDLE, 0));
		people.add(new Guest(-70, 16, 195, WHEAT, 4));
		people.add(new Guest(75, -16, 202, PAPER, 2));
		people.add(new Guest(59, 13, -30, GLASS_BOTTLE, 5));
		people.add(new Guest(95, 14, 20, CORNFLOWER, 3));
		people.add(new Guest(94, 16, 170, FLOWER_POT, 1));
		return List.copyOf(people);
	}

	void tick() {
		if (!active(LocalDate.now(ZONE))) {
			if (!living.isEmpty()) clear();
			return;
		}
		// 方块已加载时实体未必可见。只在实体就绪的区块核对，普通巡检不加载区块。
		Map<Guest, LivingEntity> found = new HashMap<>();
		for (Chunk chunk : world.getLoadedChunks()) {
			if (!districts.containsKey(chunk.getChunkKey()) || !chunk.isEntitiesLoaded()) continue;
			switch (chunk.getLoadLevel()) {
				case ENTITY_TICKING, TICKING, BORDER -> reconcile(chunk, found);
				default -> { }
			}
		}
		replaceCache(found);
	}

	private static boolean ours(org.bukkit.entity.Entity e) {
		return (e instanceof Mannequin || e instanceof ArmorStand) && e.getScoreboardTags().contains(TAG);
	}

	private void reconcile(Chunk chunk, Map<Guest, LivingEntity> found) {
		for (var entity : chunk.getEntities()) {
			if (!ours(entity) || entity.isDead()) continue;
			var model = (LivingEntity) entity;
			var guest = routes.get(Cell.of(model));
			if (guest == null || (guest.motion == LOOK) != (model instanceof Mannequin)) {
				model.remove();
				removed++;
				continue;
			}
			var other = found.putIfAbsent(guest, model);
			if (other == null || other.getUniqueId().equals(model.getUniqueId())) continue;
			// 优先保留正在驱动的实体。缓存已丢失时，优先接管离开原位的行人。
			var keep = living.get(guest);
			if (model.equals(keep) || (!other.equals(keep) && guest.motion == WALK
				&& other.getLocation().getBlockZ() == guest.z)) {
				other.remove();
				found.put(guest, model);
			} else {
				model.remove();
			}
			removed++;
		}
		for (Guest g : districts.get(chunk.getChunkKey())) {
			if (found.containsKey(g) || !fits(g)) continue;
			var at = new Location(world, g.x + .5, floor + g.height + 1, g.z + .5, g.yaw, 0);
			LivingEntity guest = g.motion == LOOK
				? world.spawn(at, Mannequin.class, m -> dress(m, g))
				: world.spawn(at, ArmorStand.class, m -> dress(m, g));
			if (guest.isValid()) found.put(g, guest);
		}
	}

	private void replaceCache(Map<Guest, LivingEntity> found) {
		living.clear();
		living.putAll(found);
	}

	private boolean fits(Guest g) {
		int range = g.range();
		int y = floor + g.height;
		for (int z = g.z - range; z <= g.z + range; z++) {
			if (!world.getBlockAt(g.x, y, z).getType().isSolid()
				|| !world.getBlockAt(g.x, y + 1, z).isEmpty()
				|| !world.getBlockAt(g.x, y + 2, z).isEmpty()) return false;
		}
		return true;
	}

	void animate() {
		if (living.isEmpty() || world.getPlayers().isEmpty()) return;
		ticks += 2;
		for (var entry : living.entrySet()) {
			var m = entry.getValue();
			if (!m.isValid() || m.getTrackedBy().isEmpty()) continue;
			Guest g = entry.getKey();
			int time = ticks + g.phase();
			if (m instanceof ArmorStand stand) {
				g.motion.apply(stand, g, time);
			} else if (ticks % 10 == 0) {
				m.setRotation(g.yaw + (float) Math.sin(time * .034) * 18, (float) Math.sin(time * .055) * 7);
				m.setBodyYaw(g.yaw);
			}
		}
	}

	private void dress(LivingEntity m, Guest g) {
		m.addScoreboardTag(TAG);
		m.setPersistent(false);
		m.setInvulnerable(true);
		m.setSilent(true);
		m.setCollidable(false);
		m.setCustomNameVisible(false);
		var gear = m.getEquipment();
		var shop = FestivalStall.vendor(g.x, g.z);
		if (shop != null) {
			m.customName(HubText.component("&6" + shop.title + " &f· 右键选购"));
			m.setCustomNameVisible(true);
		}
		if (m instanceof Mannequin model) {
			model.setImmovable(true);
			model.setDescription(null);
			model.setProfile(ResolvableProfile.resolvableProfile().uuid(new UUID(2027, g.x * 151L + g.z))
				.name("LanternGuest").build());
			if (g.color % 3 == 0) gear.setHelmet(dyed(LEATHER_HELMET, COATS[g.color]));
		} else if (m instanceof ArmorStand stand) {
			stand.setGravity(false);
			// 店主需要原生点击范围。其余人偶仍无碰撞箱。
			stand.setMarker(shop == null);
			stand.setArms(true);
			stand.setBasePlate(false);
			stand.setDisabledSlots(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
				EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND);
			gear.setHelmet(new ItemStack(PLAYER_HEAD));
			if (g.motion != WALK) g.motion.apply(stand, g, g.phase());
		}
		m.setRotation(g.yaw, 0);
		m.setBodyYaw(g.yaw);
		gear.setChestplate(dyed(LEATHER_CHESTPLATE, COATS[g.color]));
		gear.setLeggings(dyed(LEATHER_LEGGINGS, g.color % 2 == 0 ? 0x302945 : 0x42332a));
		gear.setBoots(dyed(LEATHER_BOOTS, 0x271e18));
		gear.setItemInMainHand(new ItemStack(g.item));
	}

	private ItemStack dyed(Material piece, int rgb) {
		ItemStack item = new ItemStack(piece);
		item.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(Color.fromRGB(rgb)));
		return item;
	}

	@EventHandler
	public void interact(PlayerInteractEntityEvent event) {
		var entity = event.getRightClicked();
		if (entity.getWorld() != world || !ours(entity)) return;
		event.setCancelled(true);
		Guest guest = routes.get(Cell.of((LivingEntity) entity));
		if (guest == null) return;
		if (guest.item == FISHING_ROD && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
			&& org.bukkit.Bukkit.getPluginManager().isPluginEnabled("newyear")) event.getPlayer().performCommand("newyear koi");
		var shop = FestivalStall.vendor(guest.x, guest.z);
		if (shop != null) shop.open(event.getPlayer(), event.getHand());
	}

	@EventHandler
	public void interactAt(PlayerInteractAtEntityEvent event) {
		interact(event);
	}

	@EventHandler(ignoreCancelled = true)
	public void counter(PlayerInteractEvent event) {
		var block = event.getClickedBlock();
		if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || block.getWorld() != world) return;
		var shop = FestivalStall.counter(block.getX(), block.getY() - floor, block.getZ());
		if (shop == null || !active(LocalDate.now(ZONE))) return;
		event.setCancelled(true);
		shop.open(event.getPlayer(), event.getHand());
	}

	String check() {
		if (!active(LocalDate.now(ZONE))) return "&7年市人偶已休市";
		var chunks = districts.values().stream().map(group -> group.getFirst())
			.map(g -> world.getChunkAt(g.x >> 4, g.z >> 4)).toList();
		Map<Guest, LivingEntity> found = new HashMap<>();
		for (var chunk : chunks) reconcile(chunk, found);
		replaceCache(found);

		// 再读实际实体，不用缓存条数代表场上人数。
		var roles = new HashSet<Guest>();
		var cells = new HashSet<Cell>();
		int total = 0, sameBlock = 0;
		for (var chunk : chunks) {
			for (var entity : chunk.getEntities()) {
				if (!ours(entity) || entity.isDead()) continue;
				total++;
				var cell = Cell.of((LivingEntity) entity);
				if (!cells.add(cell)) sameBlock++;
				var role = routes.get(cell);
				if (role != null) roles.add(role);
			}
		}
		var counts = new java.util.StringJoiner(" · ");
		for (var motion : FestivalMotion.values())
			counts.add(motion.label + roles.stream().filter(g -> g.motion == motion).count());
		boolean ok = roles.size() == scene.size() && total == roles.size() && sameBlock == 0;
		return (ok ? "&a✔ " : "&c✘ ") + "年市人偶 " + roles.size() + "/" + scene.size()
			+ " · 实体 " + total + " · 同格重叠 " + sameBlock + " · 多余 " + (total - roles.size())
			+ " · 本次开服已清理 " + removed + " · " + counts;
	}

	void clear() {
		for (var entity : world.getEntitiesByClasses(Mannequin.class, ArmorStand.class)) {
			if (ours(entity)) entity.remove();
		}
		living.clear();
	}
}
