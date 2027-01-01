package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.xiyuan.plugmc.newyear.CityMusicPack.Track;
import static com.xiyuan.plugmc.newyear.NewYearPlugin.link;
import static net.kyori.adventure.text.format.NamedTextColor.*;

/** 只对主城内已加载资源包的听众播放。曲间隔、倒计时和零点都用实际时钟。 */
final class CityMusic implements Listener {
	private final NewYearPlugin plugin;
	private final CityMusicPack pack;
	private final NamespacedKey mute;
	private final long gap;
	private final Map<UUID, ListenerState> listeners = new HashMap<>();

	private static final class ListenerState {
		boolean offered, ready, finale, requested, closing;
		int joined = Bukkit.getCurrentTick();
		Track current, queued;
		String ceremony;
		int next;
		long due;
	}

	CityMusic(NewYearPlugin plugin) throws IOException {
		this.plugin = plugin;
		mute = new NamespacedKey(plugin, "music-muted");
		gap = Math.max(0, plugin.getConfig().getInt("music.gap-seconds")) * 1000L;
		pack = new CityMusicPack(plugin);
	}

	enum Phase { OFF, CITY, BELLS, FIREWORKS }

	static Phase phase(long now) {
		long t = now - FestivalClock.MIDNIGHT;
		if (t < -86_400_000 || t >= FestivalClock.END) return Phase.OFF;
		if (t < -10_000) return Phase.CITY;
		return t < 0 ? Phase.BELLS : Phase.FIREWORKS;
	}

	static Phase phase(long now, boolean open) {
		return open && now >= FestivalClock.MIDNIGHT + FestivalClock.END ? Phase.CITY : phase(now);
	}

	private Phase currentPhase(long now) {
		return phase(now, plugin.marketOpen(now));
	}

	private static boolean inHub(Player player) {
		return player.getWorld().getName().equals("hub");
	}

	boolean muted(Player player) {
		return player.getPersistentDataContainer().has(mute, PersistentDataType.BYTE);
	}

	private boolean enabled(Track track) {
		return plugin.getConfig().getBoolean("music.tracks." + track.id() + ".enabled", true);
	}

	private Track find(String id) {
		for (Track track : pack.tracks) if (track.id().equals(id)) return track;
		return null;
	}

	private ListenerState state(Player p) {
		return listeners.computeIfAbsent(p.getUniqueId(), ignored -> new ListenerState());
	}

	@EventHandler
	public void join(PlayerJoinEvent event) {
		state(event.getPlayer()).joined = Bukkit.getCurrentTick();
	}

	private void stop(Player p, ListenerState state) {
		if(state.ceremony!=null){
			p.stopSound("newyear:honors_"+state.ceremony,SoundCategory.RECORDS);
			state.ceremony=null;
		}
		if (state.current != null) p.stopSound(state.current.sound(), SoundCategory.RECORDS);
		state.current = null;
		state.queued = null;
		state.requested = false;
		state.due = 0;
	}

	private void play(Player p, ListenerState state, Track track, long now) {
		stop(p, state);
		p.playSound(p, track.sound(), SoundCategory.RECORDS, track.volume(), 1);
		plugin.experience(p, "music");
		state.current = track;
		state.due = now + track.seconds() * 1000L + gap;
		state.next = (pack.tracks.indexOf(track) + 1) % pack.tracks.size();
	}

	boolean ceremony(Player p,String id,float volume,boolean effect){
		var s=state(p);
		if(!CityMusicPack.HONORS.contains(id))return false;
		if(!s.ready){
			if(!s.offered&&Bukkit.getCurrentTick()-s.joined>=120){
				s.offered=true;pack.offer(p);
				p.sendMessage(Component.text("典礼配乐需要可选音乐包",GOLD).append(link("选曲与静音","newyear music")));
			}
			return false;
		}
		if(!effect){stop(p,s);s.ceremony=id;s.closing=plugin.closingCue();}
		p.playSound(p,"newyear:honors_"+id,SoundCategory.RECORDS,Math.clamp(volume,0f,1f),1);
		return true;
	}

	void release(Player p){
		var s=listeners.get(p.getUniqueId());
		if(s!=null&&s.ceremony!=null)stop(p,s);
	}

	void tick() {
		var hub = Bukkit.getWorld("hub");
		if (hub == null) return;
		long now = FestivalClock.now();
		for (Player p : hub.getPlayers()) update(p, now);
	}

