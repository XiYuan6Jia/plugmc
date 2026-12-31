package com.xiyuan.plugmc.arcade;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import java.util.Map;
import java.util.UUID;

/** Immutable result hook for optional rewards. No economic side effects here. */
public final class GameResultEvent extends Event {
	private static final HandlerList HANDLERS = new HandlerList();
	public final String game;
	public final UUID room;
	public final Map<UUID, Integer> ranks;
	public final long seconds;
	public final java.util.Set<UUID> winners;
	GameResultEvent(String game, UUID room, Map<UUID, Integer> ranks, long seconds, java.util.Set<UUID> winners) {
		this.winners = java.util.Set.copyOf(winners);
		this.game = game;
		this.room = room;
		this.ranks = Map.copyOf(ranks);
		this.seconds = seconds;
	}
	public static HandlerList getHandlerList() { return HANDLERS; }
	@Override public HandlerList getHandlers() { return HANDLERS; }
}
