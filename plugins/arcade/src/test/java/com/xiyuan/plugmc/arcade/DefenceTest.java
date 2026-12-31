package com.xiyuan.plugmc.arcade;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DefenceTest {
	@Test void fortyWaves(){
		for(int n=1;n<=4;n++)for(int wave=1;wave<=40;wave++){
			var q=Defence.wave(wave,n);
			assertEquals(wave%10==0?1:0,q.stream().filter(Defence.Breed::boss).count());
			for(var b:q){
				assertTrue(b.first<=wave);
				if(b.boss())assertEquals(wave,b.first);
				assertTrue(Defence.health(b,wave,n,2)>Defence.health(b,wave,n,1));
			}
		}
	}
	@Test void refundsNeverGenerateSugar(){
		for(var t:Defence.Tower.values()){
			int paid=0;
			for(int lv=1;lv<=3;lv++){
				paid+=t.cost(lv);
				assertTrue(t.sell(lv)<paid);
				assertTrue(t.ticks(lv)>0);
			}
		}
	}
}
