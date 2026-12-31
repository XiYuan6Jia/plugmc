package com.xiyuan.plugmc.newyear;

import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Fortunes {
	record Slip(String id, String name, String poem, String invitation) {
		FestivalGoods paper(long day) {
			return new FestivalGoods("fortune_" + id, "tea", name + " · " + LocalDate.ofEpochDay(day), "paper",
				poem + " " + invitation, EventCurrency.Kind.SOUVENIR, "稀有", 0, FestivalGoods.Period.DAILY, 1, -1);
		}
	}

	static final List<Slip> SLIPS = List.of(
		new Slip("lantern", "灯下相逢", "灯有千盏，留一盏等你。", "去花桥边等一位朋友。"),
		new Slip("bloom", "一枝先春", "风过城门，袖里有春。", "去花市挑一枝花。"),
		new Slip("cup", "清欢满盏", "梅落杯中，日子有香。", "到茶楼楼上看看灯海。"),
		new Slip("stars", "摘星归来", "星河很远，归途有灯。", "去星际巨构看一眼群星。"),
		new Slip("snow", "雪里有信", "飞雪轻轻，落地成笑。", "拿一包雪球打场雪仗。"),
		new Slip("ink", "纸上好年", "走过的路，字里开花。", "翻翻自己的年度报告。"),
		new Slip("moon", "月满糖圆", "一串甜意，串起好年。", "去糖葫芦摊找一颗糖。"),
		new Slip("bell", "钟声入梦", "钟声一响，万户同春。", "登上钟阁，朝北望一望。")
	);

	static Slip choose(UUID player, long day) {
		return SLIPS.get(Math.floorMod(player.hashCode() + day, SLIPS.size()));
	}

	static Entry received(List<Entry> history, long day) {
		return history.stream().filter(e -> e.action() == REWARD && e.source().equals("fortune")
			&& EventJournal.day(e.time()) == day).findFirst().orElse(null);
	}

	static Slip saved(Entry entry) {
		return SLIPS.stream().filter(s -> entry.reference().endsWith("/" + s.id())).findFirst().orElse(null);
	}

	static String progress(Entry entry) {
		if (entry == null) return "今日未抽签 · 通宝未领取";
		var slip = saved(entry);
		return (slip == null ? "今日已抽" : "今日签 · " + slip.name) + " · 已到账 " + entry.amount() + " 枚";
	}

	private final FestivalTokens tokens;
	private final FestivalSpots spots;

	Fortunes(FestivalTokens tokens, FestivalSpots spots) {
		this.tokens = tokens;
		this.spots = spots;
	}

	void open(Player p) {
		var history = tokens.history(p.getUniqueId());
		long today = EventJournal.day(FestivalClock.now());
		var rule = tokens.settings.rewards().get("fortune");
		var page = new FestivalPage(p, tokens.settings, false, "梅影茶楼 · 新年签");
		var current = received(history, today);
		page.button(4, BAMBOO, GOLD, progress(current), null, "每天一签 · 北京时间零点更新", "先领通宝，签纸另行领取");
		if (current == null && tokens.open()) {
			page.button(22, FLOWER_POT, GREEN, "摇一摇 · 抽今日签", () -> {
				if (!spots.ready(p, "fortune")) return;
				long now = FestivalClock.now();
				if (today != EventJournal.day(now)) { open(p); return; }
				var slip = choose(p.getUniqueId(), today);
				var result = tokens.earned(p, "fortune", today + "/" + slip.id, now);
				FestivalShop.report(p, result, "抽到「" + slip.name + "」");
				open(p);
			}, "获得 " + rule.amount() + " 枚岁华通宝 · 不可重抽", "背包满时可整理后重试");
		}
		int slot = 28;
		for (var e : history.reversed()) {
			if (e.action() != REWARD || !e.source().equals("fortune") || slot > 34) continue;
			long day = EventJournal.day(e.time());
			var slip = saved(e);
			if (slip == null) continue;
			boolean taken = history.stream().anyMatch(a -> a.action() == KEEPSAKE && a.reference().equals(e.reference()));
			page.button(day == today ? 22 : slot++, PAPER, YELLOW, LocalDate.ofEpochDay(day) + " · " + slip.name,
				taken || !tokens.open() ? null : () -> {
					var result = tokens.paper(p, e);
					FestivalShop.report(p, result, "已收下签纸");
					open(p);
				}, slip.poem, slip.invitation, "已到账 " + e.amount() + " 枚岁华通宝",
				taken ? "签纸已领 · 永久留念" : tokens.open() ? "点击收下签纸 · 不重复发币" : "已休市 · 电子签留念");
		}
		page.button(49, BARREL, AQUA, "去兑换", () -> FestivalSpots.run(p, "newyear shop"));
		page.show(() -> FestivalSpots.back(p));
	}
}
