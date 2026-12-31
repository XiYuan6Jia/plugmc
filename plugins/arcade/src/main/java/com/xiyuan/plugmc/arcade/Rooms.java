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

import org.bukkit.scheduler.BukkitTask;

final class Rooms {
	enum State {
		WAITING("等待准备"), PREPARING("准备副本"), COUNTDOWN("倒计时"), RUNNING("进行中"),
		FINISHING("结算"), RESTORING("恢复角色"), CLOSED("已关闭"), ERROR("异常中止");
		final String label;
		State(String label) { this.label = label; }
	}
	enum Policy {
		PUBLIC("公开"), PRIVATE("私人 · 需房主同意"), INVITE("仅限邀请");
		final String label;
		Policy(String label) { this.label = label; }
	}
	static final class Room {
		final UUID id = UUID.randomUUID();
		final int number;
		final Game game;
		final Policy policy;
		final LinkedHashMap<UUID,String> members = new LinkedHashMap<>();
		final Set<UUID> ready = new HashSet<>();
		final Map<String,Integer> options = new LinkedHashMap<>();
		State state = State.WAITING;
		UUID host;
		Game.Round round;
		int ticks;

		Room(int number, Game game, Player player, Policy policy) {
			this.game = game;
			this.number = number;
			this.policy = policy;
			host = player.getUniqueId();
			members.put(host, player.getName());
			for (var option : game.options()) options.put(option.title(), 0);
		}
		boolean waiting() { return state == State.WAITING; }
		boolean host(Player p) { return host.equals(p.getUniqueId()); }
		boolean canStart() {
			return waiting() && members.size() >= game.info().minimum() && ready.containsAll(members.keySet());
		}
		String title() { return game.info().title() + " · " + number + " 号房"; }
		void each(java.util.function.Consumer<Player> fn) {
			for (UUID id : List.copyOf(members.keySet())) {
				Player p = Bukkit.getPlayer(id);
				if (p != null) fn.accept(p);
			}
		}
		void tell(String text) { each(p -> p.sendMessage(Component.text(text, GOLD))); }
	}
	record Invite(Room room, UUID guest, UUID target, UUID owner, long until) {}
	final Map<UUID,Room> all = new LinkedHashMap<>();
	final Map<UUID,Invite> invites = new LinkedHashMap<>();
	final Arcade plugin;
	Room active;
	private BukkitTask task;
	private int serial;
	private boolean ending;
	private long lastInvite;

	Rooms(Arcade plugin) { this.plugin = plugin; }
	Room of(UUID id) {
		return all.values().stream().filter(r -> r.members.containsKey(id)).findFirst().orElse(null);
	}

	void create(Player p, Game g, Policy policy) {
		if (!plugin.open(g) || of(p.getUniqueId()) != null || plugin.playing(p.getUniqueId())) { plugin.ui.home(p); return; }
		Room r = new Room(++serial, g, p, policy);
		all.put(r.id, r);
		plugin.ui.room(p, r);
	}

	void join(Player p, Room r, boolean accepted) {
		if (!r.waiting() || of(p.getUniqueId()) != null || plugin.playing(p.getUniqueId())
				|| r.members.size() >= r.game.info().capacity() || !plugin.open(r.game)) {
			p.sendMessage("无法加入，请检查房间状态、人数和自己的房间");
			return;
		}
		if (r.policy != Policy.PUBLIC && !accepted) {
			if (r.policy == Policy.PRIVATE) invite(p, r, Bukkit.getPlayer(r.host), true);
			else p.sendMessage("这个房间仅限邀请");
			return;
		}
		r.members.put(p.getUniqueId(), p.getName());
		r.ready.clear();
		r.tell(p.getName() + " 已加入，请重新确认准备");
		plugin.ui.refresh(r);
		plugin.ui.room(p, r);
	}

