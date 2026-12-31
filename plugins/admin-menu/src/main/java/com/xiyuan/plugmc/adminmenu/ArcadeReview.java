package com.xiyuan.plugmc.adminmenu;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import static org.bukkit.Material.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class ArcadeReview {
	private static final String[] ITEMS = (
		"Multiverse 加载|现有世界完整性|正常世界背包共享|小游戏背包隔离|经验生命与状态恢复|世界与维度菜单|小游戏中心主页|主城接待牌|" +
		"公开房间|私人房间|好友邀请|加入和退出|准备与取消|房主管理|倒计时与统一传送|动态副本|幸运之柱加载|中文界面|游戏参数|" +
		"随机物品|特殊道具|随机事件|玩家淘汰|胜负与结算|安全回城|副本重置|掉线与重连|重启恢复|异常中止|管理员强制停止|" +
		"经济隔离|新闻与股票隔离|场外玩家保护|人偶与建筑|游戏战绩|连续对局|跨年兼容|对局性能|" +
		"极速建造菜单及介绍|单人快速开始|多人房间|建筑竞技场|建筑题库及随机抽题|难度设置|观察阶段|建造阶段|材料发放|" +
		"建筑区域隔离|建筑方向和方块状态|自动评分|正确答案及错误提示|多轮积分模式|淘汰模式|结算及排行榜|异常退出与数据恢复|连续第二局|" +
		"南瓜保卫战菜单|单人开始及多人合作|南瓜村庄地图|南瓜核心生命系统|怪物路线及寻路|波次管理|多种怪物|团队糖果系统|箭塔|" +
		"烈焰塔|寒霜塔|雷霆塔|火炮塔|祝福塔|防御塔升级与出售|武器及补给商店|玩家死亡与复活|Boss 战|" +
		"快速模式|标准模式|完整40波模式|胜利结算|失败结算|战绩及贡献统计|多人中途退出|游戏结束与资源清理|" +
		"三款游戏切换|幸运之柱回归|战绩独立保存|非参与玩家保护|玩家物品安全|经济及新闻隔离|服务器异常重启恢复|高负载性能测试|连续多局运行|活动公告及入口").split("\\|");

	static void open(Player p, String[] args) {
		if (!p.hasPermission("arcade.admin")) return;
		if (args.length > 1) try {
			int id = Integer.parseInt(args[1]);
			if (id > 0 && id <= ITEMS.length) { detail(p, id, -1); return; }
		} catch (NumberFormatException ignored) {}
		list(p, -1);
	}

	private static NamespacedKey key(int i) { return new NamespacedKey("admin-menu", "arcade_review_" + i); }
	private static int mark(Player p, int i) {
		return p.getPersistentDataContainer().getOrDefault(key(i), PersistentDataType.INTEGER, 0);
	}

	private static void list(Player p, int filter) {
		list(p,filter,0);
	}

	private static void list(Player p, int filter, int offset) {
		var v = new AdminPage("小游戏中心建设验收 · 第 " + (offset/45+1) + " 页");
		int matched=0;
		int slot = 0;
		int[] counts = new int[3];
		for (int i = 1; i <= ITEMS.length; i++) {
			int id = i;
			int value = mark(p, i);
			counts[value]++;
			if (filter != -1 && value != filter) continue;
			if (matched++ < offset || slot >= 45) continue;
			v.button(slot++, value == 0 ? PAPER : value == 1 ? LIME_DYE : RED_DYE, value == 0 ? YELLOW : value == 1 ? GREEN : RED,
				i + " · " + ITEMS[i - 1], () -> detail(p, id, filter), value == 0 ? "待验" : value == 1 ? "通过" : "待修");
		}
		if(offset>0)v.button(46,ARROW,AQUA,"上一页",()->list(p,filter,offset-45));
		if(matched>offset+45)v.button(52,ARROW,AQUA,"下一页",()->list(p,filter,offset+45));
		v.button(47, WRITABLE_BOOK, YELLOW, "只看待验 · " + counts[0], () -> list(p, 0));
		v.button(49, BOOK, AQUA, "全部 · 已通过 " + counts[1], () -> list(p, -1));
		v.button(51, ANVIL, RED, "只看待修 · " + counts[2], () -> list(p, 2));
		v.show(p, () -> p.performCommand("admin-menu"));
	}

	private static void detail(Player p, int i, int filter) {
		var v = new AdminPage(i + " / " + ITEMS.length + " · " + ITEMS[i - 1]);
		String action = switch (i) {
			case 1 -> "arcade check";
			case 2, 3, 6, 16, 26 -> "arcade worlds";
			case 8 -> "hub visit games";
			case 9, 10, 17, 18, 19 -> "arcade games";
			case 12 -> "arcade list";
			case 11, 13, 14, 15, 20, 21, 22, 23, 24, 36 -> "arcade room";
			case 27, 28, 29, 30, 38 -> "arcade admin";
			case 31 -> "eco doctor";
			case 32 -> "news";
			case 34 -> "hub check";
			case 35 -> "arcade stats";
			case 37 -> "newyear admin check";
			case 40 -> "arcade solo builders";
			case 54, 80, 85 -> "arcade stats";
			case 55, 82, 89, 90 -> "arcade admin";
			case 58 -> "arcade solo gourd_guard";
			case 84 -> "arcade game pillars";
			case 86, 87 -> "arcade worlds";
			case 88 -> "eco doctor";
			case 92 -> "bulletin view friends-2027";
			default -> i >= 39 && i <= 56 ? "arcade game builders" :
				i >= 57 && i <= 82 ? "arcade game gourd_guard" : "arcade";
		};
		v.button(4, BOOK, GOLD, ITEMS[i - 1], null, "当前 · " + new String[]{"待验","通过","待修"}[mark(p, i)],
			switch(i) {
				case 8 -> "大厅 (5, 8) 与游艺楼 (77, -3) 右键灯牌";
				case 43,44,49,52,53 -> "开房 → 游戏设置，改题目或赛制后重新准备";
				case 50,51 -> "故意留空一格，加一块玻璃，再用第九格提交";
				case 65,66,67,68,69,70,71 -> "右键铜座建塔，右键塔身升级或查看射程";
				case 72 -> "右键商人或第九格绿宝石";
				case 74,75,76,77 -> "开房 → 游戏设置 → 选择波数，每十波一位首领";
				case 89 -> "仅在隔离环境演练，勿中断正式活动";
				case 90 -> "核对 TPS 与服务器日志的怪物峰值、循环耗时";
				default -> "需要多人时先组局，退出后再标记结论";
			});
		v.button(13, SPYGLASS, AQUA, i == 8 ? "前往查看" : "开始体验", () -> {
			p.closeInventory();
			p.performCommand(action);
			p.sendMessage(Component.text("[返回当前验收项 · " + ITEMS[i - 1] + "]", GOLD)
				.clickEvent(ClickEvent.runCommand("/admin-menu arcade " + i)));
		});
		v.button(29, LIME_WOOL, GREEN, "通过并继续", () -> set(p, i, 1, filter));
		v.button(33, RED_WOOL, RED, "待修并继续", () -> set(p, i, 2, filter));
		v.button(40, MILK_BUCKET, YELLOW, "撤销验收结论", () -> set(p, i, 0, filter));
		int page=(int)java.util.stream.IntStream.range(1,i).filter(n->filter==-1||mark(p,n)==filter).count()/45;
		v.show(p, () -> list(p, filter, page*45));
	}

	private static void set(Player p, int id, int value, int filter) {
		if (!p.hasPermission("arcade.admin")) return;
		if (value == 0) p.getPersistentDataContainer().remove(key(id));
		else p.getPersistentDataContainer().set(key(id), PersistentDataType.INTEGER, value);
		if (value == 0) { detail(p, id, filter); return; }
		for (int i = id + 1; i <= ITEMS.length; i++) if (filter == -1 || mark(p, i) == filter) {
			detail(p, i, filter);
			return;
		}
		list(p, filter);
	}
}
