package com.xiyuan.plugmc.newyear;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

import static com.xiyuan.plugmc.newyear.EventCurrency.Kind.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.*;

record FestivalSettings(long start, long end, long midnightEnd, int cooldown, Map<String, FestivalGoods> goods, Map<String, Reward> rewards) {
	record Reward(int min, int max, Period period, int limit) {
		String amount() { return min == max ? "" + min : min + "～" + max; }
	}

	boolean open(long now) { return now >= start && now < end; }

	static String time(long value) { return DATE.format(Instant.ofEpochMilli(value).atZone(FestivalClock.ZONE)); }

	static long parse(String value) {
		return LocalDateTime.parse(value, DATE).atZone(FestivalClock.ZONE).toInstant().toEpochMilli();
	}

	List<FestivalGoods> store(String shop) {
		return goods.values().stream().filter(g -> shop.equals(g.shop()) || g.shop().equals("all")).toList();
	}

	static FestivalSettings read(File file) throws Exception {
		var y = new YamlConfiguration();
		y.load(file);
		long start = parse(y.getString("start")), end = parse(y.getString("end"));
		long midnightEnd = Math.min(end, parse(y.getString("midnight-end","2027-01-02 00:00")));
		int cooldown = y.getInt("snow-cooldown-ms");
		if (end <= start || cooldown < 200 || cooldown > 10000) throw new IllegalArgumentException("营业时间或冷却无效");
		var rewards = new HashMap<String, Reward>();
		for (String id : y.getConfigurationSection("rewards").getKeys(false)) {
			var row = y.getStringList("rewards." + id);
			var rule = new Reward(Integer.parseInt(row.get(0)), Integer.parseInt(row.get(1)),
				Period.valueOf(row.get(2).toUpperCase(Locale.ROOT)), Integer.parseInt(row.get(3)));
			if (rule.min < 0 || rule.max < rule.min || rule.max > 1024 || rule.limit < 1 || !id.matches("[a-z0-9_]+"))
				throw new IllegalArgumentException("奖励配置无效 " + id);
			rewards.put(id, rule);
		}
		for (String id : List.of("join", "visit"))
			if (!rewards.containsKey(id) || rewards.get(id).min == 0) throw new IllegalArgumentException("缺少基础奖励 " + id);
		for (String id : List.of("riddle")) {
			var r = rewards.get(id);
			if (r == null || r.min() < 1 || r.period() != Period.DAILY || r.limit() > Riddles.BANK.size())
				throw new IllegalArgumentException("请检查每日奖励 " + id);
		}
		var fortune = rewards.get("fortune");
		if (fortune == null || fortune.min() <= 0 || fortune.period() != Period.DAILY || fortune.limit() != 1)
			throw new IllegalArgumentException("抽签须设为每日一次");
		for (String id : List.of("midnight", "photo", "wish")) {
			var reward = rewards.get(id);
			if (reward == null || reward.min() <= 0 || reward.period() != Period.EVENT || reward.limit() != 1)
				throw new IllegalArgumentException(id + " 须设为全期一次");
		}
		var goods = new LinkedHashMap<String, FestivalGoods>();
		for (String id : y.getConfigurationSection("products").getKeys(false)) {
			var c = y.getConfigurationSection("products." + id);
			var g = new FestivalGoods(id, c.getString("shop"), c.getString("name"), c.getString("model"),
				c.getString("line"), EventCurrency.Kind.valueOf(c.getString("kind").toUpperCase(Locale.ROOT)), c.getString("quality"),
				c.getInt("price"), Period.valueOf(c.getString("period").toUpperCase(Locale.ROOT)), c.getInt("limit"), c.getInt("stock", -1));
			if (!id.matches("[a-z0-9_]+") || g.name().isBlank() || g.line().isBlank() || g.quality().isBlank()
				|| !g.model().matches("[a-z0-9_]+") || Material.getMaterial(g.model().toUpperCase(Locale.ROOT)) == null
				|| g.model().equals("air")
				|| g.price() < 1 || g.price() > 1024 || g.stock() < -1 || (g.period() != Period.UNLIMITED && g.limit() < 1)
				|| (id.equals("snow") ? g.kind() != TOY || !"all".equals(g.shop()) : !SHOPS.contains(g.shop())
					|| !(g.collectible() || g.kind() == CONSUMABLE && List.of("petals", "tea_sip", "bite", "sugar").contains(id))))
				throw new IllegalArgumentException("商品配置无效 " + id);
			goods.put(id, g);
		}
		if (!goods.containsKey("snow")) throw new IllegalArgumentException("缺少雪球");
		for (String shop : SHOPS) {
			long items = goods.values().stream().filter(g -> g.shop().equals(shop)).count();
			if (items < 1 || items > 7) throw new IllegalArgumentException("店铺商品数无效 " + shop);
		}
		return new FestivalSettings(start, end, midnightEnd, cooldown, Collections.unmodifiableMap(goods), Map.copyOf(rewards));
	}
}
