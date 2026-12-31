package com.xiyuan.plugmc.newyear;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

/** 只随已加载的主城区块布置，不改方块，也不保存装饰实体。 */
final class FestivalSpots implements Listener {
	record Spot(String game, String title, double x, double z) {
		Location at(World world, double y) { return new Location(world, x, y, z); }
		boolean near(Player p) {
			if (game.equals("photo")) return FestivalPhoto.near(p.getLocation());
			return p.getWorld().getName().equals("hub") && p.getLocation().distanceSquared(at(p.getWorld(), 65)) <= 20.25;
		}
	}

	private static final List<Spot> SPOTS = List.of(
		new Spot("riddle", "入口谜灯", -16.5, 6.5),
		new Spot("riddle", "西市谜灯", -44.5, 6.5),
		new Spot("riddle", "桥头谜灯", -49.5, 44.35),
		new Spot("fortune", "梅影签筒", 55.5, 16.5),
		new Spot("photo", "岁华城 2027", 9.5, 30.5),
		new Spot("wish", "许愿树", -30.5, 37.5)
	);
	private final Map<Spot,List<Entity>> groups = new LinkedHashMap<>();
	private final FestivalTokens tokens;
	private final Riddles riddles;
	private final Fortunes fortunes;
	private final FestivalPhoto photo;
	private final WishTree tree;

