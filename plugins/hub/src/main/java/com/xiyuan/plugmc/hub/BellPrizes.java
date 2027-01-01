package com.xiyuan.plugmc.hub;

import java.util.*;

final class BellPrizes {
	static final List<Integer> MONTH = List.of(100,60,40);
	record Share(int place, int amount) {}

	// Ties share the occupied places, with whole-coin rounding down.
	static List<Share> shares(List<Integer> scores, List<Integer> configured) {
		var out = new ArrayList<Share>();
		for (int i=0; i<scores.size() && i<MONTH.size() && scores.get(i)>0;) {
			int next=i+1;
			while (next<scores.size() && scores.get(next).equals(scores.get(i))) next++;
			int pool=0;
			for (int j=i; j<next && j<MONTH.size() && j<configured.size(); j++)
				pool+=Math.clamp(configured.get(j),0,MONTH.get(j));
			int amount=pool/(next-i);
			for (int j=i;j<next;j++) out.add(new Share(i+1,amount));
			i=next;
		}
		return out;
	}
}
