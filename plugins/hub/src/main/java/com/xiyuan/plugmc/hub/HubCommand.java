package com.xiyuan.plugmc.hub;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /hub [back|info|check|parkour|bell|setspawn|build|save|blueprint|reload] */
public final class HubCommand implements CommandExecutor, TabCompleter {
	private static final List<String> SUBCOMMANDS = List.of(
		"back", "info", "visit", "check", "parkour", "bell", "setspawn", "build", "save", "blueprint", "reload"
	);
	private static final List<String> PARKOUR_SUBCOMMANDS = List.of("quit", "top", "best", "board");
	private static final List<String> BELL_SUBCOMMANDS =
		List.of("top", "week", "month", "settle", "board", "reset");
	private static final List<String> BLUEPRINT_SUBCOMMANDS = List.of("info", "delete");

	private final HubPlugin plugin;

	public HubCommand(HubPlugin plugin) {
		this.plugin = plugin;
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (args.length == 0) {
			Player player = requirePlayer(sender);
			if (player == null) {
				return true;
			}
			if (!plugin.hubWorld().isHub(player.getLocation())) {
				plugin.hubManager().enter(player);
			} else {
				player.teleport(plugin.hubWorld().spawn(plugin.settings()));
				player.sendMessage(HubText.component("&7已把你送回主城出生点。"));
				if (plugin.city() != null) GrandCity.guide(player);
			}
			return true;
		}

		String action = args[0].toLowerCase(Locale.ROOT);
		if (plugin.city() != null && List.of("build", "save", "blueprint").contains(action)) {
			sender.sendMessage(HubText.component("&7岁华城已启用，原大厅蓝本已归档，不在新城执行旧版存放操作。"));
			return true;
		}
		switch (action) {
			case "visit" -> {
				if (plugin.city() != null && sender instanceof Player p && p.hasPermission("hub.use"))
					plugin.city().visit(p, args.length > 1 ? args[1] : "");
			}
			case "back" -> {
				Player player = requirePlayer(sender);
				if (player != null) {
					plugin.hubManager().back(player);
				}
			}
			case "info" -> info(sender);
			case "check" -> check(sender);
			case "parkour" -> parkour(sender, args);
			case "bell" -> bell(sender, args);
			case "setspawn" -> setspawn(sender);
			case "build" -> build(sender);
			case "save" -> save(sender);
			case "blueprint" -> blueprint(sender, args);
			case "reload" -> reload(sender);
			default -> usage(sender, label);		}
		return true;
	}

	private void info(CommandSender sender) {
		if (!plugin.hubWorld().ready()) {
			sender.sendMessage(HubText.component("&c主城维度未加载。"));
			return;
		}
		HubConfig config = plugin.settings();
		Location spawn = plugin.hubWorld().spawn(config);
		sender.sendMessage(HubText.component("&6主城维度 &f" + plugin.hubWorld().world().getName()
			+ " &7（虚空生成，" + (plugin.city() == null ? (config.radius() * 2 + 1) + " 格宽大厅" : "岁华城 · 245×245 露天广场") + "）"));
		sender.sendMessage(HubText.component("&7出生点：&f"
			+ String.format("%.1f, %.1f, %.1f", spawn.getX(), spawn.getY(), spawn.getZ())
			+ " &7在线玩家：&f" + plugin.hubWorld().world().getPlayers().size()));
		sender.sendMessage(HubText.component("&7大厅已生成：&f"
			+ (plugin.marker().isBuilt() ? "是" : "否")
			+ " &7跑酷：&f" + (plugin.parkour() != null && plugin.parkour().course() != null
				? config.parkourEnabled() ? "已启用" : "已关闭"
				: "未生成")));
		sender.sendMessage(HubText.component("&7难度：&f" + plugin.hubWorld().world().getDifficulty()
			+ " &7锁血：&f" + config.lockHealth()
			+ " &7锁饱食度：&f" + config.lockFood()));
	}

