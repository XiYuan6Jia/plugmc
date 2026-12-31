package com.xiyuan.plugmc.newyear;

import com.xiyuan.plugmc.hub.KoiPond;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static org.bukkit.event.player.PlayerFishEvent.State.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class KoiFishing implements Listener {
	private static final String TAG = "suihua_koi_hook";
	private final KoiFestival game;
	private final Map<UUID,Cast> casts = new HashMap<>();
	private int tick;

	private static final class Cast {
		final Player p;
		final FishHook hook;
		final ItemStack rod;
		final int born,slot;
		KoiPond pool;
		int bite;
		Cast(Player player,FishHook h,int tick) {
			p = player;
			hook = h;
			born = tick;
			slot = p.getInventory().getHeldItemSlot();
			rod = p.getInventory().getItemInMainHand().clone();
		}
		boolean intact() {
			return p.isOnline() && !p.isDead() && hook.isValid() && hook.getHookedEntity()==null
				&& hook.getWorld()==p.getWorld() && p.getInventory().getHeldItemSlot()==slot
				&& rod.equals(p.getInventory().getItemInMainHand());
		}
	}

	KoiFishing(KoiFestival game,NewYearPlugin plugin) {
		this.game = game;
		Bukkit.getPluginManager().registerEvents(this,plugin);
		Bukkit.getScheduler().runTaskTimer(plugin,this::advance,1,1);
	}

	private static KoiPond water(FishHook hook) {
		Location at = hook.getLocation();
		if (!at.getWorld().getName().equals("hub") || at.getY()<64 || at.getY()>65.24
			|| at.getWorld().getBlockAt(at.getBlockX(),64,at.getBlockZ()).getType()!=Material.WATER
			|| at.getWorld().getBlockAt(at.getBlockX(),65,at.getBlockZ()).getType()==Material.LILY_PAD) return null;
		for (var pond:KoiPond.values()) if (pond.contains(at.getBlockX(),at.getBlockZ())) return pond;
		return null;
	}

	private void advance() {
		tick++;
		for (var c:List.copyOf(casts.values())) {
			if (!game.open() || !c.intact() || game.near(c.p)==null) { cancel(c.p); continue; }
			KoiPond pool = water(c.hook);
			if (c.pool==null) {
				if (pool==null || !c.hook.isInWater()) {
					if (tick-c.born>60 || c.hook.isOnGround()) {
						cancel(c.p);
						c.p.sendActionBar(EventCurrency.text("请抛向桥外开阔的池水",YELLOW));
					}
					continue;
				}
				c.pool=pool;
				c.bite=tick+ThreadLocalRandom.current().nextInt(100,241);
				c.p.sendActionBar(EventCurrency.text(pool.title+" · 静候水花",AQUA));
			}
			if (pool!=c.pool || pool!=game.near(c.p) || tick>c.bite+45) { cancel(c.p); continue; }
			int left = c.bite-tick;
			Location at = c.hook.getLocation();
			at.setY(64.94);
			if (left>0 && left<=36 && left%2==0)
				at.getWorld().spawnParticle(Particle.FISHING,at.add(Math.cos(left*.13)*left*.058,0,Math.sin(left*.13)*left*.058),4,.06,0,.06,.01);
			if (left==0) {
				c.hook.setVelocity(new org.bukkit.util.Vector(0,-.23,0));
				at.getWorld().spawnParticle(Particle.SPLASH,at,18,.2,.1,.2,.08);
				c.p.playSound(at,Sound.ENTITY_FISHING_BOBBER_SPLASH,1,1);
				c.p.sendActionBar(EventCurrency.text("✦ 上钩啦！右键收竿 ✦",GOLD));
			}
		}
	}

	private void cancel(Player p) {
		var c = casts.remove(p.getUniqueId());
		if (c!=null) c.hook.remove();
	}
	void close() { List.copyOf(casts.values()).forEach(c -> cancel(c.p)); }

	@EventHandler public void quit(PlayerQuitEvent e) { cancel(e.getPlayer()); }
	@EventHandler public void warp(PlayerTeleportEvent e) { cancel(e.getPlayer()); }
	@EventHandler public void swap(PlayerSwapHandItemsEvent e) { cancel(e.getPlayer()); }
	@EventHandler public void slot(PlayerItemHeldEvent e) { cancel(e.getPlayer()); }
	@EventHandler public void drop(PlayerDropItemEvent e) { if (KoiItems.rod(e.getItemDrop().getItemStack())) cancel(e.getPlayer()); }

	@EventHandler(priority=EventPriority.HIGHEST)
	public void hit(ProjectileHitEvent event) {
		if (event.getEntity() instanceof FishHook hook && event.getHitEntity()!=null
			&& (hook.getWorld().getName().equals("hub") || hook.getScoreboardTags().contains(TAG))) {
			event.setCancelled(true);
			if (hook.getShooter() instanceof Player p) cancel(p);
			hook.remove();
		}
	}

	@EventHandler(priority=EventPriority.HIGHEST)
	public void fish(PlayerFishEvent event) {
		Player p=event.getPlayer();
		var hook=event.getHook();
		boolean hub=p.getWorld().getName().equals("hub");
		if (event.getState()==FISHING) {
			if (event.isCancelled()) return;
			var inv=p.getInventory();
			var hand=event.getHand()==EquipmentSlot.OFF_HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
			if (!KoiItems.rod(inv.getItem(hand))) {
				if (hub) {
					event.setCancelled(true);
					p.sendMessage(NewYearPlugin.link("主城请使用免费迎春钓竿","newyear koi"));
				}
				return;
			}
			if (!hub || hand!=EquipmentSlot.HAND || !game.ready(p,game.near(p)) || !game.validRod(p,inv.getItemInMainHand())) {
				event.setCancelled(true);
				p.sendMessage("请在开放时到四池旁，用主手持本人最新领取的迎春钓竿。");
				return;
			}
			if (inv.firstEmpty()<0) {
				event.setCancelled(true);
				p.sendMessage("请先为钓获留一个背包空位。");
				return;
			}
			cancel(p);
			hook.addScoreboardTag(TAG);
			hook.setApplyLure(false);
			hook.setWaitTime(12000,12000);
			casts.put(p.getUniqueId(),new Cast(p,hook,tick));
			return;
		}
		if (!hook.getScoreboardTags().contains(TAG)) {
			if (hub && event.getState()==CAUGHT_ENTITY) { event.setCancelled(true); hook.remove(); }
			return;
		}
		boolean allowed=!event.isCancelled();
		event.setExpToDrop(0);
		event.setCancelled(true);
		if (event.getState()==BITE) return;
		var c=casts.get(p.getUniqueId());
		if (c==null || !hook.equals(c.hook)) { hook.remove(); return; }
		boolean valid=allowed && event.getState()==REEL_IN && c.intact() && c.pool!=null && c.pool==water(hook)
			&& tick>=c.bite && tick<=c.bite+45 && game.validRod(p,c.rod);
		Location at=hook.getLocation();
		cancel(p);
		if (valid) game.land(p,c.pool,at);
		else p.sendActionBar(EventCurrency.text("空竿 · 水花响起再收竿",YELLOW));
	}
}
