package com.xiyuan.plugmc.newyear;

import org.bukkit.configuration.file.YamlConfiguration;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.random.RandomGenerator;

record KoiRules(boolean enabled, List<Integer> weights, int blessedTotal, int daily, int first, int pity,
                int pond, long start, long end) {
	static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
		.withResolverStyle(java.time.format.ResolverStyle.STRICT);
	static long parse(String s) { return LocalDateTime.parse(s,FORMAT).atZone(FestivalClock.ZONE).toInstant().toEpochMilli(); }
	static String time(long t) { return FORMAT.format(Instant.ofEpochMilli(t).atZone(FestivalClock.ZONE)); }
	static KoiRules read(YamlConfiguration y) {
		if (!y.isBoolean("enabled")) throw new IllegalArgumentException("开关无效");
		return new KoiRules(y.getBoolean("enabled"),y.getIntegerList("weights"),y.getInt("blessed-total"),
			y.getInt("daily"),y.getInt("first"),y.getInt("pity"),y.getInt("pond"),
			parse(y.getString("blessing-start","")),parse(y.getString("blessing-end","")));
	}
	KoiRules {
		weights = List.copyOf(weights);
		if (weights.size()!=7 || weights.stream().anyMatch(n -> n < 0 || n>10000)
			|| weights.stream().mapToInt(i -> i).sum()!=10000 || total(weights)==0 || total(weights)==10000
			|| blessedTotal < total(weights) || blessedTotal>10000)
			throw new IllegalArgumentException("权重合计需为 10000，锦鲤总概率须在 0 与赐福概率之间");
		if (daily<0 || daily>10000 || first<1 || pity<1 || pond<1 || Math.max(first,Math.max(pity,pond))>1000)
			throw new IllegalArgumentException("额度 0～10000，保底 1～1000");
		if (start >= end || end > FestivalClock.MIDNIGHT - FestivalClock.COUNTDOWN
			|| start < FestivalClock.MIDNIGHT - 86400000) throw new IllegalArgumentException("赐福需在跨年当天正式倒计时前结束");
	}
	private static int total(List<Integer> w) { return w.subList(3,7).stream().mapToInt(i -> i).sum(); }
	int total() { return total(weights); }
	boolean blessed(long t) { return t>=start && t<end; }

	// 先抽是否为锦鲤，再按组内相对权重抽品质。保底只补基础款。
	int draw(KoiLog stats, String pool, long now, RandomGenerator random) {
		if (!stats.found.contains(pool + 3) && stats.visits.getOrDefault(pool,0)+1 >= pond) return 3;
		boolean fish = random.nextInt(10000) < (blessed(now) ? blessedTotal : total());
		if (!fish && (stats.misses+1>=pity || stats.koi==0 && stats.casts+1>=first)) return 3;
		int roll = random.nextInt(fish ? total() : 10000 - total());
		for (int i = fish ? 3 : 0; i<7; i++) if ((roll -= weights.get(i)) < 0) return i;
		throw new IllegalStateException("权重异常");
	}
}
