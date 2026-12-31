package com.xiyuan.plugmc.roles;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;

/**
 * 工坊角色隔离：进入前把主服角色完整快照保存在磁盘状态中，切到独立空背包/末影箱/满血/创造；
 * 离开时丢弃工坊角色状态并恢复主服快照。快照字段 public、可被 Gson 原样序列化。
 */
public final class PlayerRoleService {
	private PlayerRoleService() {}

	public static final class Snapshot {
		public String worldName;
		public double x, y, z;
		public float yaw, pitch;
		public GameMode gameMode = GameMode.SURVIVAL;
		public double health = 20.0;
		public int foodLevel = 20;
		public float saturation = 5f;
		public float exhaustion = 0f;
		public Integer total, slot;
		public Boolean flight, flying;
		public float absorption;
		public int level = 0;
		public float exp = 0f;
		public int fireTicks = 0;
		public float fallDistance = 0f;
		public int remainingAir = 300;
		public String storage = "";
		public String armor = "";
		public String extra = "";
		public String enderChest = "";
		public List<String> effects = new ArrayList<>();

		public Snapshot() {}
		public Location location(World world) { return new Location(world, x, y, z, yaw, pitch); }
	}

	/** 给工坊角色用的完整初始快照（创造模式满血空背包）；不含药水效果。 */
	public static Snapshot fresh(Location spawn) { return freshWorkshop(spawn); }

	public static Snapshot capture(Player player) {
		Snapshot s = new Snapshot();
		Location l = player.getLocation();
		s.worldName = l.getWorld() == null ? null : l.getWorld().getName();
		s.x = l.getX(); s.y = l.getY(); s.z = l.getZ(); s.yaw = l.getYaw(); s.pitch = l.getPitch();
		s.gameMode = player.getGameMode();
		s.health = player.getHealth();
		s.foodLevel = player.getFoodLevel();
		s.saturation = player.getSaturation();
		s.exhaustion = player.getExhaustion();
		s.slot = player.getInventory().getHeldItemSlot();
		s.flight = player.getAllowFlight();
		s.flying = player.isFlying();
		s.absorption = (float) player.getAbsorptionAmount();
		s.total = player.getTotalExperience();
		s.level = player.getLevel();
		s.exp = player.getExp();
		s.fireTicks = player.getFireTicks();
		s.fallDistance = player.getFallDistance();
		s.remainingAir = player.getRemainingAir();
		s.storage = encode(player.getInventory().getStorageContents());
		s.armor = encode(player.getInventory().getArmorContents());
		s.extra = encode(player.getInventory().getExtraContents());
		s.enderChest = encode(player.getEnderChest().getContents());
		for (PotionEffect e : player.getActivePotionEffects()) s.effects.add(e.getType().getKey().asString() + ":" + e.getDuration() + ":" + e.getAmplifier() + ":" + e.isAmbient() + ":" + e.hasParticles() + ":" + e.hasIcon() + ":" + (e.getHiddenPotionEffect() != null));
		return s;
	}

	public static Snapshot freshWorkshop(Location spawn) {
		Snapshot s = new Snapshot();
		s.worldName = spawn.getWorld() == null ? null : spawn.getWorld().getName();
		s.x = spawn.getX(); s.y = spawn.getY(); s.z = spawn.getZ(); s.yaw = spawn.getYaw(); s.pitch = spawn.getPitch();
		s.gameMode = GameMode.CREATIVE;
		s.health = 20.0; s.foodLevel = 20; s.saturation = 5f; s.exhaustion = 0f;
		s.level = 0; s.exp = 0f; s.fireTicks = 0; s.fallDistance = 0f; s.remainingAir = 300;
		s.total = 0;
		s.storage = encode(new ItemStack[36]);
		s.armor = encode(new ItemStack[4]);
		s.extra = encode(new ItemStack[1]);
		s.enderChest = encode(new ItemStack[27]);
		return s;
	}

	public static void apply(Player player, Snapshot s, World world) {
		if (player == null || s == null || world == null) throw new IllegalArgumentException("角色快照/世界为空");
		// setStorageContents 的契约是数组长度不得超过底层 storage 槽数（不能无条件扩成 41）。
		// 先让 Bukkit 给出当前角色允许的长度（一般 storage=41、armor=4、extra=1、末影=27），
		// 超出目标槽数的旧快照才会截断，不足的补 null。
		ItemStack[] storage = decode(s.storage, player.getInventory().getStorageContents().length);
		ItemStack[] armor = decode(s.armor, player.getInventory().getArmorContents().length);
		ItemStack[] extra = decode(s.extra, Math.max(1, player.getInventory().getExtraContents().length));
		ItemStack[] ender = decode(s.enderChest, 27);
		if (!player.teleport(s.location(world)) || !world.equals(player.getWorld()))
			throw new IllegalStateException("角色传送未完成，拒绝换装");
		install(player, s, storage, armor, extra, ender);
	}

