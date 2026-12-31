package com.xiyuan.plugmc.ceremony;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.bukkit.configuration.file.YamlConfiguration;
import java.nio.file.*;
import java.util.*;
import static com.xiyuan.plugmc.ceremony.Registry.*;
import static org.junit.jupiter.api.Assertions.*;

class CeremonyTest {
	Show fresh(){
		var y=YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());
		return create("honors_2026",2026,y.getStringList("steps"),y.getStringList("prizes"));
	}
	@Test void script(){
		Show s=fresh();
		assertEquals(24,s.steps.size());assertEquals(10,s.prizes.size());
		assertEquals(s.prizes.keySet(),new HashSet<>(s.steps.stream().map(t->t.award).filter(n->!n.isEmpty()).toList()));
		for(var t:s.steps){
			assertFalse(t.ask.isEmpty());assertFalse(t.action.isEmpty());
			assertFalse(t.body.isEmpty());assertFalse(t.music.isEmpty());
			assertTrue(Desk.paginate(t.body).stream().allMatch(page->page.lines().count()<=11));
		}
		var longText="新岁🌟".repeat(300);
		assertEquals(longText,String.join("",Desk.paginate(longText)).replace("\n",""));
	}
	@Test void isolate(){
		var db=new Registry();var s=fresh();db.shows.put(s.id,s);
		s.state="进行中";s.index=8;s.team.add("active");
		var q=s.prizes.get("wealth");q.grants.put("active",new Grant());q.locked=true;
		var d=s.rehearsal();d.step().body="TEST";
		assertTrue(d.team.isEmpty());assertFalse(d.prizes.get("wealth").locked);assertTrue(d.prizes.get("wealth").grants.isEmpty());
		var old=JSON.fromJson(JSON.toJson(db),Registry.class).live();
		assertTrue(old.running());assertEquals(8,old.index);
		assertTrue(old.prizes.get("wealth").grants.containsKey("active"));
		assertNotEquals("TEST",old.steps.getFirst().body);
	}
	@Test void ballots(){
		Poll q=new Poll();q.open=true;q.until=System.currentTimeMillis()+30000;
		q.candidates.put("a","甲");q.candidates.put("b","乙");
		assertThrows(IllegalStateException.class,()->q.cast("a","anonymous1","a"));
		assertThrows(IllegalStateException.class,()->q.cast("a","anonymous1","c"));
		q.cast("a","anonymous1","b");q.cast("b","anonymous2","a");
		assertEquals(List.of("a","b"),q.leaders());
		assertFalse(q.ballots.containsKey("a"));
		q.cast("b","anonymous2","");assertEquals(List.of("b"),q.leaders());
		q.cast("a","anonymous1","");assertTrue(q.leaders().isEmpty());
		q.until=0;assertThrows(IllegalStateException.class,()->q.cast("a","anonymous1","b"));
	}
	@Test void snapshot(@TempDir Path path)throws Exception{
		var q=new Prize();q.scores.put("a","2");q.scores.put("b","2.00");q.scores.put("c","1.99");
		assertEquals(List.of("a","b"),Honors.leaders(q));
		Files.writeString(path.resolve("2026-11.jsonl"),"""
			{"timestamp":2,"reason":"MARKET_BUY","entries":[{"account":"player:a","delta":-2},{"account":"player:b","delta":1.94}]}
			{"timestamp":4,"reason":"ORDER_FILL","entries":[{"account":"player:a","delta":1}]}
			{"timestamp":3,"reason":"PAY","entries":[{"account":"player:a","delta":4}]}
			""");
		var sales=Honors.turnover(path,2026,3);
		assertEquals(1,sales.size());assertEquals("1.94",sales.get("b").toString());
	}
}
