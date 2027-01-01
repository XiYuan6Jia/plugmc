package com.xiyuan.plugmc.newyear;

import org.bukkit.entity.Player;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.*;

/** 公告使用的只读快照，随商店配置重载和每次领取实时变化。 */
public final class FestivalInfo {
	private final FestivalTokens tokens;
	private final BooleanSupplier music;

	FestivalInfo(FestivalTokens tokens, BooleanSupplier music) {
		this.tokens = tokens;
		this.music = music;
	}

	public long start() { return tokens.settings.start(); }
	public long midnightEnd() { return tokens.settings.midnightEnd(); }
	public long end() { return tokens.settings.end(); }
	public boolean koiAvailable() { return tokens.koi!=null && tokens.koi.open(); }
	public boolean musicAvailable() { return music.getAsBoolean(); }

	public Set<UUID> participants() {
		return tokens.journal.all().stream().filter(e -> switch (e.action()) {
			case ANGLING, RELEASE, REWARD, PURCHASE, VISIT, TOUR, FIRST_THROW, FIRST_USE, EXPERIENCE -> true;
			default -> false;
		}).map(EventTokenService.Entry::player).collect(Collectors.toUnmodifiableSet());
	}

	private static String limit(Period period, int count) {
		return switch (period) {
			case EVENT -> "每人全期 " + count + " 次";
			case DAILY -> "每人每天 " + count + " 次";
			case UNLIMITED -> "不限次数";
		};
	}

	public Map<String, String> details(Player p) {
		var cfg = tokens.settings;
		var id = p.getUniqueId();
		var history = tokens.history(id);
		Map<String, String> values = new HashMap<>();
		var join = cfg.rewards().get("join");
		var visit = cfg.rewards().get("visit");
		var snow = cfg.goods().get("snow");
		int received = tokens.purchased(id, REWARD, "join", join.period());
		int gifts = 0;
		for (String shop : SHOPS) gifts += tokens.purchased(id, REWARD, "visit_" + shop, visit.period());
		var owned = history.stream().filter(e -> e.action() == PURCHASE).map(EventTokenService.Entry::source).collect(Collectors.toSet());
		var items = cfg.goods().values().stream().filter(FestivalGoods::collectible).toList();
		String shop = "已逛 " + history.stream().filter(e -> e.action() == VISIT).map(EventTokenService.Entry::source).distinct().count()
			+ " / " + SHOPS.size() + " 家 · 已兑换 " + items.stream().filter(g -> owned.contains(g.id())).count() + " / " + items.size() + " 款藏品";
		String wallet = "背包 " + tokens.balance(p) + " 枚 · 参与礼已领 " + received + " 次 · "
			+ (visit.period() == Period.DAILY ? "今日" : "本期") + "逛店礼 " + gifts + (visit.period() == Period.UNLIMITED ? " 次" : " / " + (visit.limit() * SHOPS.size()));
		values.put("titles", FestivalTitles.progress(p));
		if (tokens.koi!=null) {
			var fish = KoiLog.of(history);
			values.put("koi", fish.summary()+" · 今日放生 "+fish.paid(FestivalClock.now())+" 枚");
			values.put("koi_limit", "不限竿数，四池放生每日合计最多 "+tokens.koi.rules.daily()+" 枚。");
			values.put("koi_reward","十种锦鲤、七个永久称号。放生可得 2、5、10 或 20 枚通宝。");
		}
		values.put("wish", WishTree.progress(p, tokens));
		values.put("wish_reward", "首次许愿 " + cfg.rewards().get("wish").amount() + " 枚岁华通宝");
		values.put("photo", tokens.purchased(id, REWARD, "photo", Period.EVENT) == 0 ? "尚未领取打卡礼" : "已领取打卡礼，可再拍");
		values.put("photo_reward", "首次打卡 " + cfg.rewards().get("photo").amount() + " 枚岁华通宝");
		values.put("midnight", Midnight.state(Midnight.claimed(history), cfg, FestivalClock.now()));
		values.put("midnight_reward", cfg.rewards().get("midnight").amount() + " 枚岁华通宝，不含金币。");
		values.put("midnight_limit", FestivalSettings.time(Math.max(cfg.start(), FestivalClock.MIDNIGHT)) + " 起，"
			+ FestivalSettings.time(cfg.midnightEnd()) + " 前，每人一次");
		var fortune = cfg.rewards().get("fortune");
		values.put("fortune", Fortunes.progress(Fortunes.received(history, EventJournal.day(FestivalClock.now()))));
		values.put("fortune_reward", "新年签与 " + fortune.amount() + " 枚岁华通宝，签纸可另领一张。");
		values.put("fortune_limit", limit(fortune.period(), fortune.limit()));
		var riddle = cfg.rewards().get("riddle");
		values.put("riddle", "今日已答对 " + tokens.purchased(id, REWARD, "riddle", riddle.period()) + "/" + riddle.limit() + " 题");
		values.put("riddle_reward", "每答对一题获得 " + riddle.amount() + " 枚岁华通宝，答错可以再试。");
		values.put("riddle_limit", "题库 " + Riddles.BANK.size() + " 道，优先出未答对过的题。每日最多 " + riddle.limit() + " 道不同题，三盏灯共享进度。");
		values.put("progress", wallet + "\n" + shop);
		values.put("shop", shop);
		values.put("coins", wallet);
		values.put("gift", "参与礼 " + join.amount() + " 枚，逛店礼每家 " + visit.amount() + " 枚岁华通宝");
		values.put("gift_limit", "参与礼" + limit(join.period(), join.limit()) + "；逛店礼每家" + limit(visit.period(), visit.limit()));
		values.put("snow_price", snow.price() + " 枚通宝兑换 " + snow.quantity() + " 个雪球");
		values.put("snow_limit", limit(snow.period(), snow.limit()) + "，投掷间隔 " + cfg.cooldown() + " 毫秒");
		values.put("snow", "已兑换 " + tokens.bought(id, snow) + " 包 · " +
			(history.stream().anyMatch(e -> e.action() == FIRST_THROW) ? "已投掷" : "还没有投掷记录"));
		for (String store : SHOPS) {
			values.put("stock_" + store, cfg.store(store).stream().filter(g -> g.shop().equals(store))
				.map(g -> g.name() + " · " + g.price() + " 枚\n" + limit(g.period(),g.limit())
					+ " · 已兑 " + tokens.bought(id,g)
					+ (g.stock() >= 0 && tokens.journal.sold(g.id()) >= g.stock() ? " · 售罄" : ""))
				.collect(Collectors.joining("\n")));
		}
		values.put("goods", items.stream().collect(Collectors.groupingBy(FestivalGoods::shop, LinkedHashMap::new, Collectors.toList()))
			.entrySet().stream().map(entry -> title(entry.getKey()) + "  " + entry.getValue().stream()
				.map(g -> g.name() + " " + g.price() + "枚" + (g.stock() >= 0 && tokens.journal.sold(g.id()) >= g.stock() ? "（售罄）" : ""))
				.collect(Collectors.joining("、"))).collect(Collectors.joining("\n")));
		for (var e : history) if (e.action() == EXPERIENCE)
			values.put(e.source(), "已参与 · " + FestivalSettings.time(e.time()));
		return Map.copyOf(values);
	}
}
