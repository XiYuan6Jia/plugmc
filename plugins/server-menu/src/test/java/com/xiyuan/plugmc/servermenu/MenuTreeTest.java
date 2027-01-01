package com.xiyuan.plugmc.servermenu;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MenuTreeTest {
	@Test void layoutAndNavigation() {
		var reached = new HashSet<String>();
		visit("main", reached);
		assertEquals(MenuTree.PAGES.keySet(), reached);
		assertEquals(List.of("小游戏中心", "金币游艺", "跑酷"), labels("community"));
		assertEquals(List.of("商店与市场", "我的经济", "金融资讯", "设置"), labels("economy"));
		assertEquals(List.of("申请传送", "世界传送", "我的传送点"), labels("travel"));
		assertEquals(List.of("生存世界", "主城大厅", "生存世界导航", "巨构世界导航", "主城导航"), labels("travel-worlds"));
		assertEquals(List.of("账户与物品", "交易与生产", "我的形象", "我的传送点", "个人设置"), labels("mine"));
		assertEquals("admin-menu.use", MenuTree.PAGES.get("main").entries().getLast().permission());
		assertEquals("survival_last_exit", MenuTree.PAGES.get("travel-worlds").entries().getFirst().action());
		assertEquals("overworld_spawn", MenuTree.PAGES.get("travel-survival-nav").entries().getLast().action());
	}

	@Test void parkourOffersBothServersWithoutSkippingConfirmation() {
		var entry = MenuTree.PAGES.get("community").entries().getLast();
		assertEquals(24, entry.slot());
		assertEquals("page", entry.action());
		assertEquals("parkour", entry.target());
		var choices = MenuTree.PAGES.get(entry.target()).entries();
		assertEquals(List.of("Dimension Dash", "螺旋高塔 3"), labels(entry.target()));
		assertEquals(List.of(12, 14), choices.stream().map(MenuTree.Entry::slot).toList());
		assertEquals(List.of("/dash", "/spiral"), choices.stream().map(MenuTree.Entry::action).toList());
	}

	private List<String> labels(String id) {
		return MenuTree.PAGES.get(id).entries().stream().map(MenuTree.Entry::title).toList();
	}

	private void visit(String id, HashSet<String> reached) {
		if (!reached.add(id)) return;
		var page = MenuTree.PAGES.get(id);
		assertNotNull(page, id);
		var used = new HashSet<Integer>();
		if (id.equals("main")) used.add(14);
		else {
			used.add(page.rows() * 9 - 9);
			used.add(page.rows() * 9 - 5);
		}
		for (var e : page.entries()) {
			assertTrue(e.slot() >= 0 && e.slot() < page.rows() * 9 && used.add(e.slot()), e.title());
			if (e.action().equals("page")) visit(e.target(), reached);
			assertNotEquals("console_command", e.action());
		}
	}

	@Test void onlyVanillaDimensionsShareTheExit() {
		for (String key : List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"))
			assertTrue(SurvivalReturn.survival(key));
		for (String key : List.of("minecraft:hub", "plugmc:mega", "minecraft:arcade_pillars", "custom:overworld"))
			assertFalse(SurvivalReturn.survival(key));
	}
}
