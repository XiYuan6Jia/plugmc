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
		if (active && args.length > 0 && args[0].equalsIgnoreCase("newyear")) {
			if (args.length == 2) {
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
		if (active) page.button(13, FIREWORK_ROCKET, GOLD, "短期专项  ·  新年活动验收",
			() -> checklist(p), ReviewProgress.read(p).summary(), "主城、人偶、音乐、读物和三地烟花");
		page.button(28, LANTERN, AQUA, "主城自检", () -> run(p, "hub check"), "检查地标与人偶");
		page.button(30, BARREL, AQUA, "商业街状态", () -> run(p, "bazaar status"), "查看摊位分配");
		page.button(32, GOLD_INGOT, AQUA, "经济自检", () -> run(p, "eco doctor"), "检查账本与托管");
		page.button(34, END_CRYSTAL, AQUA, "巨构自检", () -> run(p, "mega check"), "查看维度和观景点");
		page.show(p, () -> run(p, "menu"));
	}

	private void checklist(Player p) {
		var progress = ReviewProgress.read(p);
		var page = new AdminPage("新年活动验收  ·  " + progress.summary());
		page.button(4, BOOK, GOLD, "我的验收记录", null, "每行一组，点击项目查看验收方法",
			"第一行 主城建筑    第二行 人偶动作", "第三行 音乐读物    第四行 跨年演出", "实际体验后再确认，可随时撤销");
		for (Review item : Review.values()) {
			var mark = progress.get(item);
			page.button(item.slot(), mark == PASSED ? LIME_DYE : mark == ISSUE ? RED_DYE : item.icon,
				mark.color, (item.ordinal() + 1) + "  " + item.title, () -> detail(p, item),
				mark.label + "  ·  " + item.hint, "点击查看详情");
		}
		var next = progress.next(null, PENDING);
		var issue = progress.next(null, ISSUE);
		page.button(48, CLOCK, YELLOW, next == null ? "已检查全部项目" : "继续验收", next == null ? null : () -> detail(p, next),
			next == null ? progress.summary() : next.title);
		page.button(50, ANVIL, RED, "复查待修项", issue == null ? null : () -> detail(p, issue),
			issue == null ? "暂无待修项" : issue.title);
		page.show(p, () -> home(p));
	}

	private void detail(Player p, Review item) {
		var page = new AdminPage("专项验收  ·  " + (item.ordinal() + 1) + " / " + Review.values().length);
		var current = ReviewProgress.read(p).get(item);
		page.button(4, item.icon, current.color, item.title + "  ·  " + current.label, null, item.hint);
		boolean show = item == Review.REHEARSAL;
		page.button(13, show ? FIREWORK_ROCKET : SPYGLASS, show ? RED : AQUA,
			show ? "确认启动全服预演" : item.point != null ? "前往查看" : "开始体验",
			() -> experience(p, item), show ? "同时影响三地，正式场前自动锁定" : "只体验，不更改验收结果");
		if (item == Review.HUB_SKY || item == Review.MEGA || item == Review.OVERWORLD || item == Review.COUNTDOWN)
			page.button(15, CLOCK, GOLD, "前往预演确认页", () -> detail(p, Review.REHEARSAL));
		if (item == Review.TOWERS || item == Review.RETURN || item == Review.REHEARSAL || item == Review.COURSE)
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
		page.show(p, () -> checklist(p));
	}

	private void decide(Player p, Review item, ReviewProgress.Mark mark) {
		ReviewProgress.save(p, item, mark);
		var progress = ReviewProgress.read(p);
		p.sendMessage(Component.text(item.title + "  ·  " + mark.label + "   " + progress.summary(), mark.color));
		var next = progress.next(item, PENDING);
		if (mark == PENDING || next == null) checklist(p);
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
		if (item.point != null || item == Review.OVERWORLD) {
			visit(p, item);
		} else if (item.command.startsWith("newyear music") && !p.getWorld().getName().equals("hub")) {
			if (visit(p, Review.HUB_SKY)) p.performCommand(item.command);
		} else if (!p.performCommand(item.command)) {
			p.sendMessage(Component.text("该功能暂不可用。", RED));
		}
		links(p, item);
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
