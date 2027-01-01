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

	@Test void koiAppendOnlyOnce() throws Exception {
		var b=board();
		var bundled=YamlConfiguration.loadConfiguration(new java.io.File("src/main/resources/board.yml"));
		b.change(y -> {
			y.set("posts.suihua-2027.guides.koi", null);
			y.set("posts.january-lanterns", null);
			y.set("routes.koi", null);
			y.set("posts.winter-koi", null);
			y.set("posts.suihua-2027.guides.wish.title","原有心愿签");
		});
		int rev=b.data.getInt("posts.suihua-2027.revision");
		b.release(bundled,"koi");
		b.release(bundled,"koi");
		assertEquals(rev+1,b.data.getInt("posts.suihua-2027.revision"));
		assertEquals("原有心愿签",b.data.getString("posts.suihua-2027.guides.wish.title"));
		assertEquals("newyear koi",b.data.getStringList("routes.koi").get(1));
	}

	@Test void firstEditionAndEditableCopy() throws Exception {
		var b = board();
		assertEquals(Board.keys(b.data,"posts").size(),b.visible(Long.MAX_VALUE).size());
		var post = b.post("suihua-2027",false);
		assertEquals(18,post.guides().size());
		assertEquals(15,post.guides().stream().filter(g -> LIVE.equals(post.guide(g).getString("status"))).count());
		assertEquals(LIVE,post.guide("riddle").getString("status"));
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
		assertFalse(b.visible(Long.MAX_VALUE).stream().anyMatch(p -> p.id().equals("winter-update")));
		b.change(y -> y.set("posts.suihua-2027.published","2030-01-01 00:00"));
		assertFalse(b.visible(parse("2029-12-31 23:59")).stream().anyMatch(p -> p.id().equals("suihua-2027")));
		assertNull(b.post("winter-update.sections",false));
	}

	@Test void incrementalReleasePreservesDraftsAndHistory() throws Exception {
		var b = board();
		var defaults = b.data;
		b.change(y -> {
			y.set("posts.suihua-2027.revision", 11);
			y.set("posts.suihua-2027.guides.riddle.title", "改过的标题");
			y.set("posts.suihua-2027.guides.riddle.status", SOON);
			y.set("posts.winter-riddle", null);
			y.set("posts.january-lanterns", null);
			y.set("routes.riddle", null);
			copy(y,"posts.suihua-2027","drafts.suihua-2027");
		});
		b.release(defaults, "riddle");
		b.release(defaults, "riddle");
		b.reload();
		assertEquals(12, b.data.getInt("posts.suihua-2027.revision"));
		assertEquals("改过的标题", b.data.getString("posts.suihua-2027.guides.riddle.title"));
		assertEquals(SOON, b.data.getString("history.suihua-2027.v11.guides.riddle.status"));
		assertEquals(SOON, b.data.getString("drafts.suihua-2027.guides.riddle.status"));
		assertEquals(LIVE, b.data.getString("posts.suihua-2027.guides.riddle.status"));
	}

	@Test void januaryOnlyOnce() throws Exception {
		var b = board();
		var source = b.data;
		String event = "posts.suihua-2027";
		b.change(y -> {
			y.set("posts.january-lanterns",null);
			y.set("routes.bell-month",null);
			y.set(event+".revision",12);
			y.set(event+".end","2027-01-02 00:00");
			y.set(event+".guides.wish.title","我的许愿树");
			copy(y,event,"drafts.suihua-2027");
		});
		b.january(source);
		b.january(source);
		b.reload();
		assertEquals(13,b.data.getInt(event+".revision"));
		assertEquals("我的许愿树",b.data.getString(event+".guides.wish.title"));
		assertEquals("2027-01-06 00:00",b.data.getString(event+".end"));
		assertEquals("2027-01-02 00:00",b.data.getString("history.suihua-2027.v12.end"));
		assertEquals("2027-01-02 00:00",b.data.getString("drafts.suihua-2027.end"));
		assertEquals("hub bell month",b.data.getStringList("routes.bell-month").get(1));
	}

	@Test void longPagesKeepAllCharacters() {
		String original = "🏮岁华城的灯笼".repeat(100);
		assertEquals(original,String.join("",Page.wrap(original)));
		assertEquals(43,Page.grid(27));
	}
}
