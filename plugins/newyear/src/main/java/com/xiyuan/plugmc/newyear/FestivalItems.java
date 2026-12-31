package com.xiyuan.plugmc.newyear;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import org.bukkit.*;
import org.bukkit.block.Crafter;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventCurrency.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.COINS;
import static net.kyori.adventure.text.format.NamedTextColor.AQUA;
import static org.bukkit.persistence.PersistentDataType.*;

final class FestivalItems implements Listener {
	private static final NamespacedKey TOY = key("snowball_2027");
	private final Map<UUID, Long> throwsAt = new HashMap<>();
	private final Map<UUID, Long> usesAt = new HashMap<>();
	private final FestivalTokens tokens;

	FestivalItems(FestivalTokens tokens) { this.tokens = tokens; }

	@EventHandler
	public void grind(PrepareGrindstoneEvent e) {
		if (tagged(e.getInventory().getItem(0)) || tagged(e.getInventory().getItem(1))) e.setResult(null);
	}

	@EventHandler public void enchant(org.bukkit.event.enchantment.PrepareItemEnchantEvent e) {
		if (tagged(e.getItem())) e.setCancelled(true);
	}

	@EventHandler
	public void craft(PrepareItemCraftEvent e) {
		for (var stack : e.getInventory().getMatrix()) if (tagged(stack)) e.getInventory().setResult(null);
	}

	@EventHandler(ignoreCancelled = true)
	public void automatic(CrafterCraftEvent e) {
		if (e.getBlock().getState() instanceof Crafter c)
			for (var stack : c.getInventory().getContents()) if (tagged(stack)) e.setCancelled(true);
	}

	@EventHandler
	public void anvil(PrepareAnvilEvent e) {
		if (tagged(e.getInventory().getItem(0)) || tagged(e.getInventory().getItem(1))) e.setResult(null);
	}

	@EventHandler
	public void creative(InventoryCreativeEvent e) {
		if (tagged(e.getCursor()) || tagged(e.getCurrentItem())) e.setCancelled(true);
	}

	@EventHandler(ignoreCancelled = true)
	public void dispense(BlockDispenseEvent e) {
		if (tagged(e.getItem())) e.setCancelled(true);
	}

	@EventHandler
	public void quit(PlayerQuitEvent e) {
		throwsAt.remove(e.getPlayer().getUniqueId());
		usesAt.remove(e.getPlayer().getUniqueId());
	}

	// 缺少场景服务或活动配置损坏时，也不能把已发的纪念竿当生存竿用。
	@EventHandler(priority = EventPriority.LOWEST)
	public void retiredRod(org.bukkit.event.player.PlayerFishEvent e) {
		if (tokens != null && tokens.koi != null) return;
		if (e.getState() != org.bukkit.event.player.PlayerFishEvent.State.FISHING) return;
		var hand = e.getHand() == EquipmentSlot.OFF_HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
		if (e.getPlayer().getInventory().getItem(hand).getPersistentDataContainer().has(key("rod_order"), LONG))
			e.setCancelled(true);
	}

	private static boolean snow(ItemStack item) {
		return COINS.owns(item, Kind.TOY) && item.getType() == Material.SNOWBALL
			&& "snow".equals(item.getPersistentDataContainer().get(key("item_id"), STRING));
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void launch(PlayerLaunchProjectileEvent e) {
		if (!(e.getProjectile() instanceof Snowball ball) || !snow(e.getItemStack())) return;
		var p = e.getPlayer();
		long now = FestivalClock.now();
		boolean open = tokens != null && tokens.open();
		if (!open || !p.getWorld().getName().equals("hub") || throwsAt.getOrDefault(p.getUniqueId(), 0L) > now) {
			e.setShouldConsume(false);
			e.setCancelled(true);
			if (!open || !p.getWorld().getName().equals("hub"))
				p.sendActionBar(text(open ? "瑞雪迎春只能在主城玩耍" : "活动已休市，雪球留作纪念", AQUA));
			return;
		}
		ball.getPersistentDataContainer().set(TOY, BYTE, (byte) 1);
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void thrown(PlayerLaunchProjectileEvent e) {
		if (!(e.getProjectile() instanceof Snowball ball) || !ball.getPersistentDataContainer().has(TOY, BYTE)) return;
		throwsAt.put(e.getPlayer().getUniqueId(), FestivalClock.now() + tokens.settings.cooldown());
		tokens.milestone(e.getPlayer(), FIRST_THROW, "snow");
	}

	private boolean toy(Snowball ball) {
		return ball.getPersistentDataContainer().has(TOY, BYTE) || snow(ball.getItem());
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void hit(ProjectileHitEvent e) {
		if (!(e.getEntity() instanceof Snowball ball) || !toy(ball)) return;
		e.setCancelled(true);
		var at = ball.getLocation();
		ball.remove();
		var world = at.getWorld();
		world.spawnParticle(Particle.SNOWFLAKE, at, 16, .22, .22, .22, .04);
		world.spawnParticle(Particle.CLOUD, at, 4, .12, .12, .12, .015);
		world.playSound(at, Sound.BLOCK_SNOW_BREAK, .45f, 1.55f);
		world.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, .32f, 1.8f);
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void protect(EntityDamageByEntityEvent e) {
		if (e.getDamager() instanceof Snowball ball && toy(ball)) e.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGH)
	public void use(PlayerInteractEvent e) {
		if (!e.getAction().isRightClick() || e.getHand() != EquipmentSlot.HAND || !COINS.owns(e.getItem(), Kind.CONSUMABLE)) return;
		if (e.getClickedBlock() != null && e.useItemInHand() == Event.Result.DENY) return;
		e.setCancelled(true);
		Player p = e.getPlayer();
		long now = FestivalClock.now();
		if (tokens == null || !tokens.open() || p.getGameMode() == GameMode.SPECTATOR || usesAt.getOrDefault(p.getUniqueId(), 0L) > now) return;
		var hand = p.getInventory().getItemInMainHand();
		if (!hand.isSimilar(e.getItem())) return;
		String id = hand.getPersistentDataContainer().getOrDefault(key("item_id"), STRING, "");
		var g = tokens.settings.goods().get(id);
		if (g == null || g.kind() != Kind.CONSUMABLE) return;
		var at = p.getEyeLocation();
		var world = p.getWorld();
		switch (id) {
			case "petals" -> world.spawnParticle(Particle.CHERRY_LEAVES, at.add(0, 1, 0), 24, .7, .25, .7, .05);
			case "tea_sip" -> {
				world.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, .65f, 1.3f);
				p.setSaturation(Math.min(p.getFoodLevel(), p.getSaturation() + 3));
				world.spawnParticle(Particle.CLOUD, at, 6, .2, .1, .2, .015);
			}
			case "bite" -> {
				p.setFoodLevel(Math.min(20, p.getFoodLevel() + 4));
				world.playSound(at, Sound.ENTITY_GENERIC_EAT, .55f, 1.1f);
			}
			case "sugar" -> {
				world.spawnParticle(Particle.HAPPY_VILLAGER, at, 14, .6, .4, .6, .03);
				world.spawnParticle(Particle.WAX_ON, at, 16, .6, .4, .6, .03);
			}
			default -> { return; }
		}
		usesAt.put(p.getUniqueId(), now + 500);
		p.getInventory().setItemInMainHand(hand.getAmount() == 1 ? null : hand.asQuantity(hand.getAmount() - 1));
		p.sendActionBar(text(g.line(), g.color()));
		tokens.milestone(p, FIRST_USE, id);
	}
}
