package com.xiyuan.plugmc.roles;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.List;

/** Bind the live MVI group registry to a single role provider for each managed prefix. */
public final class ProfileGroups implements Listener {
	private final Plugin plugin;
	private final List<String> prefixes;
	private Object manager;
	private Method find, groupName;
	private boolean hooks;

	public ProfileGroups(Plugin plugin, String... prefixes) {
		this.plugin = plugin;
		this.prefixes = List.of(prefixes);
	}

	public boolean available() {
		return hooks && Bukkit.getPluginManager().isPluginEnabled("Multiverse-Inventories");
	}

	public boolean matches(World world, String expected) {
		if (!available()) return false;
		try {
			List<?> groups = (List<?>) find.invoke(manager, world.getName());
			return groups.size() == 1 && expected.equals(groupName.invoke(groups.getFirst()));
		} catch (ReflectiveOperationException ex) {
			hooks = false;
			plugin.getLogger().severe(ex.toString());
			return false;
		}
	}

	// MVI 5.3 prepares profiles even for worlds not imported by Core. Never apply a second
	// profile across an arcade boundary. Cloud workspaces already have their own role service.
	public void install() {
		var pm = Bukkit.getPluginManager();
		pm.registerEvents(this, plugin);
		Plugin inv = pm.getPlugin("Multiverse-Inventories");
		if (inv == null || !inv.isEnabled()) return;
		try {
			var loader = inv.getClass().getClassLoader();
			String pkg = "org.mvplugins.multiverse.inventories.event.";
			var player = loader.loadClass(pkg + "ShareHandlingEvent").getMethod("getPlayer");
			for (String kind : List.of("WorldChange", "WriteOnly", "ReadOnly", "GameModeChange")) {
				var event = loader.loadClass(pkg + kind + "ShareHandlingEvent").asSubclass(Event.class);
				var from = kind.equals("WorldChange") ? event.getMethod("getFromWorld") : null;
				var to = kind.equals("WorldChange") ? event.getMethod("getToWorld") : null;
				pm.registerEvent(event, this, EventPriority.HIGHEST, (l, e) -> {
					try {
						World w = ((Player) player.invoke(e)).getWorld();
						if (special(w.getName()) || from != null &&
								(special((String) from.invoke(e)) || special((String) to.invoke(e))))
							((Cancellable) e).setCancelled(true);
					} catch (ReflectiveOperationException ex) {
						((Cancellable) e).setCancelled(true);
						hooks = false;
						plugin.getLogger().severe(ex.toString());
					}
				}, plugin);
			}
			var api = loader.loadClass("org.mvplugins.multiverse.inventories.MultiverseInventoriesApi");
			manager = api.getMethod("getWorldGroupManager").invoke(api.getMethod("get").invoke(null));
			find = loader.loadClass(pkg.replace("event.", "profile.group.") + "WorldGroupManager")
				.getMethod("getGroupsForWorld", String.class);
			groupName = loader.loadClass(pkg.replace("event.", "profile.group.") + "WorldGroup").getMethod("getName");
			hooks = true;
		} catch (ReflectiveOperationException | RuntimeException e) { plugin.getLogger().severe(e.toString()); }
	}

	private boolean special(String name) { return prefixes.stream().anyMatch(name::startsWith); }
}
