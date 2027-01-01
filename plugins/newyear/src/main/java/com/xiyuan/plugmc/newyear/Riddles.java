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
		new Question("berry", "哪家把红果排成队，给它们穿糖衣？", "桂花糕铺 梅影茶楼 迎春花市 糖葫芦摊", 3, "一根竹签挑起一串甜。", "糖葫芦摊上，红果外裹着糖壳。"),
		new Question("fu", "一口田在右，左边一点示，过年贴门上。", "安 福 春 喜", 1, "左边是示字旁。", "礻加上一、口、田，合成福字。"),
		new Question("rest", "一个人靠在树旁，猜一个字。", "林 体 休 本", 2, "人站在左边。", "单人旁加木就是休。"),
		new Question("star", "白天在上，生命在下，夜里才看清。", "星 明 云 月", 0, "把日放在生的上面。", "日和生上下合成星。"),
		new Question("forest", "一木顶两木，树多好乘凉。", "村 森 本 林", 1, "上面一棵，下面两棵。", "三个木组成森。"),
		new Question("double", "两个月亮肩并肩，见面互相道新年。", "多 昌 明 朋", 3, "两个相同的偏旁。", "两个月并排是朋友的朋。"),
		new Question("ear", "门里藏耳朵，消息听得多。", "闻 问 闪 间", 0, "找个能听声音的字。", "门里放耳就是闻。"),
		new Question("sweet", "一张舌头尝甘蔗，猜一个味道。", "甜 酸 咸 苦", 0, "左边舌，右边甘。", "舌和甘组成甜。"),
		new Question("sunrise", "太阳从横线上冒出头，元字后面跟着走。", "旧 旦 晨 早", 1, "这是今天节日的第二个字。", "日下加一就是元旦的旦。"),
		new Question("dust", "上面小，下面土，风一来满天舞。", "尘 沙 风 尖", 0, "桌上久了会积一层。", "小和土组成尘。"),
		new Question("bright", "日月一碰面，眼前亮堂堂。", "晶 明 晴 昌", 1, "左日右月。", "日月合起来是明。"),
		new Question("dumpling", "白面小船两头尖，包好馅儿捏花边。", "面条 饺子 豆腐 米饭", 1, "过年常蘸醋吃。", "包馅捏边的面食是饺子。"),
		new Question("round", "糯米白外衣，黑芝麻藏心里，热汤中团圆。", "春卷 粽子 汤圆 月饼", 2, "元宵节常吃。", "芝麻汤圆用糯米粉做皮。"),
		new Question("fishmeal", "年夜饭上哪道菜，借名字祝年年有余？", "鸡 鱼 蛋 藕", 1, "读音和余相同。", "鱼与余同音。"),
		new Question("cut", "一张红纸折几折，剪开贴到玻璃上。", "年画 横批 窗花 灯穗", 2, "窗户是它的家。", "贴在窗上的剪纸叫窗花。"),
		new Question("lantern", "白天红肚皮，夜里亮堂堂，门前一对高高挂。", "红包 红纸伞 红灯笼 红围巾", 2, "肚子里能装灯。", "灯笼能照亮门前的路。"),
		new Question("clock", "两根针都指着十二，旧年最后一秒刚走完。", "黄昏 清晨 正午 零点", 3, "刚换了日期。", "新年的第一刻是零点。"),
		new Question("calendar", "一年一本厚，天天撕一张，越到年底越瘦。", "菜单 字典 日历 地图", 2, "每一页只记一天。", "撕页日历每天少一张。"),
		new Question("seed", "黑衣白肚，过年聊天时嗑开两瓣壳。", "核桃 橘子 糖果 瓜子", 3, "向日葵会结它。", "葵花籽也叫葵瓜子。"),
		new Question("lion", "两人藏在彩衣里，一人摆头一人摇尾，锣鼓一响就采青。", "拔河 放风筝 赛龙舟 舞狮", 3, "百兽之王来贺岁。", "舞狮采青寓意吉祥。"),
		new Question("plum", "冰雪里开花，和松竹并称岁寒三友。", "梅花 荷花 桃花 菊花", 0, "梅影茶楼的招牌上有它。", "岁寒三友是松、竹、梅。"),
		new Question("bridge", "背弯像月牙，脚踩河两岸，行人从背上过。", "长廊 城门 水井 拱桥", 3, "下面能走小船。", "拱桥跨水，桥身呈弧形。"),
		new Question("shadow", "你跑我也跑，天黑没光我就消。", "影子 脚印 回声 风", 0, "站到一盏灯前找找。", "光被身体挡住就有了影子。"),
		new Question("mirror", "你笑它也笑，左右却颠倒，挂在墙上不说话。", "镜子 画卷 窗帘 相框", 0, "梳头时常用它。", "镜面反射出你的模样。"),
		new Question("echo", "山谷里喊声新年好，谁把原话送回来？", "风声 回声 雷声 雨声", 1, "声音碰到山壁折回。", "反射回来的声音就是回声。"),
		new Question("snowflake", "六角小白花，不从树上长，落到手心化成水。", "雪花 柳絮 霜糖 棉花", 0, "寒冬从天上飘下来。", "雪花遇热会融化。"),
		new Question("needle", "有眼看不见，穿线缝新衣。", "剪刀 针 纽扣 梳子", 1, "线要穿过它的眼。", "针眼是穿线的小孔。"),
		new Question("chopsticks", "两根细长棒，总是成双来，年夜饭上夹菜忙。", "杯子 筷子 勺子 盘子", 1, "一双才好使。", "一双筷子能夹菜。"),
		new Question("letter", "身子薄又轻，肚里装封信，贴上邮票去远行。", "账本 书签 信封 相册", 2, "收件人的地址写在外面。", "信封包着信件寄给远方的人。"),
		new Question("stamp", "小小方纸贴信角，跟着信件跑得远。", "春联 邮票 窗花 地图", 1, "用来支付邮资。", "邮票贴在信封上。"),
		new Question("umbrella", "一根杆子撑起天，雨天打开晴天收。", "斗笠 风筝 雨伞 扇子", 2, "出门能挡雨。", "伞面展开能遮雨。"),
		new Question("table", "四块木板摆成方，三乘三的格子里面藏。", "箱子 讲台 工作台 熔炉", 2, "许多合成都在这里完成。", "工作台提供九格合成区。"),
		new Question("chest", "八块木板围一圈，中间留空装宝贝。", "书架 木桶 木门 箱子", 3, "并排放两个还能合在一起。", "八块木板围成箱子。"),
		new Question("oven", "八块圆石围成圈，添把煤来烧矿石。", "石切机 铁砧 熔炉 工作台", 2, "里面能放燃料。", "圆石围成的熔炉可以烧炼。"),
		new Question("bread", "三捆小麦排一行，出门探险带干粮。", "蛋糕 曲奇 南瓜派 面包", 3, "合成只用小麦。", "三份小麦横着排成面包。"),
		new Question("torch", "煤炭顶在木棍上，插在洞里赶走黑。", "蜡烛 灯笼 营火 火把", 3, "挖矿时常随身带一组。", "木棍和煤炭能做火把。"),
		new Question("wool", "小羊换新衣，用什么工具剪下羊毛？", "剪刀 刷子 锄头 钓鱼竿", 0, "用两块铁锭合成。", "用剪刀可从羊身上获取羊毛。"),
		new Question("wolf", "森林里的狼，最爱哪样驯服礼？", "苹果 种子 小麦 骨头", 3, "骷髅常掉落它。", "给狼骨头有机会驯服它。"),
		new Question("bucket", "三个铁锭摆成尖底碗，提水挤奶两头忙。", "铁桶 玻璃瓶 炼药锅 碗", 0, "也可以装熔岩。", "铁桶能盛水、牛奶或熔岩。"),
		new Question("bed", "三块羊毛铺上三块木板，夜里躺下等天亮。", "床 地毯 旗帜 画", 0, "能设置重生点。", "主世界的床能睡觉和设重生点。"),
		new Question("boat", "五块木板摆成凹，手划双桨水上漂。", "矿车 船 木桶 木门", 1, "有两支桨。", "木船可以载人渡水。"),
		new Question("portal", "一圈黑曜石，点火冒紫光，穿过去到了哪？", "下界 海底 天空 末地", 0, "那里有大片熔岩海。", "点亮黑曜石传送门就能通往下界。"),
		new Question("pumpkin", "戴在头上看末影人，哪样能让它不因对视生气？", "金头盔 雕刻南瓜 铁头盔 龟壳", 1, "脸上刻着眼和嘴。", "戴雕刻南瓜能避免目光激怒末影人。"),
		new Question("bee", "小翅膀嗡嗡响，钻进花里回巢酿蜜。", "幻翼 蜜蜂 鹦鹉 蝙蝠", 1, "家里有蜂蜜。", "蜜蜂采花后回巢酿蜜。"),
		new Question("compass", "红针认方向，普通指南针在主世界指向哪里？", "最近的床 正北方 世界出生点 最近的村庄", 2, "和个人重生点不同。", "普通指南针指向主世界出生点。"),
		new Question("anvil", "给心爱的镐子改个名字，用哪一件？", "砂轮 铁砧 熔炉 制图台", 1, "形状像两头宽的铁墩。", "铁砧可以给物品改名。"),
		new Question("rod", "一根长线一枚钩，四池桥边等锦鲤。", "三叉戟 拴绳 钓鱼竿 弓", 2, "看准浮漂再收线。", "钓鱼竿可以在桥边垂钓。"),
		new Question("wishspot", "一张心愿写下来，岁华城里交给谁？", "糕铺 游艺楼 许愿树 鸣钟阁", 2, "愿望挂在枝头。", "可到许愿树留下心愿。"),
		new Question("pond", "岁华城四座池塘，各站两人，一共几人？", "四人 六人 十人 八人", 3, "每座池塘数两人。", "四乘二等于八。"),
		new Question("coins", "每题两枚通宝，答对五题能领几枚？", "十二枚 八枚 十枚 五枚", 2, "五个二相加。", "五乘二等于十。"),
		new Question("lanterns", "三盏谜灯前各挂四个福字，共有几个福字？", "七个 九个 十个 十二个", 3, "三组，每组四个。", "三乘四等于十二。")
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

	// Keep all three lanterns on the same daily order, even after reconnecting.
	static List<Question> deck(UUID player, long day, List<EventTokenService.Entry> history) {
		Set<String> past = new HashSet<>();
		for (var e : history) {
			if (e.action() != REWARD || !"riddle".equals(e.source()) || EventJournal.day(e.time()) >= day) continue;
			past.add(e.reference().substring(e.reference().lastIndexOf('/') + 1));
		}
		var order = new ArrayList<>(BANK);
		Collections.shuffle(order, new Random(player.getMostSignificantBits() ^ player.getLeastSignificantBits() ^ day));
		order.sort(Comparator.comparing(q -> past.contains(q.id())));
		return order;
	}

	void open(Player p) { question(p, 0, ""); }

	private void question(Player p, int index, String message) {
		if (!spots.ready(p, "riddle")) return;
		long day = EventJournal.day(FestivalClock.now());
		var rule = tokens.settings.rewards().get("riddle");
		var history = tokens.history(p.getUniqueId());
		var solved = solved(history, day);
		var order = deck(p.getUniqueId(), day, history);
		int left = rule.limit() - solved.size();
		var page = new FestivalPage(p, tokens.settings, false, "灯下猜谜 · 今日 " + solved.size() + "/" + rule.limit());
		page.button(4, LANTERN, GOLD, left <= 0 ? "今日已经答满，明日再来" : "今日还可领 " + left + " 题",
			null, "每题 " + rule.amount() + " 枚岁华通宝 · 三处谜灯共用", "共 " + BANK.size() + " 题 · 优先新题 · 零点刷新");
		if (!message.isEmpty()) page.button(36, BOOK, AQUA, "灯下小笺", null, message);
		if (left > 0) {
			while (solved.contains(order.get(index).id())) index = (index + 1) % order.size();
			int current = index, next = (index + 1) % order.size();
			var q = order.get(index);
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
