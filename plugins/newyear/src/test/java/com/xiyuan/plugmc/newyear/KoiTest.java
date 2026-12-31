package com.xiyuan.plugmc.newyear;

import com.xiyuan.plugmc.hub.KoiPond;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalTitles.Badge.*;
import static org.junit.jupiter.api.Assertions.*;

class KoiTest {
	final KoiRules rules=KoiRules.read(YamlConfiguration.loadConfiguration(new File("src/main/resources/koi.yml")));
	final UUID uid=UUID.randomUUID();
	final long t=FestivalClock.MIDNIGHT-1200000;
	final Random miss=new Random() { public int nextInt(int bound) { return bound-1; } };
	Entry cast(long n,String pool,int g) {
		return new Entry(n,t,uid,"A",ANGLING,"koi",pool,0,0,new KoiLog.Catch(g,770,5010,true).encode());
	}

	@Test void naturalOddsBeforePity() {
		for (long now:new long[]{rules.start()-1,rules.start(),rules.end()}) {
			var rng=new Random(2727);
			int[] bins=new int[7];
			KoiLog empty=new KoiLog();
			for (int i=0;i<500000;i++) bins[rules.draw(empty,"SPRING",now,rng)]++;
			for (int i=0;i<7;i++) {
				double scale=now!=rules.start() ? 1 : i>=3 ? 2 : 2./3;
				double expected=50*rules.weights().get(i)*scale;
				assertEquals(expected,bins[i],Math.sqrt(expected)*5);
			}
		}
	}

	@Test void pitySurvivesRestartAndChangesOfPond(@TempDir Path root) throws Exception {
		var j=new EventJournal(root,FestivalGoods.COINS);
		for (int i=1;i<=4;i++) j.record(cast(i,"SPRING",0));
		var log=KoiLog.of(new EventJournal(root,FestivalGoods.COINS).all());
		assertEquals(3,rules.draw(log,"JADE",t,miss));
		log.add(cast(5,"JADE",3));
		for (int i=0;i<9;i++) log.add(cast(6+i,"JADE",1));
		assertEquals(3,rules.draw(log,"JADE",t,miss));
		for (int i=0;i<7;i++) log.add(cast(15+i,"SPRING",4));
		assertEquals(3,rules.draw(log,"SPRING",t,miss));
		assertEquals(2,rules.draw(log,"MOON",t,miss));
	}

	@Test void oneFishOneReleaseEvenWhilePending(@TempDir Path root) throws Exception {
		var j=new EventJournal(root,FestivalGoods.COINS);
		j.record(cast(1,"MOON",3));
		String serial=KoiItems.serial(1);
		var other=UUID.randomUUID();
		var release=new Entry(2,t,other,"B",RELEASE,"koi","JADE",2,2,serial);
		j.prepare(release);
		assertTrue(new EventJournal(root,FestivalGoods.COINS).reserved(serial));
		var log=KoiLog.of(List.of(release));
		assertTrue(log.fits(10,20,t));
		assertFalse(log.fits(20,20,t));
		assertTrue(log.fits(20,20,FestivalClock.MIDNIGHT));
		assertTrue(log.found.isEmpty());
	}

	@Test void onlyRealCatchesUnlockAllTenAndSevenTitles() {
		List<Entry> rows=new ArrayList<>();
		rows.add(new Entry(1,t,uid,"A",SAMPLE,"koi","MOON",0,0,"6/100/100/true"));
		assertTrue(FestivalTitles.evidence(rows,false).isEmpty());
		for (var pool:KoiPond.values()) for (int i=3;i<=4;i++) rows.add(cast(rows.size()+1,pool.name(),i));
		assertTrue(FestivalTitles.evidence(rows,false).containsKey(SEASONS));
		for (int i=5;i<=6;i++) rows.add(cast(rows.size()+1,"JADE",i));
		while(rows.size()<101) rows.add(cast(rows.size()+1,"MOON",0));
		assertEquals(Set.of(ANGLER,PLENTY,SEASONS,SHIMMER,DRAGON,CHOSEN,FISHER),FestivalTitles.evidence(rows,false).keySet());
		assertEquals(10,KoiLog.of(rows).found.size());
	}

	@Test void noBridgeOrLandAndNoOverlappingPools() {
		for (var p:KoiPond.values()) {
			assertFalse(p.contains(p.x+3,p.z));
			assertFalse(p.contains(p.x+22,p.z));
			assertFalse(p.contains(p.x+7,p.bank()));
			assertEquals(1,Arrays.stream(KoiPond.values()).filter(other->other.contains(p.x+9,p.z)).count());
		}
	}

	@Test void cannotChangeMidnightWithBlessing() {
		var y=YamlConfiguration.loadConfiguration(new File("src/main/resources/koi.yml"));
		y.set("blessing-end","2027-01-01 00:00");
		assertThrows(IllegalArgumentException.class,()->KoiRules.read(y));
		y.set("blessing-end","2026-12-31 23:45");
		y.set("weights",List.of(1,1,1));
		assertThrows(IllegalArgumentException.class,()->KoiRules.read(y));
	}
}
