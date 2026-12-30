package com.xiyuan.plugmc.bulletin;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.UUID;

import static com.xiyuan.plugmc.bulletin.Board.*;
import static org.junit.jupiter.api.Assertions.*;

class BoardTest {
	@TempDir Path dir;

	private Board board() throws Exception {
		return new Board(Files.copy(Path.of("src/main/resources/board.yml"),dir.resolve("board.yml")));
	}

	@Test void firstEditionAndEditableCopy() throws Exception {
		var b = board();
		assertEquals(2,b.visible(Long.MAX_VALUE).size());
		var post = b.post("suihua-2027",false);
		assertEquals(17,post.guides().size());
		assertEquals(9,post.guides().stream().filter(g -> LIVE.equals(post.guide(g).getString("status"))).count());
		assertEquals(SOON,post.guide("riddle").getString("status"));
		b.change(y -> {
			copy(y,"posts.suihua-2027","drafts.suihua-2027");
			y.set("drafts.suihua-2027.guides.shop.title","测试");
		});
		b.reload();
		assertNotEquals("测试",b.post("suihua-2027",false).guide("shop").getString("title"));
		assertEquals("测试",b.post("suihua-2027",true).guide("shop").getString("title"));
		assertEquals("suihua-2027",b.visible(Long.MAX_VALUE).getFirst().id());
	}

	@Test void timeBoundaryAndReminderWindows() {
		var c = new YamlConfiguration();
		c.set("type","event");
		c.set("start","2027-01-01 00:00");
		c.set("end","2027-01-02 00:00");
		var post = new Post("test",c);
		assertEquals(SOON,post.state(post.start()-1));
		assertEquals(LIVE,post.state(post.start()));
		assertEquals(ENDED,post.state(post.end()));
		assertEquals("new",Readers.stage(post,post.start()-3600001,60,120));
		assertEquals("before",Readers.stage(post,post.start()-3600000,60,120));
		assertEquals("ending",Readers.stage(post,post.end()-7200000,60,120));
		assertEquals("new",Readers.stage(post,post.end()-60,0,0));
		c.set("paused",true);
		assertEquals(PAUSED,post.state(post.start()));
		c.set("state","archive");
		assertEquals(ENDED,post.state(post.start()));
		assertThrows(Exception.class,() -> parse("2027-02-29 07:30"));
	}

	@Test void readProgressIsByUuidAndRevision() throws Exception {
		var b = board();
		var f = dir.resolve("readers.yml");
		var readers = new Readers(f,b);
		var post = b.post("winter-update",false);
		var id = UUID.randomUUID();
		var other = UUID.randomUUID();
		readers.seen(post,other);
		readers.read(post,id);
		readers.read(post,id);
		readers.toggle(id);
		readers.participate(id,post.id(),"one");
		readers.participate(id,post.id(),"two");
		readers.save();
		readers = new Readers(f,b);
		assertEquals("已读 1 / 2 人 · 50%",readers.stats(post));
		assertTrue(readers.muted(id));
		assertEquals(1,readers.participants(post));
		assertTrue(readers.unread(post,other));
		assertFalse(readers.unread(post,id));
		b.change(y -> y.set("posts.winter-update.revision",2));
		assertTrue(readers.unread(b.post("winter-update",false),id));
	}

	@Test void withdrawalAndInvalidEditsAreSafe() throws Exception {
		var b = board();
		long initial = b.generation;
		assertThrows(IllegalArgumentException.class,() -> b.change(y -> y.set("posts.suihua-2027.end","2020-01-01 00:00")));
		assertThrows(IllegalArgumentException.class,() -> b.change(y -> y.set("posts.suihua-2027.guides.shop.route","missing")));
		assertEquals(initial,b.generation);
		b.change(y -> y.set("posts.winter-update.state","withdrawn"));
		assertEquals(1,b.visible(Long.MAX_VALUE).size());
		b.change(y -> y.set("posts.suihua-2027.published","2030-01-01 00:00"));
		assertTrue(b.visible(parse("2029-12-31 23:59")).isEmpty());
		assertNull(b.post("winter-update.sections",false));
	}

	@Test void longPagesKeepAllCharacters() {
		String original = "🏮岁华城的灯笼".repeat(100);
		assertEquals(original,String.join("",Page.wrap(original)));
		assertEquals(43,Page.grid(27));
	}
}
