package com.xiyuan.plugmc.bulletin;

import com.xiyuan.plugmc.arcade.GameResultEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

final class Participation implements Listener {
	private final Bulletin plugin;
	Participation(Bulletin plugin) { this.plugin = plugin; }

	@EventHandler public void result(GameResultEvent e) {
		if (!java.util.Set.of("pillars","builders","gourd_guard").contains(e.game)) return;
		e.ranks.keySet().forEach(id -> plugin.recordParticipation(id, GameNight.ID, e.game));
	}
}
