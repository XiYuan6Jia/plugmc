package com.xiyuan.plugmc.arcade;

import com.xiyuan.plugmc.roles.PlayerRoleService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.io.IOException;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.entity.Projectile;
import com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent;

final class Protection implements Listener {
	private final Arcade a;
	private final Set<UUID> deaths = new HashSet<>();
	Protection(Arcade a) { this.a = a; }
	private boolean locked(Player p) { return a.playing(p.getUniqueId()) || Worlds.game(p.getWorld()); }
	private Game.Round round(Player p) {
		var r = a.rooms.active;
		return r != null && r.state == Rooms.State.RUNNING && r.members.containsKey(p.getUniqueId())
			&& p.getWorld() == a.worlds.active() ? r.round : null;
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void join(PlayerJoinEvent e) {
		Player p = e.getPlayer();
		if (!locked(p) && a.sessions.ticket(p) == null) return;
		if (a.sessions.recover(p)) {
			p.sendMessage("小游戏角色已恢复");
			Bukkit.getScheduler().runTask(a, () -> a.worlds.release());
		}
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void quit(PlayerQuitEvent e) {
		UUID id = e.getPlayer().getUniqueId();
		a.rooms.leave(id);
		a.rooms.invites.values().removeIf(i -> i.target().equals(id) || i.guest().equals(id));
		deaths.remove(id);
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void command(PlayerCommandPreprocessEvent e) {
		Player p = e.getPlayer();
		if (!locked(p)) return;
		e.setCancelled(true);
		String msg = e.getMessage().trim().toLowerCase(Locale.ROOT);
		switch (msg) {
			case "/hub", "/arcade hub" -> a.exit(p, true);
			case "/arcade leave" -> a.exit(p, false);
			case "/menu", "/arcade", "/arcade room" -> a.ui.home(p);
			case "/arcade stop" -> { if (p.hasPermission("arcade.admin")) a.rooms.finish("管理员已结束游戏", false); }
			default -> p.sendMessage(Component.text("游戏中暂不可用 ").append(Arcade.link("退出游戏", "leave")));
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void portal(PlayerPortalEvent e) {
		if (locked(e.getPlayer()) || e.getTo() != null && Worlds.game(e.getTo().getWorld())) e.setCancelled(true);
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void move(PlayerMoveEvent e) {
		Player p = e.getPlayer();
		if (!locked(p) || e instanceof PlayerTeleportEvent || e.getTo() == null || !e.hasChangedPosition()) return;
		var game = round(p);
		if (game == null || !game.inside(p, e.getTo())) {
			e.setCancelled(true);
			if (game != null && e.getTo().getY() < e.getFrom().getY()) eliminate(p);
		}
	}

	private void eliminate(Player p) {
		if (!deaths.add(p.getUniqueId())) return;
		Bukkit.getScheduler().runTask(a, () -> {
			if (!deaths.remove(p.getUniqueId()) || round(p) == null) return;
			try { if (!round(p).down(p)) a.rooms.out(p.getUniqueId()); }
			catch (Exception err) { a.rooms.abort(err); }
		});
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void damage(EntityDamageEvent e) {
		if (!(e.getEntity() instanceof Player p)) {
			if (!Worlds.game(e.getEntity().getWorld())) return;
			e.setCancelled(true);
			if (e instanceof EntityDamageByEntityEvent hit) {
				Object actor = hit.getDamager() instanceof Projectile arrow ? arrow.getShooter() : hit.getDamager();
				if (actor instanceof Player source && round(source) != null)
					round(source).hit(source, e.getEntity(), hit.getDamager() instanceof Projectile);
			}
			return;
		}
		if (!locked(p)) return;
		var game = round(p);
		if (game == null || !game.takesDamage() || deaths.contains(p.getUniqueId())) { e.setCancelled(true); return; }
		if (e instanceof EntityDamageByEntityEvent hit) {
			Object actor = hit.getDamager() instanceof Projectile pr ? pr.getShooter() : hit.getDamager();
			if (!(actor instanceof Player other) || round(other) != game || game.friendly(other.getUniqueId(), p.getUniqueId())) {
				e.setCancelled(true);
				return;
			}
		}
		if (!e.isCancelled() && (e.getFinalDamage() >= p.getHealth() || e.getCause() == EntityDamageEvent.DamageCause.VOID)) {
			e.setCancelled(true);
			eliminate(p);
		}
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void death(PlayerDeathEvent e) {
		if (!locked(e.getPlayer())) return;
		e.getDrops().clear();
		e.setKeepInventory(true);
		e.setKeepLevel(true);
		e.setDroppedExp(0);
		e.deathMessage(null);
		e.setCancelled(true);
		eliminate(e.getPlayer());
	}

	@EventHandler public void respawn(PlayerRespawnEvent e) {
		if (locked(e.getPlayer())) Bukkit.getScheduler().runTask(a, () -> a.sessions.recover(e.getPlayer()));
	}

	@EventHandler public void stat(PlayerStatisticIncrementEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
	@EventHandler public void advancement(PlayerAdvancementCriterionGrantEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
	@EventHandler public void recipe(PlayerRecipeDiscoverEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
	@EventHandler public void exp(PlayerExpChangeEvent e) { if (locked(e.getPlayer())) e.setAmount(0); }
	@EventHandler public void drop(PlayerDropItemEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
	@EventHandler public void regenerate(EntityRegainHealthEvent e) {
		if (e.getEntity() instanceof Player p && round(p) instanceof Guard.Watch
				&& (e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
				|| e.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN)) e.setCancelled(true);
	}
	@EventHandler public void pickup(EntityPickupItemEvent e) {
		if (e.getEntity() instanceof Player p && locked(p)) e.setCancelled(true);
	}
	@EventHandler public void interact(PlayerInteractEntityEvent e) {
		Player p=e.getPlayer();
		if (!locked(p)) return;
		e.setCancelled(true);
		if (round(p)!=null && e.getRightClicked() instanceof org.bukkit.entity.Villager && e.getHand()==org.bukkit.inventory.EquipmentSlot.HAND)
			round(p).controls(p,p::closeInventory);
		else if (round(p) instanceof Guard.Watch watch && e.getHand()==org.bukkit.inventory.EquipmentSlot.HAND
				&& p.getInventory().getItemInMainHand().getType()==CROSSBOW)
			watch.interact(p,null,CROSSBOW);
	}
	@EventHandler public void use(PlayerInteractEvent e) {
		if (!locked(e.getPlayer())) return;
		var game = round(e.getPlayer());
		if (game != null && e.getAction().isRightClick() && e.getHand() == org.bukkit.inventory.EquipmentSlot.HAND
				&& game.interact(e.getPlayer(), e.getClickedBlock(), e.getMaterial())) { e.setCancelled(true); return; }
		if (!e.getMaterial().isBlock()) e.setUseInteractedBlock(Event.Result.DENY);
		if (game == null || !game.usable(e.getPlayer(), e.getMaterial())) e.setUseItemInHand(Event.Result.DENY);
	}
	@EventHandler public void build(BlockPlaceEvent e) {
		if (!locked(e.getPlayer())) return;
		var game = round(e.getPlayer());
		if (game == null || !game.editable(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
		else game.changed(e.getBlock().getLocation());
	}
	@EventHandler public void damageBlock(BlockDamageEvent e) {
		var game = round(e.getPlayer());
		if (game != null && game.quickBreak(e.getPlayer(), e.getBlock())) e.setCancelled(true);
	}
	@EventHandler public void swap(PlayerSwapHandItemsEvent e) {
		var game = round(e.getPlayer());
		if (game != null && game.fixedKit()) e.setCancelled(true);
	}
	@EventHandler public void mine(BlockBreakEvent e) {
		if (!locked(e.getPlayer())) return;
		var game = round(e.getPlayer());
		if (game == null || !game.editable(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
		else {
			e.setDropItems(false);
			e.setExpToDrop(0);
			game.changed(e.getBlock().getLocation());
		}
	}
	@EventHandler public void spawn(ItemSpawnEvent e) {
		if (Worlds.game(e.getLocation().getWorld())) e.setCancelled(true);
	}
	@EventHandler public void open(InventoryOpenEvent e) {
		if (e.getPlayer() instanceof Player p && locked(p) && !(e.getInventory().getHolder(false) instanceof Page))
			e.setCancelled(true);
	}
	@EventHandler public void inventory(InventoryClickEvent e) {
		if (!(e.getWhoClicked() instanceof Player p) || !locked(p)) return;
		if (round(p) == null || round(p).fixedKit() || e.getView().getType() != InventoryType.CRAFTING
				|| e.getRawSlot() < 5 || e.isShiftClick() || e.getClick() == ClickType.DOUBLE_CLICK) e.setCancelled(true);
	}
	@EventHandler public void drag(InventoryDragEvent e) {
		if (e.getWhoClicked() instanceof Player p && locked(p)) e.setCancelled(true);
	}
}
