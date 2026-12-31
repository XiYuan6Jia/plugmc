package com.xiyuan.plugmc.bulletin;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class GameNightTest {
	@TempDir Path dir;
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