	public static void install(Player player, Snapshot s) {
		var inv = player.getInventory();
		install(player, s, decode(s.storage, inv.getStorageContents().length),
			decode(s.armor, inv.getArmorContents().length), decode(s.extra, inv.getExtraContents().length),
			decode(s.enderChest, player.getEnderChest().getSize()));
	}

	private static void install(Player player, Snapshot s, ItemStack[] storage, ItemStack[] armor,
			ItemStack[] extra, ItemStack[] ender) {
		player.setGameMode(s.gameMode == null ? GameMode.SURVIVAL : s.gameMode);
		if (s.flight != null) player.setAllowFlight(s.flight);
		if (s.flying != null && player.getAllowFlight()) player.setFlying(s.flying);
		if (s.slot != null) player.getInventory().setHeldItemSlot(s.slot);
		// 清空工坊角色全部槽位，防止上一个角色残留。
		player.getInventory().setStorageContents(storage);
		player.getInventory().setArmorContents(armor);
		player.getInventory().setExtraContents(extra);
		player.getEnderChest().setContents(ender);
		player.setFireTicks(Math.max(0, s.fireTicks));
		player.setFallDistance(Math.max(0f, s.fallDistance));
		player.setRemainingAir(Math.max(0, s.remainingAir));
		double max = 20.0;
		var attr = player.getAttribute(Attribute.MAX_HEALTH);
		if (attr != null) max = attr.getValue();
		player.setHealth(Math.max(1.0, Math.min(s.health <= 0 ? max : s.health, max)));
		player.setFoodLevel(Math.max(0, Math.min(20, s.foodLevel)));
		player.setSaturation(Math.max(0f, Math.min(20f, s.saturation)));
		player.setExhaustion(Math.max(0f, s.exhaustion));
		player.setLevel(Math.max(0, s.level));
		player.setExp(Math.max(0f, Math.min(1f, s.exp)));
		player.setTotalExperience(s.total == null ? player.calculateTotalExperiencePoints() : s.total);
		// 快照里记录的旧效果只在主服角色恢复；工坊中的应用不保留给主服。
		for (PotionEffect e : new ArrayList<>(player.getActivePotionEffects())) player.removePotionEffect(e.getType());
		if (s.effects != null) {
			for (String encoded : s.effects) {
				try {
					String[] p = encoded.split(":");
					if (p.length < 6) continue;
					org.bukkit.potion.PotionEffectType type = org.bukkit.Registry.EFFECT.get(org.bukkit.NamespacedKey.fromString(p[0] + ":" + p[1]));
					if (type == null) continue;
					int duration = Integer.parseInt(p[2]);
					int amp = Integer.parseInt(p[3]);
					player.addPotionEffect(new PotionEffect(type, duration, amp, Boolean.parseBoolean(p[4]), Boolean.parseBoolean(p[5]), p.length > 6 && Boolean.parseBoolean(p[6])));
				} catch (RuntimeException ignored) { /* 旧版本/未知药水效果不影响主服恢复 */ }
			}
		}
		player.setAbsorptionAmount(s.absorption);
		if (attr != null) player.setHealth(Math.clamp(s.health, 0.01, attr.getValue()));
	}

	private static String encode(ItemStack[] items) {
		ItemStack[] safe = items == null ? new ItemStack[0] : items;
		return Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(safe));
	}

	private static ItemStack[] decode(String text, int expectedLength) {
		if (text == null || text.isEmpty()) return new ItemStack[expectedLength];
		try {
			ItemStack[] decoded = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(text));
			for (int i = expectedLength; i < decoded.length; i++)
				if (decoded[i] != null && !decoded[i].isEmpty()) throw new IllegalStateException("快照槽数异常");
			return java.util.Arrays.copyOf(decoded, expectedLength);
		} catch (RuntimeException e) {
			throw new IllegalStateException("工坊角色快照物品解码失败：" + e.getMessage(), e);
		}
	}
}
