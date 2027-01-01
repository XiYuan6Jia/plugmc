package com.xiyuan.plugmc.hub;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BellPolicyTest {
	@Test void oldAmountsAndTiesCannotExceedBudget() {
		var old=List.of(10000,8000,5000,3000,1000);
		assertEquals(List.of(100,60,40),amounts(List.of(9,8,7,6),old));
		assertEquals(List.of(80,80,40),amounts(List.of(9,9,7),old));
		assertEquals(List.of(100,60,20,20),amounts(List.of(9,8,7,7),old));
		assertEquals(List.of(100),amounts(List.of(9,0),old));
		for (int size=1;size<=300;size++) {
			var all=amounts(Collections.nCopies(size,9),old);
			assertTrue(all.stream().mapToInt(Integer::intValue).sum()<=200);
			assertEquals(1,new HashSet<>(all).size());
		}
	}
	private List<Integer> amounts(List<Integer> scores,List<Integer> table) {
		return BellPrizes.shares(scores,table).stream().map(BellPrizes.Share::amount).toList();
	}
	@Test void sustainedOnly() {
		var s=new ClickMonitor.Sample();
		for (int i=0;i<=800;i+=4) assertFalse(s.add(i));
		for (int i=900;i<1199;i+=2) assertFalse(s.add(i));
		assertTrue(s.add(1200));
		assertFalse(s.add(1500));
		for (int i=1600;i<2300;i++) assertFalse(s.add(1600));
		var natural=new ClickMonitor.Sample();
		for (int i=0;i<800;i++) assertFalse(natural.add(i*3+i%2));
	}
}
