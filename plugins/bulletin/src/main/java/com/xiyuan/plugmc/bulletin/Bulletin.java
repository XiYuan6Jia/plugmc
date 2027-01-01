package com.xiyuan.plugmc.bulletin;

import com.xiyuan.plugmc.ui.MenuSound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.logging.Level;

import static net.kyori.adventure.text.format.NamedTextColor.*;

public final class Bulletin extends JavaPlugin implements Listener, BulletinService {
	static final String ADMIN = "bulletin.admin";
	Board board;
	Readers readers;
	Views views;
	Editor editor;
	private final Set<UUID> joining = new HashSet<>();

	@Override public void onEnable() {
		try {
			var folder = getDataFolder().toPath();
			if (!folder.resolve("board.yml").toFile().exists()) saveResource("board.yml", false);
			board = new Board(folder.resolve("board.yml"));
			readers = new Readers(folder.resolve("readers.yml"), board);
			views = new Views(this);
			editor = new Editor(this);
			Bukkit.getPluginManager().registerEvents(this, this);
			Bukkit.getPluginManager().registerEvents(editor, this);
			if (Bukkit.getPluginManager().isPluginEnabled("arcade"))
				Bukkit.getPluginManager().registerEvents(new Participation(this), this);
			Bukkit.getScheduler().runTaskTimer(this, () -> {
				long now = System.currentTimeMillis();
				var post = board.post(GameNight.ID, false);
				String key = GameNight.due(post, now);
				if (key != null) for (var p : Bukkit.getOnlinePlayers())
					if (!joining.contains(p.getUniqueId())) readers.party(p, post, key, now);
			}, 60, 200);
			Bukkit.getServicesManager().register(BulletinService.class, this, this, ServicePriority.Normal);
			Bukkit.getScheduler().runTaskTimer(this, this::flush, 100, 100);
			Bukkit.getScheduler().runTaskTimer(this, () -> {
				for (Player p : Bukkit.getOnlinePlayers()) {
					if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Page page && page.generation == board.generation)
						page.timers.forEach(Runnable::run);
				}
			}, 20, 20);
			Bukkit.getScheduler().runTaskTimer(this, () -> {
				for (Player p : Bukkit.getOnlinePlayers())
					if (!joining.contains(p.getUniqueId())) readers.remind(p, System.currentTimeMillis());
			}, 1200, 1200);
			getLogger().info("活动公告 已启用 · " + status());
		} catch (Exception e) {
			getLogger().log(Level.SEVERE, "活动公告未加载，请检查公告和阅读记录", e);
			Bukkit.getPluginManager().disablePlugin(this);
		}
	}

	private void flush() {
		try { if (readers != null) readers.save(); }
		catch (Exception e) { getLogger().log(Level.SEVERE, "阅读记录保存失败，稍后重试", e); }
	}

	@Override public void onDisable() { flush(); }

	@Override public int active() {
		long now = System.currentTimeMillis();
		return (int) board.visible(now).stream().filter(p -> p.event() && Board.LIVE.equals(p.state(now))).count();
	}

	@Override public int unread(UUID id) {
		long now = System.currentTimeMillis();
		return (int) board.visible(now).stream().filter(p -> !Board.ENDED.equals(p.state(now)) && readers.unread(p,id)).count();
	}

	@Override public boolean recordParticipation(UUID id, String topic, String guide) {
		if (!Bukkit.isPrimaryThread() || id == null || !Board.valid(guide)) return false;
		var post = board.post(topic, false);
		long now = System.currentTimeMillis();
		if (post == null || !post.event() || !post.published() || post.publishedAt() > now || !post.guides().contains(guide)
			|| !Board.LIVE.equals(board.guideState(post, post.guide(guide), now))) return false;
		readers.participate(id,topic,guide);
		return true;
	}

	static Component link(String label, String action, NamedTextColor color) {
		return Component.text(" [" + label + "]", color).clickEvent(ClickEvent.runCommand("/bulletin " + action));
	}

	private String status() {
		var posts = board.visible(System.currentTimeMillis());
		return "公开 " + posts.size() + " 篇 · 进行中 " + active() + " 项 · 指南 "
			+ posts.stream().mapToInt(p -> p.guides().size()).sum() + " 项";
	}

	@EventHandler public void join(PlayerJoinEvent e) {
		var player = e.getPlayer();
		joining.add(player.getUniqueId());
		Bukkit.getScheduler().runTaskLater(this, () -> {
			if (!player.isOnline()) return;
			joining.remove(player.getUniqueId());
			readers.remind(player, System.currentTimeMillis());
		}, 150);
	}

	@EventHandler public void quit(PlayerQuitEvent e) {
		joining.remove(e.getPlayer().getUniqueId());
		flush();
	}

	@EventHandler public void click(InventoryClickEvent e) {
		if (!(e.getView().getTopInventory().getHolder(false) instanceof Page page)) return;
		e.setCancelled(true);
		var p = page.player;
		int slot = e.getRawSlot();
		var action = page.clicks.get(slot);
		if (action == null || e.getWhoClicked() != p || (!e.isLeftClick() && !e.isRightClick())) return;
		Bukkit.getScheduler().runTask(this, () -> {
			if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != page) return;
			if (page.generation != board.generation || page.admin && !p.hasPermission(ADMIN)) {
				p.sendMessage(Component.text("公告内容或权限有变化，已刷新。", YELLOW));
				views.home(p);
				return;
			}
			(slot == 53 ? MenuSound.CLOSE : slot == 45 ? MenuSound.BACK : slot == 46 || slot == 52 ? MenuSound.PAGE : MenuSound.OPEN).play(p);
			try { action.run(); }
			catch (IllegalArgumentException ex) { p.sendMessage(Component.text(ex.getMessage(), RED)); }
		});
	}

	@EventHandler public void drag(InventoryDragEvent e) {
		if (e.getView().getTopInventory().getHolder(false) instanceof Page) e.setCancelled(true);
	}

	void reload(CommandSender sender) {
		try {
			board.reload();
			sender.sendMessage("活动公告重载成功 · " + status());
		} catch (Exception e) { sender.sendMessage("保留原公告，重载失败 · " + e.getMessage()); }
	}

	private org.bukkit.configuration.file.YamlConfiguration template(String name) throws Exception {
		try (var in = java.util.Objects.requireNonNull(getResource(name))) {
			var y = new org.bukkit.configuration.file.YamlConfiguration();
			y.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
			return y;
		}
	}

	@Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		String op = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
		if (Set.of("admin","reload","check","cancel","input").contains(op) && !sender.hasPermission(ADMIN)) {
			sender.sendMessage("没有公告管理权限。");
			return true;
		}
		if (op.equals("release") && sender instanceof ConsoleCommandSender && args.length == 2 && args[1].equals("january")) {
			try {
				board.reload();
				if (FestivalLink.time(false,0)!=Board.parse("2027-01-06 00:00") || FestivalLink.midnightEnd()!=Board.parse("2027-01-02 00:00"))
					throw new IllegalArgumentException("请先核对灯市及红包时间");
				board.january(template("board.yml"));
				sender.sendMessage("已核对元旦续场公告");
			} catch (Exception ex) { sender.sendMessage("发布失败 "+ex.getMessage()); }
			return true;
		}
		if (op.equals("release") && sender instanceof ConsoleCommandSender && args.length == 2 && args[1].equals("ceremony")) {
			try {
				board.reload();
				GameNight.honors(board, template("party.yml"), template("honors.yml"));
				sender.sendMessage("荣誉盛典与游戏局集合时间已核对");
			} catch (Exception ex) { sender.sendMessage("发布失败 " + ex.getMessage()); }
			return true;
		}
		if (op.equals("release") && sender instanceof ConsoleCommandSender && args.length == 2 && args[1].equals("tour")) {
			try {
				board.reload();
				board.tour(template("board.yml"), template("party.yml"), template("tour.yml"));
				sender.sendMessage("登高观景与空手开局公告已核对");
			} catch (Exception ex) { sender.sendMessage("发布失败 " + ex.getMessage()); }
			return true;
		}
		if (op.equals("release") && sender instanceof ConsoleCommandSender && args.length == 2 && java.util.Set.of("menu-spawn", "menu-tree", "parkour-menu").contains(args[1])) {
			try {
				board.reload();
				GameNight.releaseMenuUpdate(board, template(args[1] + ".yml"), args[1]);
				sender.sendMessage("菜单更新公告已核对");
			} catch (Exception ex) { sender.sendMessage("发布失败 " + ex.getMessage()); }
			return true;
		}
		if (op.equals("release") && sender instanceof ConsoleCommandSender && args.length == 2) {
			try (var in = java.util.Objects.requireNonNull(getResource(args[1].equals("arcade") ? "party.yml" : "board.yml"))) {
				var bundled = new org.bukkit.configuration.file.YamlConfiguration();
				bundled.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
				board.reload();
				if (args[1].equals("arcade")) {
					GameNight.release(board, bundled);
					sender.sendMessage("老友游戏局与游艺楼更新已核对");
					return true;
				}
				board.release(bundled, args[1]);
				sender.sendMessage("专题已核对 " + args[1] + " · 第 " + board.data.getInt("posts.suihua-2027.revision") + " 版");
			} catch (Exception ex) { sender.sendMessage("发布失败 " + ex.getMessage()); }
			return true;
		}
		if (op.equals("reload")) { reload(sender); return true; }
		if (op.equals("check")) {
			Board.validate(board.data);
			sender.sendMessage("活动公告自检通过 · " + status());
			for (var post : board.visible(System.currentTimeMillis())) {
				long n = post.guides().stream().filter(g -> Board.LIVE.equals(board.guideState(post, post.guide(g), System.currentTimeMillis()))).count();
				sender.sendMessage(post.title() + " · 可参与 " + n + " · " + readers.stats(post)
					+ (post.event() ? " · 参与 " + readers.participants(post) + " 人" : ""));
			}
			return true;
		}
		if (!(sender instanceof Player p)) { sender.sendMessage(status()); return true; }
		switch (op) {
			case "admin" -> editor.home(p);
			case "cancel" -> editor.submit(p,"cancel");
			case "input" -> editor.submit(p,String.join(" ",Arrays.copyOfRange(args,1,args.length)));
			case "current" -> views.current(p);
			case "rewards" -> views.list(p, Views.Tab.REWARDS, "", 0);
			case "updates" -> views.list(p, Views.Tab.UPDATES, "", 0);
			case "guides" -> views.list(p, Views.Tab.GUIDES, "", 0);
			case "view" -> {
				var post = args.length == 2 ? board.post(args[1], false) : null;
				if (post != null && (post.published() || post.archive()) && post.publishedAt() <= System.currentTimeMillis())
					views.open(p, post, false, () -> views.home(p));
				else p.sendMessage(Component.text("这篇公告暂不可见。", GRAY).append(link("公告首页", "", GOLD)));
			}
			case "later" -> {
				readers.later(p.getUniqueId());
				p.sendMessage(Component.text("已推迟提醒一小时。", GRAY).append(link("公告首页", "", GOLD)));
			}
			case "mute" -> {
				readers.toggle(p.getUniqueId());
				p.sendMessage("普通公告提醒已" + (readers.muted(p.getUniqueId()) ? "关闭" : "开启"));
			}
			default -> views.home(p);
		}
		return true;
	}
}
