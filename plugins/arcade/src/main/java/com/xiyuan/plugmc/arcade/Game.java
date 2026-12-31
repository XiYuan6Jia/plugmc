package com.xiyuan.plugmc.arcade;

import org.bukkit.*;
import org.bukkit.entity.Player;
import java.util.Map;
import java.util.UUID;
import java.util.List;

public interface Game {
	record Info(String id, String title, String original, Material icon, String source,
			String rules, int minimum, int capacity, String recommended, boolean teams) {}
	record Option(String title, List<String> choices) {}
	Info info();
	default String reference() { return ""; }
	default String[] guide() { return new String[]{info().rules()}; }
	default int limitSeconds() { return 1800; }
	default String validate(int count, Map<String,Integer> options) { return ""; }
	default Option solo() { return null; }
	List<Option> options();
	Round prepare(World world, List<UUID> players, Map<String, Integer> settings);
	interface Round {
		Location spawn(UUID id);
		void start();
		void tick(int elapsedTicks);
		void out(UUID id);
		/** Empty while undecided. A ranking can contain joint winners. */
		Map<UUID, Integer> result();
		void close();
		default boolean won(UUID id) { return result().getOrDefault(id, 0) == 1; }
		default boolean practice() { return false; }
		default Map<String,Long> metrics(UUID id) { return Map.of(); }
		default String summary(UUID id) { return "你的名次 " + result().get(id); }
		default boolean down(Player p) { return false; }
		default boolean inside(Player p, Location l) { return inside(l); }
		default boolean editable(Player p, Location l) { return editable(l); }
		default boolean takesDamage() { return true; }
		default boolean fixedKit() { return false; }
		default boolean interact(Player p, org.bukkit.block.Block b, Material m) { return false; }
		default boolean hit(Player p, org.bukkit.entity.Entity target, boolean ranged) { return false; }
		default boolean quickBreak(Player p, org.bukkit.block.Block block) { return false; }
		default void controls(Player p, Runnable back) { back.run(); }
		default void release(UUID id) {}
		default boolean friendly(UUID a, UUID b) { return false; }
		default boolean usable(Player p, Material material) { return false; }
		default boolean inside(Location location) { return false; }
		default boolean editable(Location location) { return false; }
		default void changed(Location location) {}
	}
}