	private void check(CommandSender sender) {
		if (!sender.hasPermission("hub.admin")) {
			sender.sendMessage(HubText.component("&c你没有权限自检主城大厅。"));
			return;
		}
		if (!plugin.hubWorld().ready()) {
			sender.sendMessage(HubText.component("&c主城维度未加载。"));
			return;
		}
		if (plugin.city() != null) {
			for (String line : plugin.city().check()) sender.sendMessage(HubText.component(line));
		} else {
			sender.sendMessage(HubText.component("&6主城大厅结构自检"));
			for (String line : HubLobby.verify(plugin.hubWorld().world(), plugin.settings(), plugin.marker().isBuilt())) {
				sender.sendMessage(HubText.component(line));
			}
			sender.sendMessage(HubText.component("&6主城蓝本自检"));
			for (String line : blueprintVerify()) sender.sendMessage(HubText.component(line));
		}
		ParkourManager parkour = plugin.parkour();
		if (parkour != null && parkour.course() != null) {
			sender.sendMessage(HubText.component("&6跑酷赛道自检"));
			for (String line : parkour.course().verify(plugin.hubWorld().world())) {
				sender.sendMessage(HubText.component(line));
			}
		}
		if (plugin.parkourBoard() != null) {
			sender.sendMessage(HubText.component("&6跑酷排行榜自检"));
			for (String line : plugin.parkourBoard().verifyLines()) {
				sender.sendMessage(HubText.component(line));
			}
		}
		if (plugin.bell() != null) {
			sender.sendMessage(HubText.component("&6敲钟排行榜自检"));
			for (String line : plugin.bell().verifyLines()) {
				sender.sendMessage(HubText.component(line));
			}
		}
	}

	/** 蓝本自检：文件在不在、区域多大、要不要提醒建筑师。 */
	private List<String> blueprintVerify() {
		List<String> lines = new java.util.ArrayList<>();
		HubBlueprint blueprint = plugin.blueprint();
		HubConfig config = plugin.settings();
		int[] size = blueprint.regionSize(config);
		if (size == null) {
			lines.add("&c✘ 蓝本区域配置无效 &7（检查 blueprint.min-x 等六项）");
			return lines;
		}
		lines.add((blueprint.exists() ? "&a✔ " : "&7· ") + "蓝本文件 &7"
			+ (blueprint.exists() ? "已保存" : "未保存（/hub build 会用内置默认样式）"));
		lines.add("&7区域：&f" + size[0] + "×" + size[1] + "×" + size[2] + " &7格");
		lines.add("&7说明：&f" + blueprint.describe(config));
		return lines;
	}

	private void parkour(CommandSender sender, String[] args) {
		Player player = requirePlayer(sender);
		if (player == null) {
			return;
		}
		ParkourManager parkour = plugin.parkour();
		if (parkour == null || parkour.course() == null) {
			player.sendMessage(HubText.component("&c跑酷赛道未启用，请联系管理员。"));
			return;
		}
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "join";
		switch (action) {
			case "join", "start" -> parkour.join(player);
			case "quit", "leave" -> parkour.quit(player, true);
			case "best" -> player.sendMessage(HubText.component("&6你的跑酷最佳成绩：&e" + parkour.bestOf(player)));
			case "top" -> {
				List<String> lines = parkour.topLines(10);
				if (lines.isEmpty()) {
					player.sendMessage(HubText.component("&7还没有人完成跑酷。"));
					return;
				}
				player.sendMessage(HubText.component("&6跑酷排行榜"));
				for (String line : lines) {
					player.sendMessage(HubText.component(line));
				}
			}
			case "board" -> {
				if (!player.hasPermission("hub.admin")) {
					player.sendMessage(HubText.component("&c你没有权限重建跑酷榜牌。"));
					return;
				}
				plugin.parkourBoard().rebuildBoard();
				player.sendMessage(HubText.component("&a跑酷榜牌已重建。"));
			}
			default -> player.sendMessage(HubText.component("&e用法：/hub parkour [quit|top|best|board]"));
		}
	}