	private void update(Player p, long now) {
		if (!inHub(p) || muted(p)) return;
		var s = state(p);
		var phase = currentPhase(now);
		if(s.ceremony!=null){
			if(s.closing?plugin.closingCue():plugin.ceremonyWindow())return;
			stop(p,s);
		}
		if (phase == Phase.BELLS) {
			stop(p, s);
			return;
		}
		if (phase == Phase.OFF && s.queued == null && !s.requested) return;
		if (!s.ready) {
			// 给进服时原有的低血量提示资源包留出时间，避免被后发的整包替换。
			if ((!s.offered || s.requested) && Bukkit.getCurrentTick() - s.joined >= 120
				&& (s.requested || s.queued != null || pack.tracks.stream().anyMatch(this::enabled))) {
				s.offered = true;
				s.requested = false;
				pack.offer(p);
				p.sendMessage(Component.text("岁华城 · 跨年乐单", GOLD).append(link("选曲与静音", "newyear music")));
			}
			return;
		}
		if (phase == Phase.FIREWORKS) {
			if (!s.finale) {
				s.finale = true;
				stop(p, s);
				var track = find(plugin.getConfig().getString("music.midnight"));
				if (track != null && enabled(track)) play(p, s, track, now);
			}
		} else if (s.queued != null) {
			play(p, s, s.queued, now);
		} else if (now >= s.due) {
			for (int i = 0; i < pack.tracks.size(); i++) {
				Track track = pack.tracks.get((s.next + i) % pack.tracks.size());
				if (enabled(track)) {
					play(p, s, track, now);
					return;
				}
			}
		}
	}

	@EventHandler
	public void packStatus(PlayerResourcePackStatusEvent event) {
		if (!event.getID().equals(CityMusicPack.ID)) return;
		Player p = event.getPlayer();
		var s = state(p);
		switch (event.getStatus()) {
			case SUCCESSFULLY_LOADED -> {
				s.ready = true;
				update(p, FestivalClock.now());
			}
			case ACCEPTED, DOWNLOADED -> { }
			default -> {
				s.ready = false;
				stop(p, s);
				if (inHub(p)) p.sendMessage(Component.text("跨年音乐包未加载，仍可正常游玩。", GRAY)
					.append(link("重新加载", "newyear music pack")));
			}
		}
	}

	@EventHandler
	public void change(PlayerChangedWorldEvent event) {
		var p = event.getPlayer();
		if (inHub(p)) {
			p.sendMessage(link("主城音乐", "newyear music"));
		} else if (listeners.containsKey(p.getUniqueId())) {
			stop(p, state(p));
			state(p).finale = false;
		}
	}

	@EventHandler
	public void quit(PlayerQuitEvent event) {
		listeners.remove(event.getPlayer().getUniqueId());
	}

	String status() {
		return "主城音乐 · " + currentPhase(FestivalClock.now()) + " · 轮播 "
			+ pack.tracks.stream().filter(this::enabled).map(Track::title).toList()
			+ " · 间隔 " + gap / 1000 + " 秒 · 已加载 " + listeners.values().stream().filter(s -> s.ready).count();
	}

	void command(CommandSender sender, String[] args) {
		boolean admin = sender.hasPermission("newyear.admin");
		String action = args.length > 1 ? args[1] : "";
		Track track = args.length == 3 ? find(args[2]) : null;
		if (action.equals("toggle") && admin && track != null) {
			boolean include = !enabled(track);
			plugin.getConfig().set("music.tracks." + track.id() + ".enabled", include);
			plugin.saveConfig();
			for (Player other : Bukkit.getOnlinePlayers()) {
				var s = listeners.get(other.getUniqueId());
				if (!include && s != null && (s.current == track || s.queued == track)) stop(other, s);
			}
		}
		if (!(sender instanceof Player p)) {
			sender.sendMessage(status());
			return;
		}
		var s = state(p);
		if (action.equals("off")) {
			p.getPersistentDataContainer().set(mute, PersistentDataType.BYTE, (byte) 1);
			stop(p, s);
			s.finale = false;
			for(String fx:CityMusicPack.HONORS)p.stopSound("newyear:honors_"+fx,SoundCategory.RECORDS);
		} else if (action.equals("play") || action.equals("on") || action.equals("pack")) {
			if (!inHub(p)) {
				p.sendMessage(Component.text("请到主城大厅听歌。", GOLD).append(link("前往主城", "hub")));
				return;
			}
			var phase = currentPhase(FestivalClock.now());
			if (action.equals("play")) {
				if (track == null || (!admin && !enabled(track))) return;
				if (phase == Phase.BELLS || phase == Phase.FIREWORKS) {
					p.sendMessage(Component.text("零点演出结束后可以继续试听。", GOLD));
					return;
				}
				s.queued = track;
			}
			p.getPersistentDataContainer().remove(mute);
			s.requested = !s.ready;
			update(p, FestivalClock.now());
		}
		p.sendMessage(Component.text("主城音乐 · 间隔 " + gap / 1000 + " 秒 · " + (muted(p) ? "已静音" : s.ready ? "资源包已加载" : "需要可选资源包"), GOLD)
			.append(link("静音", "newyear music off")).append(link("恢复", "newyear music on"))
			.append(link("加载音乐包", "newyear music pack")));
		for (Track item : pack.tracks) {
			boolean on = enabled(item);
			if (!on && !admin) continue;
			var line = Component.text("《" + item.title() + "》 " + item.seconds() + " 秒", WHITE)
				.append(link("试听", "newyear music play " + item.id()));
			if (admin) line = line.append(link(on ? "移出全服轮播" : "加入全服轮播", "newyear music toggle " + item.id()));
			p.sendMessage(line);
		}
	}

	void close() {
		for (Player p : Bukkit.getOnlinePlayers()) {
			var s = listeners.get(p.getUniqueId());
			if (s != null) stop(p, s);
		}
		pack.close();
	}
}