	void invite(Player p, Room r, Player other, boolean ask) {
		if (!r.waiting() || other == null || !other.isOnline() || other == p || (!ask && !r.host(p))
				|| plugin.playing(other.getUniqueId())) { p.sendMessage("暂时无法邀请"); return; }
		long now = System.currentTimeMillis();
		invites.values().removeIf(v -> v.until < now || !v.room.waiting());
		UUID guest = (ask ? p : other).getUniqueId();
		if (of(guest) != null || now < lastInvite + 500 || invites.values().stream()
				.anyMatch(i -> i.room == r && i.guest.equals(guest))) { p.sendMessage("已有房间或待处理邀请"); return; }
		lastInvite = now;
		UUID code = UUID.randomUUID();
		invites.put(code, new Invite(r, guest, other.getUniqueId(), r.host, now + 90000));
		other.sendMessage(Component.text(p.getName() + (ask ? " 申请加入 " : " 邀请你加入 ") + r.title() + " · 90 秒 ", GOLD)
			.append(Arcade.link("同意", "accept " + code)).append(Arcade.link("拒绝", "deny " + code)));
		p.sendMessage(ask ? "已向房主申请" : "邀请已送达");
	}

	void answer(Player p, String code, boolean yes) {
		UUID key;
		try { key = UUID.fromString(code); } catch (IllegalArgumentException ex) { return; }
		Invite i = invites.get(key);
		if (i == null || !i.target.equals(p.getUniqueId()) || !i.room.host.equals(i.owner)
				|| i.until < System.currentTimeMillis() || !i.room.waiting()) { p.sendMessage("邀请已失效"); return; }
		invites.remove(key);
		Player guest = Bukkit.getPlayer(i.guest);
		if (!yes || guest == null) {
			p.sendMessage("已拒绝或对方已离线");
			var from = Bukkit.getPlayer(i.target.equals(i.owner) ? i.guest : i.owner);
			if (from != null) from.sendMessage("对方婉拒了邀请或申请");
		} else join(guest, i.room, true);
	}

	void leave(UUID id) {
		Room r = of(id);
		if (r == null || ending) return;
		if (!r.waiting()) {
			if (r.state == State.RUNNING) out(id);
			else if (r.state == State.COUNTDOWN) finish("有人退出，开局取消", false);
			return;
		}
		String name = r.members.remove(id);
		r.ready.remove(id);
		invites.values().removeIf(i -> i.guest.equals(id) || i.owner.equals(id));
		if (r.members.isEmpty()) close(r);
		else {
			if (r.host.equals(id)) r.host = r.members.keySet().iterator().next();
			r.tell(name + " 已离开 · 房主 " + r.members.get(r.host));
			plugin.ui.refresh(r);
		}
	}