	private void bell(CommandSender sender, String[] args) {
		BellRanking bell = plugin.bell();
		if (bell == null) {
			sender.sendMessage(HubText.component("&c敲钟功能未启用。"));
			return;
		}
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "top";
		switch (action) {
			case "top" -> {
				List<String> lines = bell.topLines(10);
				if (lines.isEmpty()) {
					sender.sendMessage(HubText.component("&7还没有人敲过钟。"));
					return;
				}
				sender.sendMessage(HubText.component("&6敲钟总数排名"));
				for (String line : lines) {
					sender.sendMessage(HubText.component(line));
				}
			}
			case "week" -> {
				sender.sendMessage(HubText.component("&6每周敲钟排名"));
				for (String line : bell.weekLines(10)) {
					sender.sendMessage(HubText.component(line));
				}
			}
			case "month" -> {
				sender.sendMessage(HubText.component("&6每月敲钟排名"));
				for (String line : bell.monthLines(10)) {
					sender.sendMessage(HubText.component(line));
				}
			}
			case "settle" -> {
				if (!sender.hasPermission("hub.admin")) {
					sender.sendMessage(HubText.component("&c你没有权限手动结算敲钟奖励。"));
					return;
				}
				String period = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "week";
				switch (period) {
					case "week" -> bell.settleWeeklyNow();
					case "month" -> bell.settleMonthlyNow();
					default -> {
						sender.sendMessage(HubText.component("&e用法：/hub bell settle <week|month>"));
						return;
					}
				}
				sender.sendMessage(HubText.component("&a已执行 " + period + " 结算（重置对应周期计数）。"));
			}
			case "board" -> {
				if (!sender.hasPermission("hub.admin")) {
					sender.sendMessage(HubText.component("&c你没有权限重建敲钟榜牌。"));
					return;
				}
				bell.rebuildBoards();
				sender.sendMessage(HubText.component("&a敲钟三块榜牌已重建。"));
			}
			case "reset" -> {
				if (!sender.hasPermission("hub.admin")) {
					sender.sendMessage(HubText.component("&c你没有权限清空敲钟记录。"));
					return;
				}
				if (args.length < 3) {
					sender.sendMessage(HubText.component("&e用法：/hub bell reset <玩家名>"));
					return;
				}
				sender.sendMessage(bell.reset(args[2])
					? HubText.component("&a已清空 &f" + args[2] + " &a的敲钟记录。")
					: HubText.component("&7没有找到 &f" + args[2] + " &7的敲钟记录。"));
			}
			default -> sender.sendMessage(HubText.component(
				"&e用法：/hub bell [top|week|month|settle <week|month>|board|reset <玩家名>]"));
		}
	}

	private void setspawn(CommandSender sender) {
		if (!sender.hasPermission("hub.admin")) {
			sender.sendMessage(HubText.component("&c你没有权限设置主城出生点。"));
			return;
		}
		Player player = requirePlayer(sender);
		if (player == null) {
			return;
		}
		if (!plugin.hubWorld().isHub(player.getLocation())) {
			player.sendMessage(HubText.component("&c请站在主城大厅里再执行该命令。"));
			return;
		}
		plugin.hubWorld().world().setSpawnLocation(player.getLocation());
		plugin.getConfig().set("spawn.x", player.getLocation().getX());
		plugin.getConfig().set("spawn.y", player.getLocation().getY());
		plugin.getConfig().set("spawn.z", player.getLocation().getZ());
		plugin.getConfig().set("spawn.yaw", (double) player.getLocation().getYaw());
		plugin.getConfig().set("spawn.pitch", (double) player.getLocation().getPitch());
		plugin.saveConfig();
		plugin.reloadSettings();
		player.sendMessage(HubText.component("&a主城出生点已更新。"));
	}

	private void build(CommandSender sender) {
		if (!sender.hasPermission("hub.admin")) {
			sender.sendMessage(HubText.component("&c你没有权限重建主城大厅。"));
			return;
		}
		if (!plugin.hubWorld().ready()) {
			sender.sendMessage(HubText.component("&c主城维度未加载。"));
			return;
		}
		boolean hasBlueprint = plugin.blueprint().exists();
		sender.sendMessage(HubText.component("&7正在重建主城大厅"
			+ (hasBlueprint ? "（按蓝本）" : "（内置默认样式）") + "…"));
		plugin.hubWorld().ensureLobby(plugin.settings(), true);
		plugin.ensureParkour(true);
		sender.sendMessage(HubText.component("&a主城大厅与跑酷赛道已重建。"));
	}

