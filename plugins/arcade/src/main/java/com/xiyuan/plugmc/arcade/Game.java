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
		default boolean friendly(UUID a, UUID b) { return false; }
		default boolean usable(Player p, Material material) { return false; }
		default boolean inside(Location location) { return false; }
		default boolean editable(Location location) { return false; }
		default void changed(Location location) {}
	}
}
