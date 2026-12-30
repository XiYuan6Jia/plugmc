package com.xiyuan.plugmc.newyear;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** 只在持久化成功后触发。后接入的称号插件也可通过 history 回溯。 */
public final class FestivalActionEvent extends Event {
	private static final HandlerList HANDLERS = new HandlerList();
	private final EventCurrency currency;
	private final EventTokenService.Entry entry;

	FestivalActionEvent(EventCurrency currency, EventTokenService.Entry entry) {
		this.currency = currency;
		this.entry = entry;
	}

	public EventCurrency currency() { return currency; }
	public EventTokenService.Entry entry() { return entry; }
	@Override public HandlerList getHandlers() { return HANDLERS; }
	public static HandlerList getHandlerList() { return HANDLERS; }
}
