package com.xiyuan.plugmc.adminmenu;

import org.bukkit.Material;

import static org.bukkit.Material.*;

/** 枚举名同时是个人验收记录的稳定键。每行七项，体验不会自动写入结论。 */
enum Review {
	PLAZA(RED_WOOL, "岁华城全景", "登钟阁看中轴、双塔、城门和灯串", 0, 87, 41, 180, 10),
	PALACE(GOLD_BLOCK, "承天殿", "走上台阶，检查檐下照明和殿前迎客", 0, 65, -57, 180, -18),
	MARKET(EMERALD, "西市商街", "看固定店面、玩家摊位和通道", -77, 65, -4, 180, -8),
	ARCADE(LODESTONE, "东市游艺楼", "确认三处柜台可打开，验收无需下注", 77, 65, -4, 180, -8),
	BELL_TOWER(BELL, "鸣钟阁", "查看钟体、周榜和月榜", 0, 65, 49, 0, 0),
	COURSE(FEATHER, "城外跑酷", "检查外移的起点、赛道和榜牌，勿走出平台", 282, 65, 0, -90, 0),
	STRUCTURE(BRICKS, "主城自检", "核对所有落脚点、72 位人偶和动作分类", "hub check"),

	VENDORS(PEONY, "摊主与顾客", "近摊递花、顾客作揖，远摊侧手介绍", 29, 65, -5, 175, 6),
	WALKERS(LEATHER_BOOTS, "步行与招手", "观察腿臂交替和转身停步，回头看招手", 11, 65, -9, -165, 2),
	EAST(RED_TULIP, "东花桥", "两人沿桥边散步和挥手，桥心能通行", 53, 69, 54, 0, 4),
	WEST(CHERRY_SAPLING, "西花桥", "看桥边两人动作和落脚高度", -53, 69, 54, 0, 4),
	NE(FISHING_ROD, "东北桥", "一位游客在栏边看水", 103, 69, -84, 0, 2),
	NW(LILY_PAD, "西北桥", "一位游客在栏边看水", -103, 69, -84, 0, 2),
	TOWERS(LANTERN, "楼阁与远街", "抬头看塔楼人偶，再沿外街看零散游客", 59, 65, -37, 165, -40),

	LANTERN_TRACK(MUSIC_DISC_CAT, "花市初灯", "在主城试听 48 秒的灯市曲", "newyear music play lantern"),
	FIREWORK_TRACK(MUSIC_DISC_FAR, "万家焰火", "在主城试听 60 秒的零点曲", "newyear music play fireworks"),
	GAP(REPEATER, "轮播间隔", "从首曲开头等约 58 秒，核对曲间 10 秒", "newyear music play lantern"),
	MUTE(JUKEBOX, "静音与恢复", "点个人静音、恢复，离开主城检查停播", "newyear music"),
	REPORT(WRITABLE_BOOK, "个人年度报告", "核对本人数据、分页和结尾寄语", "newyear report"),
	SPECIAL(WRITTEN_BOOK, "年终新闻特刊", "检查功能沿革、章节和最后一页", "newyear special"),
	GREETING(VILLAGER_SPAWN_EGG, "阿福新年致辞", "检查称呼、个人寄语和特刊入口", "newyear greeting"),

	HUB_SKY(FIREWORK_STAR, "主城观礼", "朝北仰望，确认视野及主城配乐", 0, 65, 8, 180, -48),
	OVERWORLD(GRASS_BLOCK, "主世界出生点", "检查朝北夜空，确认没有主城音乐", "overworld"),
	MEGA(END_CRYSTAL, "星际巨构观礼", "检查观景台朝北视野，确认没有主城音乐", "mega"),
	COUNTDOWN(CLOCK, "倒计时与场次", "核对北京时间、三个场地和当前状态", "newyear status"),
	REHEARSAL(FIREWORK_ROCKET, "三地同步预演", "全服 10 秒倒计时及四幕烟花，冷却 120 秒", "newyear preview"),
	ARCHIVE(BOOKSHELF, "年报与特刊自检", "核对归档份数、试排页数和特刊页数", "newyear check"),
	RETURN(COMPASS, "返程与停播", "从主城返回进入前的位置，检查停播", "hub back"),

