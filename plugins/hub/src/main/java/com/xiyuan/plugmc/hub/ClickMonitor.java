package com.xiyuan.plugmc.hub;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;

/** Observe independent channels. Only repeated evidence at the watched bell affects scoring. */
final class ClickMonitor implements Listener {
	static final class Sample {
		private long start, last;
		private int clicks, regular, interval, streak;
		boolean add(long tick) {
			long gap=tick-last;
			if (clicks==0 || gap>10 || gap<0) {
				start=last=tick;
				clicks=1;
				streak=regular=interval=0;
				return false;
			}
			if (clicks==1) interval=(int)gap;
			if (gap==interval) regular++;
			last=tick;
			clicks++;
			if (tick-start<100) return false;
			long span=tick-start;
			// Ignore vanilla use repeat (four ticks), short bursts and single-tick packet bunching.
			boolean suspect=(clicks-1)*20L>=18*span ||
				(interval>=1 && interval<=3 && regular*100>=(clicks-1)*96);
			streak=suspect?streak+1:0;
			start=tick;
			clicks=1;
			regular=0;
			return streak>=3;
		}
	}

	private static final class Trace {
		final Sample swing=new Sample(), use=new Sample(), bell=new Sample();
		long warnedUntil, pausedUntil;
	}
	private final HubPlugin plugin;
	private final Map<UUID,Trace> traces=new HashMap<>();
	int alerts;
	ClickMonitor(HubPlugin plugin) { this.plugin=plugin; }

	@EventHandler(priority=EventPriority.MONITOR)
	public void swing(PlayerAnimationEvent e) {
		if (e.getAnimationType()==PlayerAnimationType.ARM_SWING) observe(e.getPlayer(),0);
	}
	@EventHandler(priority=EventPriority.MONITOR)
	public void use(PlayerInteractEvent e) {
		if (e.getHand()==EquipmentSlot.HAND && e.getAction().isRightClick()) observe(e.getPlayer(),1);
	}
	@EventHandler public void quit(PlayerQuitEvent e) { traces.remove(e.getPlayer().getUniqueId()); }
	boolean rejectRing(Player p) { return observe(p,2); }

	private boolean observe(Player player,int channel) {
		if (player.getGameMode()==org.bukkit.GameMode.SPECTATOR) return false;
		var t=traces.computeIfAbsent(player.getUniqueId(),k->new Trace());
		long tick=Bukkit.getCurrentTick();
		boolean bell=channel==2;
		var sample=bell?t.bell:channel==1?t.use:t.swing;
		if (sample.add(tick)) {
			boolean pause=bell && tick>=t.pausedUntil;
			if (pause) {
				t.pausedUntil=tick+600;
				player.sendMessage(HubText.component("&e检测到持续高频敲钟，暂停计分 30 秒。请手动敲钟。"));
			}
			if (pause || tick>=t.warnedUntil) {
				t.warnedUntil=tick+1200;
				alerts++;
				String text="疑似连点 · "+player.getName()+" · "+player.getWorld().getName()+" · "
					+(bell?"敲钟":channel==1?"右键":"挥手")+" · "+(pause?"暂停敲钟计分 30 秒":"仅提醒，请核实");
				plugin.getLogger().warning(text);
				for (var admin:Bukkit.getOnlinePlayers()) if (admin.hasPermission("hub.admin"))
					admin.sendMessage(HubText.component("&e"+text));
			}
		}
		return bell && tick<t.pausedUntil;
	}
}
