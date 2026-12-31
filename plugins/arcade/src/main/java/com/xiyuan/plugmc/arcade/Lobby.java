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

import org.bukkit.entity.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Ephemeral signs are recreated only while their own chunk is loaded. */
final class Lobby implements Listener {
	private final Arcade a;
	private final Map<Integer,Interaction> signs = new HashMap<>();
	private final Set<Entity> owned = new HashSet<>();
	private static final int[][] SITES = {{5, 8}, {77, -3}};
	Lobby(Arcade a) { this.a = a; }
	void install() {
		Bukkit.getPluginManager().registerEvents(this, a);
		Bukkit.getScheduler().runTaskLater(a, this::place, 40);
	}
	int count() { return (int) signs.values().stream().filter(Entity::isValid).count(); }

	@EventHandler public void load(ChunkLoadEvent e) {
		if (!e.getWorld().getName().equals("hub")) return;
		for (int[] site : SITES) if (e.getChunk().getX() == site[0] >> 4 && e.getChunk().getZ() == site[1] >> 4)
			Bukkit.getScheduler().runTask(a, this::place);
	}

	void inspect() {
		World w = Bukkit.getWorld("hub");
		if (w == null) return;
		for (int[] site : SITES) w.getChunkAt(site[0] >> 4, site[1] >> 4);
		place();
	}

	private void place() {
		World w = Bukkit.getWorld("hub");
		if (w == null) return;
		owned.removeIf(e -> !e.isValid());
		for (int[] site : SITES) {
			int x = site[0], z = site[1];
			if (!w.isChunkLoaded(x >> 4, z >> 4) || signs.containsKey(x) && signs.get(x).isValid()) continue;
			var pos = new Location(w, x + .5, 65, z + .5);
			if (!pos.getBlock().isPassable() || !pos.clone().add(0, 1, 0).getBlock().isPassable()) continue;
			Interaction box = w.spawn(pos, Interaction.class, b -> {
				b.setInteractionHeight(2.3f);
				b.setInteractionWidth(1.4f);
				b.setResponsive(true);
				b.setPersistent(false);
			});
			signs.put(x, box);
			owned.add(box);
			owned.add(w.spawn(pos.clone().add(0, .92, 0), ItemDisplay.class, d -> {
				d.setPersistent(false);
				d.setItemStack(new ItemStack(LANTERN));
				d.setBrightness(new Display.Brightness(15, 15));
			}));
			owned.add(w.spawn(pos.clone().add(0, 1.6, 0), TextDisplay.class, d -> {
				d.setPersistent(false);
				d.setBillboard(Display.Billboard.VERTICAL);
				d.setShadowed(true);
				d.setBackgroundColor(Color.fromARGB(220, 105, 18, 20));
				d.text(Component.text(" ✦ 游艺楼 · 小游戏中心 ✦ \n", GOLD).append(Component.text("右键组局", WHITE)));
			}));
		}
	}
	void clear() { owned.forEach(Entity::remove); owned.clear(); signs.clear(); }
	@EventHandler public void touch(PlayerInteractAtEntityEvent e) { click(e); }
	@EventHandler public void click(PlayerInteractEntityEvent e) {
		if (!signs.containsValue(e.getRightClicked()) || e.getHand() != EquipmentSlot.HAND) return;
		e.setCancelled(true);
		a.ui.home(e.getPlayer());
	}
}
