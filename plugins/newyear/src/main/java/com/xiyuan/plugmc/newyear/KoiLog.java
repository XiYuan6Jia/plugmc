package com.xiyuan.plugmc.newyear;

import java.util.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;

/** 只从正式订单还原进度。即使纪念品易主或已放归，原垂钓者的记录也不变。 */
final class KoiLog {
	record Catch(int grade, int mm, int grams, boolean blessed) {
		String encode() { return grade + "/" + mm + "/" + grams + "/" + blessed; }
		static Catch read(Entry e) {
			String[] parts = e.reference().split("/");
			return new Catch(Integer.parseInt(parts[0]),Integer.parseInt(parts[1]),Integer.parseInt(parts[2]),Boolean.parseBoolean(parts[3]));
		}
		static String size(int mm,int g) { return String.format(Locale.ROOT,"%.1f cm · %.2f kg",mm/10.,g/1000.); }
	}
	int casts, misses, koi, longest, heaviest, releases;
	long rod;
	String name;
	final Map<String,Integer> visits = new HashMap<>();
	final Set<String> found = new HashSet<>();
	final Map<Long,Integer> daily = new HashMap<>();

	static KoiLog of(Collection<Entry> history) {
		KoiLog stats = new KoiLog();
		history.forEach(stats::add);
		return stats;
	}

	void add(Entry e) {
		name = e.name();
		if (e.action()==ROD) rod = e.number();
		if (e.action()==RELEASE) {
			releases++;
			daily.merge(EventJournal.day(e.time()),e.amount(),Integer::sum);
		}
		if (e.action()!=ANGLING) return;
		casts++;
		visits.merge(e.shop(),1,Integer::sum);
		var c = Catch.read(e);
		if (c.grade<3) { misses++; return; }
		koi++;
		misses=0;
		found.add(key(e.shop(),c.grade));
		longest=Math.max(longest,c.mm);
		heaviest=Math.max(heaviest,c.grams);
	}

	static String key(String pool, int grade) { return (grade>=5 ? "" : pool) + grade; }
	int paid(long now) { return daily.getOrDefault(EventJournal.day(now),0); }
	boolean fits(int value,int cap,long now) { return value>0 && paid(now)+value<=cap; }
	long bases() { return found.stream().filter(k -> k.endsWith("3")).count(); }
	String summary() { return "有效 " + casts + " 竿 · 锦鲤 " + koi + " 条 · 图鉴 " + found.size() + "/10"; }
}
