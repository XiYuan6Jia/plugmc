package com.xiyuan.plugmc.hub;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Mannequin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.bukkit.Material.*;

/** 跨年两天的街景人偶。不创建玩家档案，不占摊位，区块卸载后由下一轮补回。 */
final class FestivalCrowd implements Listener {
	private static final String TAG = "plugmc_city_festival";
	private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final int[] COATS = {0xad2635, 0x407672, 0xd7762d, 0x49558d, 0x853e65, 0x426946, 0xa76737, 0xdcab51};
	record Guest(int x, int z, float yaw, Material item, int color) {}
	private final World world;
	private final int floor;
	private final Map<Guest, Mannequin> living = new HashMap<>();
	private final List<Guest> scene = layout();

	FestivalCrowd(World world, int floor) {
		this.world = world;
		this.floor = floor;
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
					people.add(new Guest(x, z, yaw + s * 12, flowers ? PEONY : PUMPKIN_PIE, tint));
					people.add(new Guest(x - s, z + 4 * dir, yaw + 180 + s * 14, EMERALD, (tint + 3) % 8));
					if (offset == 25 || s != dir)
						people.add(new Guest(x + 2 * s, z + 5 * dir, yaw + 180 - s * 25, flowers ? SUNFLOWER : COOKIE, (tint + 5) % 8));
				}
			}
			// 灯市游人、进城客商与看景的同伴
			people.add(new Guest(s * 8, 3, s * 112, LANTERN, s + 1));
			people.add(new Guest(s * 6, 2, -s * 58, PINK_TULIP, s + 3));
			people.add(new Guest(s * 14, -19, 164, PAPER, s + 5));
			people.add(new Guest(s * 7, -29, 180, BUNDLE, s + 4));
			people.add(new Guest(s * 12, 27, -s * 33, FIREWORK_ROCKET, s + 6));
			people.add(new Guest(s * 22, 4, s * 90, BREAD, s + 2));
			people.add(new Guest(s * 46, -3, -s * 80, MAP, s + 4));
			people.add(new Guest(s * 10, 49, -s * 35, LANTERN, s + 3));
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
			clear();
			return;
		}
		for (Guest g : scene) {
			Mannequin current = living.get(g);
			if (current != null && current.isValid()) continue;
			living.remove(g);
			if (!world.isChunkLoaded(g.x >> 4, g.z >> 4)) continue;
			if (!world.getBlockAt(g.x, floor + 1, g.z).isEmpty()
				|| !world.getBlockAt(g.x, floor + 2, g.z).isEmpty()) continue;
			var at = new Location(world, g.x + .5, floor + 1, g.z + .5, g.yaw, 0);
			living.put(g, world.spawn(at, Mannequin.class, m -> dress(m, g)));
		}
	}

	private void dress(Mannequin m, Guest g) {
		m.addScoreboardTag(TAG);
		m.setPersistent(false);
		m.setImmovable(true);
		m.setInvulnerable(true);
		m.setSilent(true);
		m.setCollidable(false);
		m.setDescription(null);
		m.setCustomNameVisible(false);
		m.setProfile(ResolvableProfile.resolvableProfile().uuid(new UUID(2027, g.x * 151L + g.z))
			.name("LanternGuest").build());
		m.setRotation(g.yaw, g.item == EMERALD ? 12 : 0);
		m.setBodyYaw(g.yaw);
		var gear = m.getEquipment();
		gear.setChestplate(dyed(LEATHER_CHESTPLATE, COATS[g.color]));
		gear.setLeggings(dyed(LEATHER_LEGGINGS, g.color % 2 == 0 ? 0x302945 : 0x42332a));
		gear.setBoots(dyed(LEATHER_BOOTS, 0x271e18));
		if (g.color % 3 == 0) gear.setHelmet(dyed(LEATHER_HELMET, COATS[g.color]));
		gear.setItemInMainHand(new ItemStack(g.item));
	}

	private ItemStack dyed(Material piece, int rgb) {
		ItemStack item = new ItemStack(piece);
		item.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(Color.fromRGB(rgb)));
		return item;
	}

	@EventHandler
	public void interact(PlayerInteractEntityEvent event) {
		if (event.getRightClicked().getScoreboardTags().contains(TAG)) event.setCancelled(true);
	}

	String check() {
		if (!active(LocalDate.now(ZONE))) return "&7年市人偶已休市";
		for (Guest g : scene) world.getChunkAt(g.x >> 4, g.z >> 4);
		tick();
		return (living.size() == scene.size() ? "&a✔ " : "&c✘ ") + "年市人偶 " + living.size() + "/" + scene.size();
	}

	void clear() {
		living.values().forEach(Mannequin::remove);
		living.clear();
	}
}