	/**
	 * 把主城当前的样子存成蓝本。
	 *
	 * <p>这是「让 /hub build 还原成建筑师改过的版本」的入口：先让建筑师改好，再执行它。
	 */
	private void save(CommandSender sender) {
		if (!sender.hasPermission("hub.admin")) {
			sender.sendMessage(HubText.component("&c你没有权限保存主城蓝本。"));
			return;
		}
		if (!plugin.hubWorld().ready()) {
			sender.sendMessage(HubText.component("&c主城维度未加载。"));
			return;
		}
		int[] size = plugin.blueprint().regionSize(plugin.settings());
		if (size == null) {
			sender.sendMessage(HubText.component("&c蓝本区域配置无效，检查 config.yml 的 blueprint.min-x 等六项。"));
			return;
		}
		sender.sendMessage(HubText.component("&7正在把当前主城存成蓝本（区域 "
			+ size[0] + "×" + size[1] + "×" + size[2] + "）…"));
		long volume = plugin.hubWorld().saveBlueprint(plugin.settings());
		if (volume <= 0) {
			sender.sendMessage(HubText.component("&c保存失败，看服务端日志。"));
			return;
		}
		sender.sendMessage(HubText.component("&a已保存蓝本：&f" + volume + " &a个方块。"
			+ " &7之后 /hub build 会按它还原。"));
	}

	private void blueprint(CommandSender sender, String[] args) {
		String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "info";
		switch (action) {
			case "info" -> sender.sendMessage(HubText.component(plugin.blueprint().describe(plugin.settings())));
			case "delete" -> {
				if (!sender.hasPermission("hub.admin")) {
					sender.sendMessage(HubText.component("&c你没有权限删除主城蓝本。"));
					return;
				}
				boolean removed = plugin.blueprint().delete();
				sender.sendMessage(HubText.component(removed
					? "&a蓝本已删除，下次 /hub build 会用内置默认样式。"
					: "&7没有蓝本可删。"));
			}
			default -> sender.sendMessage(HubText.component("&e用法：/hub blueprint [info|delete]"));
		}
	}

	private void reload(CommandSender sender) {
		if (!sender.hasPermission("hub.admin")) {
			sender.sendMessage(HubText.component("&c你没有权限重载主城配置。"));
			return;
		}
		plugin.reloadSettings();
		plugin.hubWorld().applyRules(plugin.settings());
		plugin.ensureParkour(false);
		sender.sendMessage(HubText.component("&a主城配置已重载（世界名修改需重启生效）。"));
	}

	private void usage(CommandSender sender, String label) {
		sender.sendMessage(HubText.component("&e用法：/" + label
			+ " [back|info|check|parkour|bell|setspawn|build|save|blueprint|reload]"));
	}

	private Player requirePlayer(CommandSender sender) {
		if (sender instanceof Player player) {
			if (!player.hasPermission("hub.use")) {
				player.sendMessage(HubText.component("&c你没有权限进入主城大厅。"));
				return null;
			}
			return player;
		}
		sender.sendMessage("只有玩家可以使用该命令。");
		return null;
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		if (args.length == 1) {
			String prefix = args[0].toLowerCase(Locale.ROOT);
			return SUBCOMMANDS.stream().filter(option -> option.startsWith(prefix)).toList();
		}
		if (args.length == 2 && args[0].equalsIgnoreCase("parkour")) {
			String prefix = args[1].toLowerCase(Locale.ROOT);
			return PARKOUR_SUBCOMMANDS.stream().filter(option -> option.startsWith(prefix)).toList();
		}
		if (args.length == 2 && args[0].equalsIgnoreCase("bell")) {
			String prefix = args[1].toLowerCase(Locale.ROOT);
			return BELL_SUBCOMMANDS.stream().filter(option -> option.startsWith(prefix)).toList();
		}
		if (args.length == 3 && args[0].equalsIgnoreCase("bell") && args[1].equalsIgnoreCase("settle")) {
			String prefix = args[2].toLowerCase(Locale.ROOT);
			return List.of("week", "month").stream().filter(option -> option.startsWith(prefix)).toList();
		}
		if (args.length == 2 && args[0].equalsIgnoreCase("blueprint")) {
			String prefix = args[1].toLowerCase(Locale.ROOT);
			return BLUEPRINT_SUBCOMMANDS.stream().filter(option -> option.startsWith(prefix)).toList();
		}
		return List.of();
	}
}
