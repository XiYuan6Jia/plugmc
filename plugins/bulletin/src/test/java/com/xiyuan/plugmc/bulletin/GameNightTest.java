package com.xiyuan.plugmc.bulletin;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class GameNightTest {
	@TempDir Path dir;
	@Test void honorsScheduleReplacesOnlyEarlierGameReminders() throws Exception {
		Path root = Path.of("src/main/resources");
		Board b = new Board(Files.copy(root.resolve("board.yml"),dir.resolve("honors.yml")));
		var party = YamlConfiguration.loadConfiguration(root.resolve("party.yml").toFile());
		var notice = YamlConfiguration.loadConfiguration(root.resolve("honors.yml").toFile());
		GameNight.release(b,party);
		b.change(y -> y.set(GameNight.ROOT+"schedule.return",List.of("2026-12-31 23:00","旧提示")));
		GameNight.honors(b,party,notice);
		GameNight.honors(b,party,notice);
		b.reload();
		var p = b.post(GameNight.ID,false);
		assertTrue(GameNight.plan(p.c()).contains("22:50"));
		assertFalse(GameNight.plan(p.c()).contains("23:00"));
		assertTrue(GameNight.plan(p.c()).contains("23:50"));
		assertEquals(3,b.post("honors-2026",false).guides().size());
		b.change(y->{
			y.set("posts.honors-2026.rules","23:25 合影");
			y.set("posts.honors-2026.title","今夜有你 · 2026 年度荣誉盛典");
			y.set("posts.honors-launch.sections.活动更新","今夜有你");
		});
		GameNight.honors(b,party,notice);
		int rev=b.data.getInt("posts.honors-2026.revision");
		GameNight.honors(b,party,notice);
		b.reload();
		assertEquals(rev,b.data.getInt("posts.honors-2026.revision"));
		assertTrue(b.data.getString("posts.honors-2026.rules").contains("23:28"));
		assertFalse(b.data.saveToString().contains("今夜有你"));
	}
	@Test void tourReleaseIsAtomicAndIdempotent() throws Exception {
		Path root = Path.of("src/main/resources");
		Board b = new Board(Files.copy(root.resolve("board.yml"),dir.resolve("tour.yml")));
		var city = YamlConfiguration.loadConfiguration(root.resolve("board.yml").toFile());
		var party = YamlConfiguration.loadConfiguration(root.resolve("party.yml").toFile());
		var update = YamlConfiguration.loadConfiguration(root.resolve("tour.yml").toFile());
		GameNight.release(b, party);
		String key = GameNight.ROOT + "guides.pillars.steps";
		b.change(y -> y.set(key, "运营自定义规则"));
		assertThrows(IllegalArgumentException.class, () -> b.tour(city, party, update));
		assertFalse(b.data.contains("posts.tour-jump"));
		b.change(y -> y.set(key, party.getString(key)));
		b.tour(city, party, update);
		b.tour(city, party, update);
		assertEquals(List.of("city","pillars"),b.data.getStringList("posts.tour-jump.links"));
	}

	@Test void soundUpdatePreservesOperatorEditsAndRejectsDraftConflict() throws Exception {
		Path root = Path.of("src/main/resources");
		Board b = new Board(Files.copy(root.resolve("board.yml"),dir.resolve("sounds.yml")));
		var bundled = YamlConfiguration.loadConfiguration(root.resolve("party.yml").toFile());
		GameNight.release(b,bundled);
		String guard = GameNight.ROOT + "guides.gourd_guard.";
		b.change(y -> {
			y.set("posts.arcade-sounds",null);
			y.set(guard+"sound-tip",null);
			y.set(guard+"steps","自定义路线");
			y.set("drafts.arcade-sounds.title","运营草稿");
			y.set("drafts.arcade-sounds.type","update");
		});
		assertThrows(IllegalArgumentException.class, () -> GameNight.release(b,bundled));
		b.change(y -> y.set("drafts.arcade-sounds",null));
		GameNight.release(b,bundled);
		GameNight.release(b,bundled);
		b.reload();
		assertEquals(2,b.data.getInt(GameNight.ROOT+"revision"));
		assertEquals("自定义路线",b.data.getString(guard+"steps"));
		assertTrue(b.data.getString(guard+"sound-tip").contains("火炮"));
		assertNotNull(b.post("arcade-sounds",false));
	}
	@Test void installPreservesEditsAndOnlyAlertsOncePerWindow() throws Exception {
		Path root = Path.of("src/main/resources");
		Board b = new Board(Files.copy(root.resolve("board.yml"),dir.resolve("test.yml")));
		var bundled = YamlConfiguration.loadConfiguration(root.resolve("party.yml").toFile());
		GameNight.release(b,bundled);
		String path = GameNight.ROOT + "schedule.finish";
		b.change(y -> {
			y.set(GameNight.ROOT + "published","2026-12-31 15:00");
			y.set(path,List.of("2026-12-31 22:47","收尾"));
			y.set(GameNight.ROOT+"guides.builders",null);
			y.set(GameNight.ROOT+"guides.gourd_guard",null);
			y.set("posts.arcade-second",null);
			y.set("routes.guard-room",null);
		});
		GameNight.release(b,bundled);
		GameNight.release(b,bundled);
		b.reload();
		assertEquals(2,b.data.getInt(GameNight.ROOT+"revision"));
		assertNotNull(b.route("guard-room"));
		assertEquals(4,b.post("arcade-second",false).sections().size());
		var p = b.post(GameNight.ID,false);
		assertEquals(5,p.guides().size());
		assertTrue(GameNight.plan(p.c()).contains("22:47"));
		long at = Board.parse("2026-12-31 22:47");
		assertNull(GameNight.due(p,at-1));
		assertEquals("finish",GameNight.due(p,at+59999));
		assertNull(GameNight.due(p,at+60000));
		assertNull(GameNight.due(p,Board.parse("2026-12-31 23:50")));
		assertThrows(IllegalArgumentException.class,() -> b.change(y -> y.set(path,List.of("2026-12-31 23:30","收尾"))));
		b.change(y -> y.set(GameNight.ROOT + "party-reminders",false));
		assertNull(GameNight.due(b.post(GameNight.ID,false),at));
	}
}