	FestivalSpots(NewYearPlugin plugin, FestivalTokens tokens) {
		this.tokens = tokens;
		riddles = new Riddles(tokens, this);
		fortunes = new Fortunes(tokens, this);
		photo = new FestivalPhoto(plugin, tokens);
		tree = new WishTree(plugin, tokens, this);
		Bukkit.getPluginManager().registerEvents(this, plugin);
		Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, 10, 40);
	}

	static void run(Player p, String command) {
		p.closeInventory();
		if (!p.performCommand(command)) p.sendMessage("暂时无法打开，请稍后重试。");
	}

	static void back(Player p) {
		run(p, Bukkit.getPluginManager().isPluginEnabled("bulletin") ? "bulletin view suihua-2027" : "newyear");
	}

	boolean ready(Player p, String game) {
		if (tokens.open() && SPOTS.stream().anyMatch(s -> s.game.equals(game) && s.near(p))) return true;
		p.closeInventory();
		p.sendMessage(tokens.open() ? "请到现场再参加。" : "灯市还未开市或已经结束。");
		return false;
	}

	void travel(Player p, String game) {
		if (game.equals("wish") && !tokens.open()) {
			tree.open(p);
			return;
		}
		if (game.equals("fortune") && (!tokens.open() || Fortunes.received(tokens.history(p.getUniqueId()), EventJournal.day(FestivalClock.now())) != null)) {
			fortunes.open(p);
			return;
		}
		if (!tokens.open()) { p.sendMessage("活动未开放。"); return; }
		for (var s : SPOTS) if (s.game.equals(game) && s.near(p)) {
			activate(p, s);
			return;
		}
		run(p, "hub visit " + game);
	}

	private void activate(Player p, Spot spot) {
		if (!spot.near(p) || !tokens.open()) return;
		switch (spot.game) {
			case "riddle" -> riddles.open(p);
			case "fortune" -> fortunes.open(p);
			case "photo" -> photo.open(p);
			case "wish" -> tree.open(p);
		}
	}

	private void refresh() {
		var w = Bukkit.getWorld("hub");
		if (!tokens.open() || w == null || !w.getPersistentDataContainer().has(new NamespacedKey("hub", "grand_city"))) {
			close();
			return;
		}
		for (var s : SPOTS) {
			var at = s.at(w, 65.5);
			var members = groups.get(s);
			if (members != null && members.stream().allMatch(Entity::isValid)) continue;
			remove(s);
			if (!w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
			var list = new ArrayList<Entity>();
			groups.put(s, list);
			list.add(w.spawn(at, Interaction.class, hit -> {
				tag(hit);
				hit.setInteractionHeight(s.game.equals("wish") ? 2.55f : 1.85f);
				hit.setInteractionWidth(s.game.equals("wish") ? 2.55f : 1.05f);
				hit.setResponsive(true);
			}));
			decorate(s, w, list);
		}
	}

	private static void tag(Entity e) {
		e.setPersistent(false);
		e.addScoreboardTag("ny2027_scene");
		if (e instanceof Display d) d.setBrightness(new Display.Brightness(15, 15));
	}

	private static void block(List<Entity> list, Location at, Material type, float width, float height, float depth) {
		list.add(at.getWorld().spawn(at, BlockDisplay.class, d -> {
			tag(d);
			d.setBlock(type.createBlockData());
			d.setTransformation(new Transformation(new Vector3f(-width / 2, 0, -depth / 2), new Quaternionf(),
				new Vector3f(width, height, depth), new Quaternionf()));
		}));
	}

	private static void label(List<Entity> list, Location at, String text) {
		list.add(at.getWorld().spawn(at, TextDisplay.class, d -> {
			tag(d);
			d.text(EventCurrency.text(text, GOLD));
			d.setBillboard(Display.Billboard.CENTER);
			d.setLineWidth(260);
		}));
	}

	private static void decorate(Spot s, World w, List<Entity> list) {
		if (s.game.equals("wish")) {
			block(list, s.at(w, 65.5), CHERRY_WOOD, .21f, 2.5f, .21f);
			block(list, s.at(w, 67.86), CHERRY_WOOD, 2.6f, .2f, .21f);
			for (int i = -2; i <= 2; i++) {
				double x = i * .52, down = .18 * Math.abs(i);
				block(list, s.at(w, 67.45 - down).add(x,0,-.13), GOLD_BLOCK, .04f, .5f + (float) down, .04f);
				block(list, s.at(w, 66.65 - down).add(x,0,-.13), i == 0 ? PINK_CONCRETE : RED_CONCRETE, .31f, .86f, .08f);
				block(list, s.at(w, 66.73 - down).add(x,0,-.13), GOLD_BLOCK, .33f, .06f, .09f);
			}
			label(list, s.at(w, 68.17), "✦ 许愿树 · 右键红签");
			return;
		}
		if (s.game.equals("photo")) {
			for (int i = 0; i < 4; i++) {
				double x = 3.75 + 1.25 * i;
				block(list, new Location(w, x, 65.01, 27.5), GOLD_BLOCK, .92f, .04f, .92f);
				block(list, new Location(w, x, 65.05, 27.5), RED_CONCRETE, .72f, .02f, .72f);
			}
			block(list, s.at(w, 65), DARK_OAK_PLANKS, .15f, 1.33f, .15f);
			block(list, s.at(w, 66.25), POLISHED_BLACKSTONE, .95f, .63f, .54f);
			block(list, s.at(w, 66.32).add(0,0,.30), GOLD_BLOCK, .44f, .44f, .16f);
			block(list, s.at(w, 66.38).add(0,0,.40), PRISMARINE, .32f, .32f, .10f);
			block(list, s.at(w, 66.88).add(.27,0,0), RED_CONCRETE, .20f, .16f, .25f);
			label(list, s.at(w, 67.4), "岁华城 2027 · 右键相机");
			label(list, s.at(w, 67.08), "镜头朝北 ↑  站位朝南");
			return;
		}
		if (s.game.equals("fortune")) {
			block(list, s.at(w, 65), DARK_OAK_PLANKS, .72f, .8f, .72f);
			block(list, s.at(w, 65.8), GOLD_BLOCK, .86f, .08f, .86f);
			block(list, s.at(w, 65.88), RED_CONCRETE, .56f, .58f, .56f);
			block(list, s.at(w, 66.46), GOLD_BLOCK, .6f, .07f, .6f);
			for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++)
				block(list, s.at(w, 66.53).add(i * .14, 0, j * .14), BAMBOO_PLANKS, .09f, .35f + .07f * (i - j), .09f);
			label(list, s.at(w, 67.3), "✦ 梅影签筒 · 右键抽签");
			return;
		}
		block(list, s.at(w, 65.5), RED_NETHER_BRICKS, .12f, .56f, .12f);
		block(list, s.at(w, 65.94), GOLD_BLOCK, .45f, .12f, .45f);
		block(list, s.at(w, 66.06), RED_CONCRETE, .72f, .78f, .72f);
		block(list, s.at(w, 66.84), GOLD_BLOCK, .45f, .12f, .45f);
		if (s.z < 10) block(list, s.at(w, 66.96), CRIMSON_PLANKS, .1f, 1.05f, .1f);
		else block(list, s.at(w, 66.96).add(0,0,.39), CRIMSON_PLANKS, .12f, .12f, .9f);
		label(list, s.at(w, 67.3), "✦ " + s.title + " · 右键猜谜");
	}

	private void remove(Spot s) {
		var group = groups.remove(s);
		if (group != null) group.forEach(Entity::remove);
	}

	void close() { SPOTS.forEach(this::remove); }

	String status() {
		return "灯市互动点 " + groups.size() + "/" + SPOTS.size() + " 组已加载 · 题库 " + Riddles.BANK.size() + " 道";
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void touch(PlayerInteractEntityEvent e) {
		if (!(e.getRightClicked() instanceof Interaction hit) || e.getHand() != EquipmentSlot.HAND) return;
		for (var entry : groups.entrySet()) if (entry.getValue().contains(hit)) {
			e.setCancelled(true);
			activate(e.getPlayer(), entry.getKey());
			return;
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void touchAt(PlayerInteractAtEntityEvent e) { touch(e); }

	@EventHandler(priority = EventPriority.HIGHEST)
	public void lamp(PlayerInteractEvent e) {
		var b = e.getClickedBlock();
		if (b == null || !e.getAction().isRightClick() || e.getHand() != EquipmentSlot.HAND || !b.getWorld().getName().equals("hub")) return;
		for (var s : groups.keySet()) {
			if (!s.game.equals("riddle") || b.getX() != (int) Math.floor(s.x)) continue;
			boolean bridge = s.z > 10;
			if (b.getZ() != (bridge ? 45 : 6) || b.getY() < (bridge ? 65 : 68) || b.getY() > (bridge ? 67 : 71)) continue;
			e.setCancelled(true);
			activate(e.getPlayer(), s);
			return;
		}
	}
}