	void close(Room r) {
		if (r == active) { finish("本局已安全结束", false); return; }
		all.remove(r.id);
		invites.values().removeIf(i -> i.room == r);
		r.state = State.CLOSED;
		r.each(p -> {
			if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Page) p.closeInventory();
			p.sendMessage("房间已关闭");
		});
	}

	void start(Player p, Room r) {
		if (!r.host(p) || !r.canStart() || !plugin.open(r.game) || plugin.busy()) {
			p.sendMessage("请确认人数、全员准备、游戏开放且没有其他对局或待恢复角色");
			return;
		}
		String issue = r.game.validate(r.members.size(), r.options);
		if (!issue.isEmpty()) { p.sendMessage(issue); return; }
		if (plugin.worlds.active() != null && !plugin.worlds.release()) { p.sendMessage("上个场地尚未清空，请稍后再试"); return; }
		active = r;
		r.state = State.PREPARING;
		try {
			List<Player> players = r.members.keySet().stream().map(Bukkit::getPlayer).map(Objects::requireNonNull).toList();
			players.forEach(plugin.sessions::check);
			World w = plugin.worlds.load(r.game);
			r.round = r.game.prepare(w, List.copyOf(r.members.keySet()), Map.copyOf(r.options));
			for (Player player : players) plugin.sessions.save(player, r.id, r.game.info().id());
			r.state = State.COUNTDOWN;
			task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
			plugin.getLogger().info("房间 " + r.number + " 快照完成 " + players.size());
		} catch (Exception ex) { abort(ex); }
	}

	static void countdown(Player p, int seconds) {
		p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BIT, .62f, 1.0f + (5 - seconds) * .12f);
	}

	private void tick() {
		Room r = active;
		if (r == null) return;
		try {
			if (r.state == State.COUNTDOWN) {
				if (r.ticks % 20 == 0 && r.ticks < 100) {
					int seconds = 5 - r.ticks / 20;
					r.tell(seconds + " 秒后进入 " + r.game.info().title());
					r.each(p -> countdown(p, seconds));
				}
				if (++r.ticks <= 100) return;
				for (UUID id : r.members.keySet())
					plugin.sessions.enter(Objects.requireNonNull(Bukkit.getPlayer(id)), r.round.spawn(id));
				r.state = State.RUNNING;
				r.ticks = 0;
				r.round.start();
				r.each(p -> p.sendMessage(Component.text("对局开始 · ", GOLD).append(Arcade.link("退出并恢复", "leave"))));
				plugin.getLogger().info("房间 " + r.number + " 入场 " + r.members.size());
			} else if (r.state == State.RUNNING) {
				r.round.tick(++r.ticks);
				if (!r.round.result().isEmpty()) finish("本局结束", true);
				else if (r.ticks > 20 * r.game.limitSeconds()) finish("超过最长游戏时间", false);
			}
		} catch (Exception ex) { abort(ex); }
	}

	void out(UUID id) {
		Room r = active;
		if (r == null || r.state != State.RUNNING || !r.members.containsKey(id) || ending) return;
		try {
			r.round.release(id);
			r.round.out(id);
			String name = r.members.remove(id);
			r.tell(name + " 已离场");
			Player p = Bukkit.getPlayer(id);
			if (p != null) {
				p.sendMessage("正在恢复原角色");
				plugin.sessions.recover(p);
			}
			if (!r.members.isEmpty() && r.host.equals(id)) r.host = r.members.keySet().iterator().next();
			if (!r.round.result().isEmpty()) finish("本局结束", true);
			else if (r.members.isEmpty()) finish("所有人已退出", false);
		} catch (Exception ex) { abort(ex); }
	}

	void abort(Exception ex) {
		plugin.worlds.fail(ex);
		if (active != null) {
			active.state = State.ERROR;
			finish("对局中止，正在恢复原角色", false);
		}
	}

	void finish(String reason, boolean settle) {
		Room r = active;
		if (r == null || ending) return;
		ending = true;
		if (task != null) task.cancel();
		task = null;
		r.state = State.FINISHING;
		try {
			r.tell(reason);
			if (settle) plugin.records.settle(r);
		} catch (Exception ex) { plugin.worlds.fail(ex); }
		finally {
			r.state = State.RESTORING;
			for (UUID id : List.copyOf(r.members.keySet())) {
				var player = Bukkit.getPlayer(id);
				try { if (r.round != null) r.round.release(id); } catch (Exception err) { plugin.worlds.fail(err); }
				if (player != null && plugin.playing(id)) plugin.sessions.recover(player);
			}
			try { if (r.round != null) r.round.close(); }
			catch (Exception ex) { plugin.worlds.fail(ex); }
			active = null;
			ending = false;
			close(r);
			plugin.getLogger().info("房间 " + r.number + " " + reason + " · 待恢复 " + plugin.sessions.pending().size());
			for (Room waiting : all.values()) if (waiting.canStart()) {
				Player host = Bukkit.getPlayer(waiting.host);
				if (host != null) host.sendMessage(Component.text("场地空出，可开局 ").append(Arcade.link("返回房间","room")));
			}
			if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> plugin.worlds.release());
		}
	}
}
