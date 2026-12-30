package com.xiyuan.plugmc.newyear;

import org.bukkit.entity.Player;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.REWARD;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Riddles {
	record Question(String id, String prompt, List<String> choices, int answer, String hint, String why) {
		Question(String id, String prompt, String choices, int answer, String hint, String why) {
			this(id, prompt, List.of(choices.split(" ")), answer, hint, why);
		}
	}

	static final List<Question> BANK = List.of(
		new Question("door", "兄弟各守门一边，横着一位站上面。", "窗花 春联 红包 灯笼", 1, "上面那位常写四个字。", "上下联分贴门两旁，横批在门楣。"),
		new Question("paw", "苦力怕一见谁，就不敢靠近爆炸？", "鸡 猪 猫 蜜蜂", 2, "它爱吃生鱼。", "苦力怕会避开猫。"),
		new Question("market", "买花喝茶都要我，带着金光过年关。", "岁华通宝 绿宝石 金币 钻石", 0, "看看活动摊的价签。", "四家节日小店都收岁华通宝。"),
		new Question("night", "一家人熬过旧岁最后一夜，叫做什么？", "踏青 赏月 登高 守岁", 3, "等到新年的第一声钟响。", "除夕一家人等候新年到来，俗称守岁。"),
		new Question("light", "我把红石装进肚，来电才会亮。", "海晶灯 红石灯 火把 萤石", 1, "名字里就有开关的线索。", "红石灯由红石信号点亮。"),
		new Question("tea", "茶香飘过岁华城，哪家匾上有花影？", "梅影茶楼 桂花糕铺 迎春花市 糖葫芦摊", 0, "茶楼取名用了冬日开放的花。", "梅影茶楼以梅为名。"),
		new Question("cake", "哪个点心借谐音，祝人一年比一年高？", "汤圆 饺子 年糕 春卷", 2, "最后一个字和高同音。", "年糕寓意年年高。"),
		new Question("snow", "把雪块叠两层，再戴什么能变成雪傀儡？", "草帽 玻璃 铁头盔 雕刻南瓜", 3, "头上要有一张刻出来的脸。", "把雕刻南瓜最后放到雪块上。"),
		new Question("west", "想从活动摊一次逛齐四店，要往哪边走？", "东市 西市 钟阁 城外", 1, "太阳落山的那一边。", "活动摊就在西市商街。"),
		new Question("red", "肚里藏祝福，常给晚辈装压岁钱。", "红包 福字 纸鸢 对联", 0, "红色的小口袋。", "长辈常把压岁钱放在红包里。"),
		new Question("sky", "燃起后能在夜空开出彩花的物品是？", "烟花之星 火药 烟花火箭 萤石粉", 2, "能自己飞起来。", "带烟花之星的烟花火箭可以升空绽放。"),
		new Question("berry", "哪家把红果排成队，给它们穿糖衣？", "桂花糕铺 梅影茶楼 迎春花市 糖葫芦摊", 3, "一根竹签挑起一串甜。", "糖葫芦摊上，红果外裹着糖壳。")
	);

	private final FestivalTokens tokens;
	private final FestivalSpots spots;

	Riddles(FestivalTokens tokens, FestivalSpots spots) {
		this.tokens = tokens;
		this.spots = spots;
	}

	static Set<String> solved(List<EventTokenService.Entry> history, long day) {
		Set<String> ids = new HashSet<>();
		for (var e : history) {
			if (e.action() != REWARD || !e.source().equals("riddle") || EventJournal.day(e.time()) != day) continue;
			for (var q : BANK) if (e.reference().endsWith("/" + day + "/" + q.id())) ids.add(q.id());
		}
		return ids;
	}

	void open(Player p) { question(p, 0, ""); }

	private void question(Player p, int index, String message) {
		if (!spots.ready(p, "riddle")) return;
		long day = EventJournal.day(FestivalClock.now());
		var rule = tokens.settings.rewards().get("riddle");
		var solved = solved(tokens.history(p.getUniqueId()), day);
		int left = rule.limit() - solved.size();
		var page = new FestivalPage(p, tokens.settings, false, "灯下猜谜 · 今日 " + solved.size() + "/" + rule.limit());
		page.button(4, LANTERN, GOLD, left <= 0 ? "今日已经答满，明日再来" : "今日还可领 " + left + " 题",
			null, "每题 " + rule.amount() + " 枚岁华通宝 · 三处谜灯共用", "北京时间零点更新 · 答错无损失");
		if (!message.isEmpty()) page.button(36, BOOK, AQUA, "灯下小笺", null, message);
		if (left > 0) {
			while (solved.contains(BANK.get(index).id())) index = (index + 1) % BANK.size();
			int current = index, next = (index + 1) % BANK.size();
			var q = BANK.get(index);
			page.button(13, PAPER, YELLOW, q.prompt(), null, "选下方一个答案 · 点击即可作答");
			for (int i = 0; i < 4; i++) {
				int option = i;
				page.button(28 + i * 2, MAP, WHITE, "甲乙丙丁".charAt(i) + " · " + q.choices().get(i), () -> {
					if (!spots.ready(p, "riddle")) return;
					long now = FestivalClock.now();
					if (day != EventJournal.day(now)) {
						question(p, 0, "已过零点，请重新作答。");
						return;
					}
					if (option != q.answer()) {
						p.sendMessage(EventCurrency.text("再试一次 · " + q.hint(), YELLOW));
						question(p, current, q.hint());
						return;
					}
					var result = tokens.earned(p, "riddle", day + "/" + q.id(), now);
					FestivalShop.report(p, result, "答对了 · " + q.why() + " +" + rule.amount() + " 枚");
					question(p, result.success() ? next : current, result.success() ? q.why() : "整理背包后，可重答本题。");
				}, q.prompt());
			}
			page.button(43, FEATHER, AQUA, "换一道题", () -> question(p, next, ""));
		}
		page.button(49, BARREL, GREEN, "去兑换 · " + tokens.balance(p) + " 枚", () -> FestivalSpots.run(p, "newyear shop"));
		page.show(() -> FestivalSpots.back(p));
	}
}
