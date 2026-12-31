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
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.concurrent.ThreadLocalRandom;

/** Standalone Paper arena. Does not load functions, schematics, teams or scoreboard objectives. */
final class Pillars implements Game, Listener {
	private static final int Y = 160;
	private static final int SIDE = 24;
	private static final int FLOOR = Y - 18;
	private static final int TOP = Y + 12;
	private static final int[] INTERVALS = {5, 3, 8};
	private static final int[] LENGTHS = {300, 180, 480};
	private static final int[] RADII = {11, 9, 15};
	private static final Set<Material> BLOCKS = Set.of(OAK_PLANKS, RED_TERRACOTTA, WHITE_WOOL, CYAN_TERRACOTTA);
	private final Arcade a;
	private final NamespacedKey tag;
	private Match current;

	Pillars(Arcade plugin) {
		a = plugin;
		tag = new NamespacedKey(a, "temporary");
		Bukkit.getPluginManager().registerEvents(this, a);
	}

	@Override public String reference() { return "https://github.com/JesKi13567/Pillars-of-Fortune"; }
	@Override public String[] guide() {
		return new String[]{"空手开局，首轮倒计时结束后随机补给", "坠落或生命耗尽即淘汰，最后存活者获胜",
			"组队按加入顺序轮流分队 · 中央定期加发物资", "幸运之钓每轮按一次潜行抛竿 · 最后一分钟缩圈",
			"到时比生命值，相同则靠近中心者胜", "点击查看原项目"};
	}
	@Override public Info info() {
		return new Info("pillars", "幸运之柱", "JK's Pillars of Fortune · 独立玩法适配", BAMBOO,
			"玩法参考 JK137 / JesKi13567 · 场地由本服生成", "在高空搭路、争夺物资，把对手击落云海", 2, 12, "4～8", true);
	}

	@Override public List<Option> options() {
		return List.of(new Option("物资", List.of("定时补给", "幸运之钓")),
			new Option("阵营", List.of("个人混战", "红蓝组队")),
			new Option("补给间隔", List.of("5 秒", "3 秒", "8 秒")),
			new Option("柱台宽度", List.of("3 格", "1 格")),
			new Option("场地半径", List.of("11 格", "9 格", "15 格")),
			new Option("随机事件", List.of("开启", "关闭")),
			new Option("特殊道具", List.of("开启", "关闭")),
			new Option("时限", List.of("5 分钟", "3 分钟", "8 分钟")));
	}

	@Override public Round prepare(World w, List<UUID> players, Map<String,Integer> choices) {
		if (w != a.worlds.active() || !w.getPlayers().isEmpty() || players.size() < 2 || players.size() > 12)
			throw new IllegalStateException("场地或人数不符合要求");
		if (current != null && current.world == w) current.close();
		var m = new Match(w, players, choices);
		try { m.build(); }
		catch (RuntimeException ex) { m.close(); throw ex; }
		current = m;
		return m;
	}

	@EventHandler(priority = EventPriority.HIGH)
	public void use(PlayerInteractEvent e) {
		if (current == null || !current.running || e.getHand() != EquipmentSlot.HAND || !e.getAction().isRightClick()
				|| !current.participant(e.getPlayer()) || e.getItem() == null) return;
		Material item = e.getMaterial();
		if (item != BLAZE_ROD && item != SLIME_BALL && item != ECHO_SHARD) return;
		e.setCancelled(true);
		if (e.getItem().getPersistentDataContainer().has(tag)) current.cast(e.getPlayer(), item);
	}

	@EventHandler(ignoreCancelled = true)
	public void fish(PlayerToggleSneakEvent e) {
		if (current == null || !current.running || !current.fishing || !e.isSneaking()) return;
		Player p = e.getPlayer();
		if (!current.participant(p) || !current.casts.add(p.getUniqueId())) return;
		p.spawnParticle(Particle.BUBBLE_POP, p.getEyeLocation().add(p.getLocation().getDirection()), 12, .25, .3, .25);
		p.playSound(p, Sound.ENTITY_FISHING_BOBBER_THROW, .65f, 1);
		p.sendMessage("已抛出云海竿，本轮倒计时结束时收获。");
	}