	STALL(BARREL, "西市活动摊", "右键活动摊，核对四店、时间、余额和收藏进度", -56, 65, -18, 180, 0),
	COIN(GOLD_NUGGET, "岁华通宝", "领取参与礼并检查叠放、重复领取和持有量", "newyear shop"),
	FLOWERS(PINK_TULIP, "迎春花市", "右键花市店主或柜台，兑换花签并试用花雨", -25, 65, -10, 180, 0),
	TEA(FLOWER_POT, "梅影茶楼", "从茶楼店主进入，检查茶盏和逛店礼", 59, 65, 11, 0, 0),
	CAKES(CAKE, "桂花糕铺", "核对糕点、限购和首藏人信息", -38, 65, -10, 180, 0),
	CANDY(SWEET_BERRIES, "糖葫芦摊", "体验跳跳糖，核对四店领奖情况", 38, 65, -10, 180, 0),
	LIMITS(BOOK, "收藏与限购", "换入口检查限购、余额以及收藏进度", "newyear shop"),
	SNOW(SNOWBALL, "瑞雪迎春", "在主城兑换并投掷，核对冷却、粒子和音效", 0, 65, 8, 180, 12),
	TOKENS(COMPARATOR, "通宝管理与流水", "核对收支、销量、玩家记录和样品，运行自检", "newyear admin"),
	RIDDLE(LANTERN, "入口与三处谜灯", "右键灯笼，答错换题，核对通宝、每日上限与兑换", "newyear riddle"),
	FORTUNE(BAMBOO, "新年抽签", "到茶楼抽签，重开回看，领取一张签纸", "newyear fortune"),
	MIDNIGHT(RED_BUNDLE, "零点红包安排", "核对时间和守岁记录，元旦后手动领取，预演不发", "newyear midnight"),
	TITLES(NAME_TAG, "我的称号", "核对补认、单选佩戴、公开聊天展示和卸下", "newyear titles"),
	PHOTO(PAINTING, "合影打卡", "现场自愿倒数三秒，离场取消，重拍不重复领", "newyear photo"),
	WISH(CHERRY_SAPLING, "新年许愿树", "树下私密录入、回看、更改、删除，复写不重领", "newyear wish"),

	KOI_SPRING(CHERRY_SAPLING, "东南 · 迎春池", "看樱色灯、游鱼和垂钓游客，右键牌匾", "hub visit spring"),
	KOI_GOLD(GOLD_INGOT, "西南 · 聚宝池", "检查暖金灯与黄金锦鲤，谜灯保持原位", "hub visit golden"),
	KOI_MOON(AMETHYST_SHARD, "东北 · 映月池", "检查月色灯、桥面与钓鱼人偶", "hub visit moon"),
	KOI_JADE(EMERALD, "西北 · 纳福池", "检查翠色灯、游鱼和人偶去重", "hub visit jade"),
	KOI_ROD(FISHING_ROD, "迎春钓竿", "免费领竿，空竿、换手、离池后不计数", "newyear koi"),
	KOI_ODDS(PAPER, "锦鲤概率", "检查七档权重与普通小鱼、福笺、莲瓣", "newyear koi help"),
	KOI_PITY(CLOCK, "首条与四池保底", "换池重登保留进度，提前收竿不推进", "newyear koi"),
	KOI_ITEM(TROPICAL_FISH, "锦鲤纪念信息", "核对首藏、尺寸、时间、编号和 TEST 样品", "newyear koi admin"),
	KOI_RETURN(LILY_PAD, "放生祈福", "史诗再次确认，四池共享额度，不足保留原鱼", "newyear koi release"),
	KOI_BOOK(WRITABLE_BOOK, "十种锦鲤图鉴", "只认亲钓，放生或赠送不影响进度", "newyear koi book"),
	KOI_RANK(GOLDEN_HELMET, "五项锦鲤排行", "核对体长、重量、总数、图鉴和放生", "newyear koi rank"),
	KOI_TITLES(NAME_TAG, "锦鲤永久称号", "七项解锁条件、佩戴、重登与卸下", "newyear titles"),
	KOI_BLESS(GLOW_INK_SAC, "赐福时刻", "核对北京时间、概率与纪念题记，不提前触发", "newyear koi help"),
	KOI_LEDGER(COMPARATOR, "放生与经济隔离", "核对编号、通宝与蓝湾渔业无额外营收", "newyear admin check"),
	KOI_ARCHIVE(ENDER_CHEST, "休市后收藏", "图鉴与纪念物永久保留，停止垂钓与兑换", "newyear koi history");

	final Material icon;
	final String title, hint, command;
	final Point point;

	record Point(int x, int y, int z, float yaw, float pitch) {}

	Review(Material icon, String title, String hint, int x, int y, int z, int yaw, int pitch) {
		this(icon, title, hint, "", new Point(x, y, z, yaw, pitch));
	}

	Review(Material icon, String title, String hint, String command) {
		this(icon, title, hint, command, null);
	}

	Review(Material icon, String title, String hint, String command, Point point) {
		this.icon = icon;
		this.title = title;
		this.hint = hint;
		this.command = command;
		this.point = point;
	}

	int slot() {
		return 10 + ordinal() % 28 / 7 * 9 + ordinal() % 7;
	}
}
