package com.xiyuan.plugmc.newyear;

import org.bukkit.Material;
import org.bukkit.OfflinePlayer;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import static org.bukkit.Statistic.*;

/** 测试服这份 Paper 存档始于 2026 年，存档累计值只在跨年前采集。 */
record YearRecord(long first, long ticks, long walk, long swim, long wings, long rail, long jumps,
	long diamonds, long fish, long bells, long workbench, long chests, long deaths, long sleeps) {

	static YearRecord capture(OfflinePlayer p) {
		return new YearRecord(p.getFirstPlayed(), p.getStatistic(PLAY_ONE_MINUTE),
			(long) p.getStatistic(WALK_ONE_CM) + p.getStatistic(SPRINT_ONE_CM),
			p.getStatistic(SWIM_ONE_CM), p.getStatistic(AVIATE_ONE_CM), p.getStatistic(MINECART_ONE_CM),
			p.getStatistic(JUMP), (long) p.getStatistic(MINE_BLOCK, Material.DIAMOND_ORE)
				+ p.getStatistic(MINE_BLOCK, Material.DEEPSLATE_DIAMOND_ORE),
			p.getStatistic(FISH_CAUGHT), p.getStatistic(BELL_RING), p.getStatistic(CRAFTING_TABLE_INTERACTION),
			p.getStatistic(CHEST_OPENED), p.getStatistic(DEATHS), p.getStatistic(SLEEP_IN_BED));
	}

	String highlight() {
		if (bells > 0) return "你敲过 " + bells + " 次钟。\n今年的最后一声，\n留给新年的你。";
		if (rail > 0 && rail > wings && rail > walk) return "这一年的远路，\n有铁轨替你记着。";
		if (wings > walk && wings > 0) return "你飞过的路，比\n脚下走过的还长。";
		if (fish > diamonds && fish > 0) return "水面一动，收竿！\n你的渔获比挖到的\n钻石矿还多。";
		if (diamonds > 0) return "火把照到蓝色矿点\n的那一刻，你还\n记得吗？";
		if (workbench > 0) return "工作台上的九个格子，\n装下了多少个点子？";
		return "哪怕只停留了片刻，\n这里也有你的足迹。";
	}

	private static String distance(long cm) {
		return cm >= 100000 ? String.format(Locale.ROOT, "%.2f 千米", cm / 100000.0) : cm / 100 + " 米";
	}

	List<YearBooks.Page> pages(String name, boolean live) {
		String date = first > 0 && first < FestivalClock.MIDNIGHT
			? DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日").withZone(FestivalClock.ZONE).format(Instant.ofEpochMilli(first))
			: "日期未保存";
		long minutes = ticks / 1200;
		return List.of(
			new YearBooks.Page("你的方块时光", live ? "2026 · 实时预览" : "2026 · 年末留存",
				name + "\n\n首次到访记录\n" + date + "\n\n游戏内累计时长\n"
					+ minutes / 60 + " 小时 " + minutes % 60 + " 分\n\n按本服存档统计"),
			new YearBooks.Page("走过的路", "02  /  远行",
				"步行与疾跑\n" + distance(walk) + "\n游泳  " + distance(swim)
					+ "\n鞘翅  " + distance(wings) + "\n矿车  " + distance(rail)
					+ "\n\n双脚离开地面\n跳跃 " + jumps + " 次"),
			new YearBooks.Page("背包里的日子", "03  /  日常",
				"挖过的钻石矿\n含深层 " + diamonds + " 块\n钓到鱼 " + fish + " 条\n\n打开工作台 " + workbench + " 次"
					+ "\n打开箱子 " + chests + " 次\n上床 " + sleeps + " 次\n死亡 " + deaths + " 次"),
			new YearBooks.Page("写给明年的你", "04  /  尾声",
				highlight() + "\n\n主城的灯已经挂好。\n愿你出门有奇遇，\n回程有一盏灯。\n\n二〇二六年冬")
		);
	}
}