	@EventHandler(ignoreCancelled = true)
	public void launch(ProjectileLaunchEvent e) {
		if (current == null || current.world != e.getEntity().getWorld()) return;
		if (!current.running || !(e.getEntity().getShooter() instanceof Player p)
				|| !current.participant(p) || !(e.getEntity() instanceof AbstractArrow arrow)) {
			e.setCancelled(true);
			return;
		}
		arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
		arrow.setPersistent(false);
		current.shots.add(arrow);
	}

	private final class Match implements Round {
		final World world;
		final List<UUID> roster;
		final LinkedHashSet<UUID> alive;
		final Map<UUID,Integer> ranks = new LinkedHashMap<>();
		final Map<UUID,Location> spawns = new LinkedHashMap<>();
		final Set<Location> edits = new HashSet<>();
		final Set<Projectile> shots = new HashSet<>();
		final Set<UUID> casts = new HashSet<>();
		boolean bonus;
		final Map<UUID,Integer> cooldown = new HashMap<>();
		final boolean teams, fishing, events, powers;
		final SupplyClock clock;
		final int radius, wide, limit;
		boolean running;
		int now;
		double safe = SIDE;

		Match(World world, List<UUID> players, Map<String,Integer> s) {
			this.world = world;
			roster = players;
			alive = new LinkedHashSet<>(players);
			teams = s.get("阵营") == 1;
			fishing = s.get("物资") == 1;
			events = s.get("随机事件") == 0;
			powers = s.get("特殊道具") == 0;
			clock = new SupplyClock(INTERVALS[s.get("补给间隔")] * 20);
			radius = RADII[s.get("场地半径")];
			wide = 1 - s.get("柱台宽度");
			limit = LENGTHS[s.get("时限")] * 20;
		}

		int side(UUID id) { return teams ? roster.indexOf(id) % 2 : roster.indexOf(id); }
		@Override public boolean friendly(UUID a, UUID b) { return side(a) == side(b); }

		void place(int x, int y, int z, Material type) {
			var b = world.getBlockAt(x, y, z);
			b.setType(type, false);
			edits.add(b.getLocation());
		}

		void build() {
			// The fixed play volume belongs only to this registered shell. Sweep old blocks
			// from an interrupted shutdown, then track just the cells changed this round.
			for (int x = -SIDE; x <= SIDE; x++) for (int z = -SIDE; z <= SIDE; z++) {
				for (int y = FLOOR; y <= TOP; y++) {
					var b = world.getBlockAt(x,y,z);
					if (!b.isEmpty()) b.setType(AIR, false);
				}
			}
			for (int i = 0; i < roster.size(); i++) {
				double angle = 2 * Math.PI * i / roster.size();
				int x = (int) Math.round(radius * Math.cos(angle)), z = (int) Math.round(radius * Math.sin(angle));
				Location spawn = new Location(world, x + .5, Y, z + .5);
				spawn.setDirection(new Vector(-x, 0, -z));
				spawns.put(roster.get(i), spawn);
				Material color = teams ? (i % 2 == 0 ? RED_CONCRETE : BLUE_CONCRETE) : WARPED_PLANKS;
				for (int y = FLOOR; y < Y - 1; y++)
					place(x, y, z, y % 5 == 0 ? OCHRE_FROGLIGHT : y % 5 == 1 ? CUT_COPPER : POLISHED_DEEPSLATE);
				for (int dx = -wide; dx <= wide; dx++) for (int dz = -wide; dz <= wide; dz++)
					place(x + dx, Y - 1, z + dz, dx == 0 && dz == 0 ? GOLD_BLOCK : color);
			}
			for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
				int d = Math.abs(x) + Math.abs(z);
				if (d <= 3) place(x, Y - 1, z, d == 3 ? CUT_COPPER : d == 2 ? SEA_LANTERN : RED_NETHER_BRICKS);
			}
			place(0, Y - 1, 0, GOLD_BLOCK);
		}

		@Override public Location spawn(UUID id) { return spawns.get(id).clone(); }

