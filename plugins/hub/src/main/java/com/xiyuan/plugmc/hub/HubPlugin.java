package com.xiyuan.plugmc.hub;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

/**
 * 主城大厅插件：开机时创建（或加载）虚空维度 hub，按配置生成大厅建筑，
 * 提供 /hub（进入）、/hub back（返回原位置）以及建造/PvP/刷怪保护。
 */
public final class HubPlugin extends JavaPlugin {
	private HubConfig settings;
	private GrandCity city;
	private boolean grandLayout;
	private HubWorld hubWorld;
	private HubMarker marker;
	private HubBlueprint blueprint;
	private HubManager hubManager;
	private HubTeleportManager teleports;
	private HubVitals vitals;
	private HubReturns hubReturns;
	private ParkourManager parkour;
	private ParkourCourse parkourCourse;
	private BellRanking bell;
	private ParkourBoard parkourBoard;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		grandLayout = new java.io.File(getDataFolder(), "grand-city.enabled").isFile();
		reloadSettings();

		hubWorld = new HubWorld(this);
		marker = new HubMarker(this);
		blueprint = new HubBlueprint(getDataFolder());
		if (!hubWorld.load(settings)) {
			getLogger().log(Level.SEVERE, "主城维度 " + settings.worldName() + " 创建失败，插件将被禁用");
			getServer().getPluginManager().disablePlugin(this);
			return;
		}
		boolean firstCity = false;
		if (grandLayout || hubWorld.world().getPersistentDataContainer().has(GrandCity.KEY)) {
			grandLayout = true;
			reloadSettings();
			city = new GrandCity(this);
			firstCity = city.install();
			city.start();
		} else {
			hubWorld.ensureLobby(settings, false);
		}

		hubReturns = new HubReturns(getDataFolder(), getLogger());
		hubReturns.load();
		hubManager = new HubManager(this, hubReturns);
		teleports = new HubTeleportManager(this);
		getServer().getPluginManager().registerEvents(teleports, this);
		vitals = new HubVitals(this);
		vitals.start();

		parkour = new ParkourManager(this);
		parkour.load();
		ensureParkour(firstCity);
		getServer().getPluginManager().registerEvents(new HubListener(this), this);
		getServer().getPluginManager().registerEvents(new SightseeingJump(this), this);

		// 敲钟与跑酷两块榜牌：都在主城维度里，跟着 hub 一起启停
		bell = new BellRanking(this);
		bell.load();
		getServer().getPluginManager().registerEvents(bell, this);
		parkourBoard = new ParkourBoard(this);
		getServer().getPluginManager().registerEvents(parkourBoard, this);
		Bukkit.getScheduler().runTaskLater(this, () -> {
			bell.ensureBoard();
			parkourBoard.ensureBoard();
		}, 40L);
		// 榜牌不每秒重画，只做「缺了就补」；内容变了由各自的 refresh 立即推
		Bukkit.getScheduler().runTaskTimer(this, () -> {
			bell.tick();
			parkourBoard.tick();
		}, 100L, 100L);
		// 周期结算：每秒查一次水位，跨过周日/月初就发奖金并清对应周期的计数
		bell.startSettleTask();

		PluginCommand command = getCommand("hub");
		if (command != null) {
			HubCommand executor = new HubCommand(this);
			command.setExecutor(executor);
			command.setTabCompleter(executor);
		} else {
			getLogger().warning("命令 hub 未在 plugin.yml 中注册");
		}

		getLogger().info("主城大厅 已启用（维度 " + settings.worldName()
			+ "，出生点 " + settings.spawnX() + "," + settings.spawnY() + "," + settings.spawnZ() + "）");
	}

	@Override
	public void onDisable() {
		if (city != null) city.stop();
		if (bell != null) {
			bell.save();
			bell = null;
		}
		if (parkourBoard != null) {
			parkourBoard = null;
		}
		if (vitals != null) {
			vitals.stop();
			vitals = null;
		}
		getLogger().info("主城大厅 已停用");
	}

	GrandCity city() {
		return city;
	}

	void setHubSpawn(Location at) {
		hubWorld.world().setSpawnLocation(at);
		getConfig().set("spawn.x", at.getX());
		getConfig().set("spawn.y", at.getY());
		getConfig().set("spawn.z", at.getZ());
		getConfig().set("spawn.yaw", (double) at.getYaw());
		getConfig().set("spawn.pitch", (double) at.getPitch());
		saveConfig();
		reloadSettings();
	}

	public void reloadSettings() {
		if (grandLayout) {
			getConfig().set("parkour.board.x", GrandCity.COURSE_EDGE + 10.5);
		}
		this.settings = HubConfig.load(getConfig());
	}

	public HubConfig settings() {
		return settings;
	}

	public HubWorld hubWorld() {
		return hubWorld;
	}

	public HubMarker marker() {
		return marker;
	}

	public HubBlueprint blueprint() {
		return blueprint;
	}

	public HubManager hubManager() {
		return hubManager;
	}

	public HubTeleportManager teleports() {
		return teleports;
	}

	public HubVitals vitals() {
		return vitals;
	}

	public HubReturns hubReturns() {
		return hubReturns;
	}

	public ParkourManager parkour() {
		return parkour;
	}

	public BellRanking bell() {
		return bell;
	}

	public ParkourBoard parkourBoard() {
		return parkourBoard;
	}

	/**
	 * 按配置准备跑酷赛道：已存在时只重建轨迹索引，force 时重新摆放方块。
	 */
	public void ensureParkour(boolean force) {
		if (!settings.parkourEnabled()) {
			getLogger().info("跑酷赛道已关闭（parkour.enabled=false）");
			return;
		}
		parkourCourse = new ParkourCourse(hubWorld.world(), settings, grandLayout ? GrandCity.COURSE_EDGE : settings.radius());
		if (!force && marker.isParkourBuilt()) {
			parkour.course(parkourCourse);
			return;
		}
		long start = System.currentTimeMillis();
		parkourCourse.build();
		marker.markParkourBuilt();
		parkour.course(parkourCourse);
		getLogger().info("跑酷赛道已生成（" + parkourCourse.platformCount() + " 段跳台，"
			+ parkourCourse.checkpointCount() + " 个检查点），用时 "
			+ (System.currentTimeMillis() - start) + " ms");
	}
}
