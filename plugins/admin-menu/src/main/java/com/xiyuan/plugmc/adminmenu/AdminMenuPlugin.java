package com.xiyuan.plugmc.adminmenu;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.plugin.java.JavaPlugin;

import static com.xiyuan.plugmc.adminmenu.ReviewProgress.Mark.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

public final class AdminMenuPlugin extends JavaPlugin implements Listener {
	private static final String ACCESS = "admin-menu.use";
	private boolean active;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		active = getConfig().getBoolean("newyear-2027");
		getServer().getPluginManager().registerEvents(this, this);
		getLogger().info("管理员菜单 已启用 · " + status());
	}

	private String status() {
		return active ? "新年活动验收 " + Review.values().length + " 项" : "新年活动验收已归档";
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (!sender.hasPermission(ACCESS)) return true;
		if (!(sender instanceof Player p)) {
			sender.sendMessage(status());
			return true;
		}
		if (args.length > 0 && args[0].equalsIgnoreCase("arcade")) {
			ArcadeReview.open(p, args);
			return true;
		}
		if (active && args.length > 0 && args[0].equalsIgnoreCase("newyear")) {
			if (args.length == 2) {
				if ("pending".equalsIgnoreCase(args[1]) || "issues".equalsIgnoreCase(args[1])) {
					checklist(p, "pending".equalsIgnoreCase(args[1]) ? PENDING : ISSUE);
					return true;
				}
				for (Review item : Review.values()) {
					if (item.name().equalsIgnoreCase(args[1])) {
						detail(p, item);
						return true;
					}
				}
			}
			checklist(p);
		} else home(p);
		return true;
	}

	@EventHandler
	public void click(InventoryClickEvent e) {
		if (!(e.getView().getTopInventory().getHolder(false) instanceof AdminPage page)) return;
		e.setCancelled(true);
		if (!(e.getWhoClicked() instanceof Player p) || (!e.isLeftClick() && !e.isRightClick())) return;
		int slot = e.getRawSlot();
		if (slot < 0 || slot >= page.getInventory().getSize()) return;
		getServer().getScheduler().runTask(this, () -> {
			if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != page) return;
			if (!p.hasPermission(ACCESS)) {
				p.closeInventory();
				return;
			}
			page.select(p, slot);
		});
	}

	@EventHandler
	public void drag(InventoryDragEvent e) {
		if (e.getView().getTopInventory().getHolder(false) instanceof AdminPage) e.setCancelled(true);
	}

	private void home(Player p) {
		var page = new AdminPage("管理员菜单");
		page.button(4, NETHER_STAR, GOLD, "服务器管理", null, "所有操作使用你自己的权限");
		if (p.hasPermission("bulletin.admin") && Bukkit.getPluginManager().isPluginEnabled("bulletin"))
			page.button(11, BELL, GOLD, "活动公告管理", () -> run(p, "bulletin admin"), "专题、更新、发布、阅读统计和提醒");
		if (p.hasPermission("arcade.admin") && Bukkit.getPluginManager().isPluginEnabled("arcade"))
			page.button(19, GRASS_BLOCK, AQUA, "世界与维度管理", () -> run(p, "arcade worlds"), "查看分组、性能与保护状态");
		if (p.hasPermission("arcade.admin") && Bukkit.getPluginManager().isPluginEnabled("arcade")) {
			page.button(17, FIREWORK_STAR, GOLD, "小游戏管理", () -> run(p, "arcade admin"), "房间、恢复、开关与性能");

		}
		if (p.hasPermission("newyear.admin") && Bukkit.getPluginManager().isPluginEnabled("newyear"))
			page.button(15, FISHING_ROD, GOLD, "锦鲤活动管理", () -> run(p, "newyear koi admin"), "概率、保底、赐福、编号、放生与统计");
		if (p.hasPermission("ceremony.admin") && Bukkit.getPluginManager().isPluginEnabled("ceremony")) {
			page.button(9, WRITABLE_BOOK, GOLD, "活动与典礼管理", () -> run(p, "ceremony"), "主持手册 · 流程 · 颁奖 · 音乐与舞台");
			page.button(21, ENDER_PEARL, AQUA, "集体传送管理", () -> run(p, "ceremony gather"), "常驻 · 组队、集合与返程");

		}
		if (p.hasPermission("hub.admin")) {
			page.button(23, RESPAWN_ANCHOR, GOLD, "设置主城出生点", () -> run(p, "hub setspawn"), "将当前位置设为出生点");
			page.button(25, BRICKS, RED, "重建主城大厅", () -> run(p, "server-menu:menu hub-rebuild"), "需要再次确认");
			page.button(37, LANTERN, AQUA, "主城自检", () -> run(p, "hub check"), "检查地标与人偶");
		}
		if (p.hasPermission("server-menu.admin"))
			page.button(29, COMPARATOR, GOLD, "经济管理", () -> run(p, "server-menu:menu eco-admin"));
		if (p.hasPermission("stock.admin"))
			page.button(31, COMMAND_BLOCK, GOLD, "交易所管理", () -> run(p, "stock manage"));
		if (p.hasPermission("lowhp.admin"))
			page.button(33, NOTE_BLOCK, GOLD, "重发低血量资源包", () -> run(p, "lowhp pack"));
		if (p.hasPermission("newyear.admin") && Bukkit.getPluginManager().isPluginEnabled("newyear"))
			page.button(13, GOLD_NUGGET, GOLD, "活动商店与通宝管理", () -> run(p, "newyear admin"), "发放、流水、限购、销量、样品及自检");
		page.button(39, BARREL, AQUA, "商业街状态", () -> run(p, "bazaar status"), "查看摊位分配");
		page.button(41, GOLD_INGOT, AQUA, "经济自检", () -> run(p, "eco doctor"), "检查账本与托管");
		page.button(43, END_CRYSTAL, AQUA, "巨构自检", () -> run(p, "mega check"), "查看维度和观景点");
		page.show(p, () -> run(p, "menu"));
	}

	private void checklist(Player p) {
		checklist(p, null);
	}

	private void filters(Player p, AdminPage page, ReviewProgress progress, int pending, int issues) {
		var todo = progress.items(PENDING);
		var fixes = progress.items(ISSUE);
		page.button(pending, WRITABLE_BOOK, YELLOW, "只看待验  ·  " + todo.size() + " 项",
			() -> checklist(p, PENDING), todo.stream().limit(5).map(i -> (i.ordinal() + 1) + "  " + i.title).toArray(String[]::new));
		page.button(issues, ANVIL, RED, "只看待修  ·  " + fixes.size() + " 项",
			() -> checklist(p, ISSUE), "打开需要复查的项目列表");
	}

	private void checklist(Player p, ReviewProgress.Mark filter) {
		checklist(p, filter, 0);
	}

	private void checklist(Player p, ReviewProgress.Mark filter, int offset) {
		var progress = ReviewProgress.read(p);
		var items = progress.items(filter);
		if (offset >= items.size()) offset = 0;
		final int start = offset;
		var page = new AdminPage(filter == null ? "新年活动验收  ·  " + progress.summary()
			: "新年活动  ·  " + filter.label + " " + items.size() + " 项");
		page.button(4, BOOK, GOLD, items.isEmpty() ? "暂无" + filter.label + "项目" : "我的验收记录", null,
			"点击项目进入详情，实际体验后再确认", "保留原项目编号，可随时撤销结论");
		if (start > 0) page.button(46, PAPER, YELLOW, "上一页", () -> checklist(p, filter, start - 28));
		if (start + 28 < items.size()) page.button(52, GOLD_NUGGET, YELLOW, filter == null ? "下一页 · 商店与玩法" : "下一页",
			() -> checklist(p, filter, start + 28));
		for (int index = start; index < Math.min(start + 28, items.size()); index++) {
			Review item = items.get(index);
			var mark = progress.get(item);
			int slot = filter == null ? item.slot() : Review.values()[index].slot();
			page.button(slot, mark == PASSED ? LIME_DYE : mark == ISSUE && filter == null ? RED_DYE : item.icon,
				mark.color, (item.ordinal() + 1) + "  " + item.title, () -> detail(p, item),
				mark.label + "  ·  " + item.hint, "点击查看详情");
		}
		if (filter != null) {
			page.button(49, FIREWORK_ROCKET, GOLD, "全部验收项目", () -> checklist(p));
			page.show(p, () -> checklist(p));
			return;
		}
		filters(p, page, progress, 2, 6);
		var next = progress.next(null, PENDING);
		var issue = progress.next(null, ISSUE);
		page.button(48, CLOCK, YELLOW, next == null ? "已检查全部项目" : "继续验收", next == null ? null : () -> detail(p, next),
			next == null ? progress.summary() : next.title);
		page.button(50, ANVIL, RED, "复查待修项", issue == null ? null : () -> detail(p, issue),
			issue == null ? "暂无待修项" : issue.title);
		page.show(p, () -> home(p));
	}

	private void detail(Player p, Review item) {
		var page = new AdminPage((item.ordinal() + 1) + " / " + Review.values().length + "  ·  " + item.title);
		var current = ReviewProgress.read(p).get(item);
		page.button(4, item.icon, current.color, item.title + "  ·  " + current.label, null, item.hint);
		boolean show = item == Review.REHEARSAL;
		String action = switch (item) {
			case STRUCTURE -> "运行主城自检";
			case MUTE -> "打开音乐设置";
			case RETURN -> "② 返回进城前的位置";
			case REHEARSAL -> "确认启动全服预演";
			default -> item.point != null ? "前往查看" : "开始体验";
		};
		page.button(13, show ? FIREWORK_ROCKET : item == Review.RETURN ? COMPASS : SPYGLASS, show ? RED : AQUA,
			action,
			() -> experience(p, item), show ? "同时影响三地，正式场前自动锁定"
				: item == Review.STRUCTURE ? "在聊天栏上滑查看结构、落脚点和人偶数量" : "只体验，不更改验收结果");
		if (item == Review.MUTE) {
			page.button(11, RED_WOOL, RED, "个人静音", () -> audio(p, "off"), "进入主城并关闭自己的配乐");
			page.button(15, LIME_WOOL, GREEN, "恢复音乐", () -> audio(p, "on"), "恢复自己的主城配乐");
		}
		if (item == Review.RETURN) {
			page.button(11, LANTERN, GOLD, "① 进入主城听音乐", () -> {
				p.closeInventory();
				if (visit(p, Review.HUB_SKY)) p.performCommand("newyear music");
				links(p, item);
			}, "听到音乐后点聊天栏回到本项，再点击返程");
		}
		if (item == Review.HUB_SKY || item == Review.MEGA || item == Review.OVERWORLD || item == Review.COUNTDOWN)
			page.button(15, CLOCK, GOLD, "前往预演确认页", () -> detail(p, Review.REHEARSAL));
		if (item == Review.TOWERS || item == Review.REHEARSAL || item == Review.COURSE)
			page.button(11, LANTERN, GOLD, "前往钟阁露台", () -> {
				p.closeInventory();
				visit(p, Review.PLAZA);
				links(p, item);
			}, "可在露台观察楼上人偶、预演或测试返程");
		page.button(29, LIME_CONCRETE, GREEN, "通过并继续", () -> decide(p, item, PASSED), "打开下一项，等待你点击体验");
		page.button(31, RED_CONCRETE, RED, "待修并继续", () -> decide(p, item, ISSUE), "可在清单中复查");
		page.button(33, LIGHT_GRAY_CONCRETE, GRAY, "撤销结论", () -> decide(p, item, PENDING), "只重置本项");
		var all = Review.values();
		page.button(48, PAPER, YELLOW, "上一项", () -> detail(p, all[(item.ordinal() + all.length - 1) % all.length]));
		page.button(50, PAPER, YELLOW, "下一项", () -> detail(p, all[(item.ordinal() + 1) % all.length]));
		page.show(p, () -> checklist(p, null, item.ordinal() / 28 * 28));
	}

	private void decide(Player p, Review item, ReviewProgress.Mark mark) {
		boolean rechecking = ReviewProgress.read(p).get(item) == ISSUE;
		ReviewProgress.save(p, item, mark);
		var progress = ReviewProgress.read(p);
		p.sendMessage(Component.text(item.title + "  ·  " + mark.label + "   " + progress.summary(), mark.color));
		var next = progress.next(item, rechecking ? ISSUE : PENDING);
		if (mark == PENDING || next == null || next == item) checklist(p);
		else detail(p, next);
	}

	private static Component link(String text, String command) {
		return Component.text(" [" + text + "]", YELLOW).clickEvent(ClickEvent.runCommand(command));
	}

	private void run(Player p, String command) {
		p.closeInventory();
		if (!p.performCommand(command)) p.sendMessage(Component.text("该功能暂不可用。", RED));
		if (!command.equals("menu")) p.sendMessage(link("管理员菜单", "admin-menu"));
	}

	private void experience(Player p, Review item) {
		p.closeInventory();
		if (item == Review.RETURN && !p.getWorld().getName().equals("hub")) {
			p.sendMessage(Component.text("请先点击第 ① 步进入主城，听到音乐后再返程。", YELLOW));
			links(p, item);
			return;
		}
		if (item.point != null || item == Review.OVERWORLD) {
			if (visit(p, item) && item == Review.SNOW) p.performCommand("newyear shop");
		} else if (item.command.startsWith("newyear music") && !p.getWorld().getName().equals("hub")) {
			if (visit(p, Review.HUB_SKY)) p.performCommand(item.command);
		} else if (!p.performCommand(item.command)) {
			p.sendMessage(Component.text("该功能暂不可用。", RED));
		}
		links(p, item);
	}

	private void audio(Player p, String action) {
		if (!p.getWorld().getName().equals("hub") && !visit(p, Review.HUB_SKY)) return;
		p.performCommand("newyear music " + action);
		detail(p, Review.MUTE);
	}

	private void links(Player p, Review item) {
		p.sendMessage(Component.text(item.title + "  ·  " + item.hint, GOLD)
			.append(Component.newline()).append(link("回到本项确认", "admin-menu newyear " + item.name()))
			.append(link("验收清单", "admin-menu newyear")));
	}

	private boolean visit(Player p, Review item) {
		boolean overworld = item == Review.OVERWORLD;
		if (!p.hasPermission("admin-menu.travel") || (!overworld && !p.hasPermission("hub.use"))) {
			p.sendMessage(Component.text("没有验收传送权限。", RED));
			return false;
		}
		var world = overworld ? Bukkit.getWorld(NamespacedKey.minecraft("overworld")) : Bukkit.getWorld("hub");
		if (world == null || !overworld && !world.getPersistentDataContainer().has(new NamespacedKey("hub", "grand_city"))) {
			p.sendMessage(Component.text("验收场地未就绪。", RED));
			return false;
		}
		var at = world.getSpawnLocation();
		if (overworld) {
			at = at.toBlockLocation().add(.5, 0, .5);
			at.setYaw(180);
			at.setPitch(-48);
		} else {
			var spot = item.point;
			at = new org.bukkit.Location(world, spot.x() + .5, spot.y(), spot.z() + .5, spot.yaw(), spot.pitch());
		}
		var feet = at.getBlock();
		if (!feet.getRelative(0, -1, 0).getType().isSolid() || !feet.isEmpty() || !feet.getRelative(0, 1, 0).isEmpty()) {
			p.sendMessage(Component.text("落脚点被占用或悬空，已取消传送。", RED));
			return false;
		}
		if (!p.teleport(at)) {
			p.sendMessage(Component.text("未能到达验收点。", RED));
			return false;
		}
		return true;
	}
}