		boolean participant(Player p) { return p.getWorld() == world && alive.contains(p.getUniqueId()); }
		List<Player> players() { return alive.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).filter(this::participant).toList(); }

		ItemStack item(Material m, int n, String label) {
			var stack = new ItemStack(m, n);
			stack.editMeta(meta -> {
				meta.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
				if (label != null) meta.displayName(Component.text(label, GOLD));
				meta.lore(List.of(Component.text("本局专用 · 离场消失", GRAY)));
			});
			return stack;
		}

		@Override public void start() {
			running = true;
			for (Player p : players()) {
				if (teams) {
					boolean red = side(p.getUniqueId()) == 0;
					var teammates = players().stream().filter(m -> friendly(p.getUniqueId(), m.getUniqueId()))
						.map(Player::getName).toList();
					p.sendMessage(Component.text((red ? "红队 · " : "蓝队 · ") + String.join("、", teammates), red ? RED : AQUA));
				}
				p.sendMessage(Component.text("空手开局 · 每 " + clock.seconds(0) + " 秒一轮。"
					+ (fishing ? "每轮按一次潜行抛竿，到点自动收获。" : "倒计时结束后随机补给。")
					+ "中央金砖附近定期加发。最后一分钟安全区收缩。", YELLOW));
				p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, .65f, 1.3f);
			}
		}

		void supply(Player p) {
			ItemStack stack = switch (ThreadLocalRandom.current().nextInt(powers ? 15 : 12)) {
				case 0, 1, 2 -> item(OAK_PLANKS, 12, null);
				case 3 -> item(CYAN_TERRACOTTA, 8, null);
				case 4 -> item(WHITE_WOOL, 8, null);
				case 5 -> item(RED_TERRACOTTA, 8, null);
				case 6 -> item(COOKED_BEEF, 3, null);
				case 7 -> item(GOLDEN_APPLE, 1, null);
				case 8 -> item(STONE_SWORD, 1, null);
				case 9 -> item(IRON_AXE, 1, null);
				case 10, 11 -> {
					if (!p.getInventory().contains(BOW)) p.getInventory().addItem(item(BOW, 1, null));
					yield item(ARROW, 6, null);
				}
				case 12 -> item(BLAZE_ROD, 1, "东风扇 · 右键推开前方对手");
				case 13 -> item(SLIME_BALL, 1, "踏云珠 · 右键凌空跃起");
				default -> item(ECHO_SHARD, 1, "护心玉 · 右键短时抗性");
			};
			if (!p.getInventory().addItem(stack).isEmpty()) p.sendMessage("背包已满，请先用掉物资");
			else p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, .4f, 1.2f);
		}

		void cast(Player p, Material m) {
			UUID id = p.getUniqueId();
			if (cooldown.getOrDefault(id, 0) > now) return;
			var loc = p.getLocation();
			if (!powers) return;
			cooldown.put(id, now + 15);
			p.getInventory().getItemInMainHand().subtract(1);
			Sound effect = switch (m) {
				case SLIME_BALL -> Sound.ENTITY_SLIME_JUMP;
				case ECHO_SHARD -> Sound.ITEM_SHIELD_BLOCK;
				default -> Sound.ENTITY_BREEZE_SHOOT;
			};
			for (Player listener : players()) listener.playSound(loc, effect, .72f, 1.12f);
			if (m == SLIME_BALL) p.setVelocity(loc.getDirection().multiply(.85).setY(.86));
			if (m == ECHO_SHARD) p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 120, 1));
			if (m == BLAZE_ROD) for (Player other : players()) {
				if (friendly(id, other.getUniqueId())) continue;
				var d = other.getLocation().subtract(loc).toVector();
				if (d.lengthSquared() < .01 || d.lengthSquared() > 64 || d.normalize().dot(loc.getDirection()) < .55) continue;
				other.setVelocity(d.multiply(1.25).setY(.55));
			}
			world.spawnParticle(Particle.CLOUD, p.getEyeLocation(), 18, .35, .25, .35, .06);
		}

		void event() {
			int k = ThreadLocalRandom.current().nextInt(3);
			for (Player p : players()) {
				if (k == 0) bonus = true;
				if (k == 1) p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 140, 0));
				if (k == 2) p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 140, 0));
				p.sendMessage(Component.text("云上奇遇 · " + new String[]{"补给时加发两份","七秒轻羽","七秒疾行"}[k], GOLD));
				p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, .8f);
			}
		}

		double distance(Player p) { return Math.hypot(p.getX() - .5, p.getZ() - .5); }

		@Override public void tick(int elapsed) {
			now = elapsed;
			if (now <= 0 || now % 10 != 0) return;
			if (events && now % 500 == 0) event();
			safe = Math.max(2.5, Math.min(SIDE * 1.5, (limit - now) * (SIDE * 1.5) / 1200));
			for (Player p : players()) {
				if (clock.due(now)) {
					if (!fishing || casts.remove(p.getUniqueId())) {
						if (fishing) p.playSound(p, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, .75f, 1.14f);
						supply(p);
					}
					if (bonus) { supply(p); supply(p); }
					if (clock.central(now) && distance(p) <= 2.5 && p.getY() >= Y) supply(p);
				}
				if (now % 20 == 0) {
					if (distance(p) > safe) p.damage(4);
					int remain = (limit - now) / 20;
					if (remain == 60) p.playSound(p, Sound.BLOCK_BELL_USE, .75f, .72f);
					if (remain > 0 && remain <= 5) Rooms.countdown(p, remain);
					String hint = (remain <= 60 ? " · 速往中心 " + (int)safe + " 格内" : "")
						+ (fishing ? (casts.contains(p.getUniqueId()) ? " · 已抛竿 " : " · 按潜行抛竿 ") : " · 补给 ")
						+ clock.seconds(now) + " 秒";
					p.sendActionBar(Component.text("存活 " + alive.size() + " · " + remain + " 秒" + hint, distance(p) > safe ? RED : GOLD));
				}
			}
			if (clock.due(now)) bonus = false;
			if (now >= limit && !alive.isEmpty()) {
				var winner = players().stream().max(Comparator.comparingDouble((Player p) -> p.getHealth())
					.thenComparingDouble(p -> -distance(p))).orElseThrow();
				win(side(winner.getUniqueId()));
			}
		}

		private void win(int winner) {
			for (Player p : players()) p.playSound(p,
				side(p.getUniqueId()) == winner ? Sound.ENTITY_PLAYER_LEVELUP : Sound.BLOCK_NOTE_BLOCK_BASS, .8f, 1);
			for (UUID id : roster) {
				if (side(id) == winner) ranks.put(id, 1);
				else ranks.putIfAbsent(id, 2);
			}
		}

		@Override public void out(UUID id) {
			if (!alive.remove(id)) return;
			Player out = Bukkit.getPlayer(id);
			if (out != null && out.getWorld() == world) out.playSound(out,Sound.BLOCK_NOTE_BLOCK_BASS,.7f,.65f);
			ranks.put(id, alive.size() + 1);
			if (alive.stream().map(this::side).distinct().count() == 1) win(side(alive.getFirst()));
		}
		@Override public Map<UUID,Integer> result() { return ranks.size() == roster.size() ? Map.copyOf(ranks) : Map.of(); }

		@Override public boolean usable(Player p, Material m) {
			return participant(p) && (BLOCKS.contains(m) || m == BOW || m == COOKED_BEEF || m == GOLDEN_APPLE);
		}
		@Override public boolean inside(Location l) {
			return l.getWorld() == world && Math.abs(l.getBlockX()) <= SIDE && Math.abs(l.getBlockZ()) <= SIDE
				&& l.getY() >= FLOOR && l.getY() < TOP + 4;
		}
		@Override public boolean editable(Location l) {
			if (!inside(l) || l.getBlockY() > TOP) return false;
			return BLOCKS.contains(l.getBlock().getType());
		}
		@Override public void changed(Location l) { edits.add(l); }
		@Override public void close() {
			running = false;
			for (Projectile shot : shots) if (shot.isValid()) shot.remove();
			for (var cell : edits) cell.getBlock().setType(AIR, false);
			if (current == this) current = null;
		}
	}
}
