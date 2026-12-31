package com.xiyuan.plugmc.arcade;

import com.xiyuan.plugmc.roles.PlayerRoleService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.io.IOException;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import static com.xiyuan.plugmc.arcade.Rooms.*;

final class Views {
	private final Arcade a;
	private final Rooms rooms;
	private final Map<UUID,Page> viewing = new HashMap<>();
	Views(Arcade a) { this.a = a; rooms = a.rooms; }

	void refresh(Room r) {
		r.each(p -> {
			var page = viewing.get(p.getUniqueId());
			if (page != null && p.getOpenInventory().getTopInventory().getHolder(false) == page) room(p, r);
		});
	}

	void home(Player p) {
		Room mine = rooms.of(p.getUniqueId());
		if (a.playing(p.getUniqueId())) {
			var v = new Page("对局中 · 安全退出");
			v.button(20, ENDER_PEARL, AQUA, "恢复并回原位", () -> a.exit(p, false));
			v.button(24, LANTERN, GOLD, "恢复并返回主城", () -> a.exit(p, true));
			v.button(13, SHIELD, GREEN, "继续游戏", p::closeInventory);
			if (mine != null && mine.state == State.RUNNING && mine.round.fixedKit())
				v.button(22, CRAFTING_TABLE, GOLD, "本局操作", () -> mine.round.controls(p, () -> home(p)));
			if (p.hasPermission("arcade.admin")) v.button(40, REDSTONE_BLOCK, RED, "管理员结束本局", () -> confirm(p,
				"结束本局并恢复所有角色", () -> rooms.finish("管理员结束游戏", false), () -> home(p)));
			v.show(p, p::closeInventory);
			return;
		}
		var v = new Page("小游戏中心 · 游艺楼");
		v.button(4, FIREWORK_STAR, GOLD, "老友同乐", null, "房间制多人游戏 · 自带物品会妥善保存", "离开自动返回原位 · 不使用金币");
		v.button(10, BOOKSHELF, AQUA, "全部游戏", () -> games(p, false));
		v.button(12, EMERALD, GREEN, "当前开放", () -> games(p, true));
		v.button(14, CLOCK, YELLOW, "等待中的房间", () -> list(p, true, false));
		v.button(16, BOW, AQUA, "进行中的对局", () -> list(p, false, false));
		v.button(20, CRAFTING_TABLE, GOLD, "创建房间", () -> games(p, true), "选择玩法后创建");
		v.button(22, OAK_DOOR, AQUA, "我的房间", () -> {
			if (mine == null) list(p, true, false); else room(p, mine);
		}, mine == null ? "尚未加入 · 查看空房" : mine.title());
		v.button(24, PAPER, AQUA, "好友邀请", () -> invitations(p));
		v.button(29, WRITABLE_BOOK, AQUA, "我的游戏记录", () -> stats(p, false));
		v.button(31, GOLDEN_HELMET, GOLD, "游戏排行榜", () -> stats(p, true));
		v.button(33, BOOK, GREEN, "玩法帮助", () -> games(p, false), "选择游戏查看规则与作者", "加入 → 准备 → 房主开始 → 倒计时五秒", "游戏中点菜单可安全退出");
		int pos = 38;
		for (Game g : a.games.values()) {
			if (pos > 42) break;
			card(v, pos, g, () -> details(p,g));
			pos += 2;
		}
		v.button(49, LEVER, LIGHT_PURPLE, "金币游艺", () -> p.performCommand("games"), "21 点 · 幸运转盘 · 老虎机");
		v.show(p, () -> p.performCommand("menu"));
	}

	void games(Player p, boolean open) {
		var v = new Page(open ? "当前开放 · 选择游戏" : "全部游戏 · 玩法介绍");
		int slot = 10;
		for (Game g : a.games.values()) {
			if (open && !a.open(g)) continue;
			card(v, slot++, g, () -> details(p, g));
		}
		if (slot == 10) v.button(22, CLOCK, YELLOW, "暂无开放游戏", null, "请稍后再试");
		v.show(p, () -> home(p));
	}

	void card(Page v, int slot, Game game, Runnable click) {
		var g = game.info();
		var group = rooms.all.values().stream().filter(r -> r.game == game).toList();
		v.button(slot, g.icon(), GOLD, g.title() + (a.open(game) ? " · 开放" : " · 暂停"), click,
			g.original(), g.rules(), game.guide()[0],
			g.minimum() + "～" + g.capacity() + " 人 · 推荐 " + g.recommended() + " 人",
			"房间 " + group.size() + " · 对局人数 " + group.stream().filter(r -> !r.waiting()).mapToInt(r -> r.members.size()).sum(),
			"简体中文 · 原版客户端 · 无需资源包", g.source());
	}

	void details(Player p, Game g) {
		var v = new Page(g.info().title() + " · 玩法介绍");
		card(v, 4, g, null);
		if (a.open(g)) {
			int slot = 19;
			for (Policy policy : Policy.values()) {
				v.button(slot, policy == Policy.PUBLIC ? OAK_DOOR : policy == Policy.PRIVATE ? IRON_DOOR : PAPER,
					GREEN, "创建 · " + policy.label, () -> rooms.create(p, g, policy));
				slot += 2;
			}
			v.button(25, COMPASS, GOLD, "加入游戏", () -> list(p, true, false));
		}
		if (a.open(g) && g.solo() != null) v.button(13, FIREWORK_ROCKET, GREEN, "单人游玩", () -> solo(p,g), "选择难度后直接开始");
		v.button(30, COMPARATOR, AQUA, "游戏设置", () -> settings(p, g, rooms.of(p.getUniqueId())));
		v.button(32, BOOK, YELLOW, "我的战绩", () -> board(p, g, false));
		v.button(40, MAP, GOLD, "玩法与来源", () -> {
			p.closeInventory();
			Component text = Component.text(g.info().source(), AQUA);
			p.sendMessage(g.reference().isEmpty() ? text : text.clickEvent(ClickEvent.openUrl(g.reference())));
		}, g.guide());
		v.show(p, () -> home(p));
	}

	void solo(Player p, Game game) {
		var option = game.solo();
		if (option == null || !a.open(game)) { details(p,game); return; }
		var v = new Page("单人游玩 · " + option.title());
		for (int i=0; i<option.choices().size(); i++) {
			int index = i;
			v.button(10+i, game.info().icon(), GOLD, option.choices().get(i), () -> {
				if (rooms.of(p.getUniqueId()) != null) { p.sendMessage("请先离开当前房间"); return; }
				rooms.create(p, game, Policy.INVITE);
				var r = rooms.of(p.getUniqueId());
				if (r == null) return;
				r.options.put(option.title(), index);
				r.ready.add(r.host);
				room(p,r);
				rooms.start(p,r);
			});
		}
		v.show(p, () -> details(p,game));
	}

	void list(Player p, boolean waiting, boolean admin) {
		var v = new Page(admin ? "全部房间 · 管理" : waiting ? "等待玩家" : "正在进行");
		int slot = 9;
		for (Room r : rooms.all.values()) {
			if (!admin && (waiting != r.waiting() || r.policy == Policy.INVITE && !r.members.containsKey(p.getUniqueId()))) continue;
			if (slot >= 45) break;
			v.button(slot++, r.game.info().icon(), GOLD, r.title(), () -> {
				if (admin) manage(p, r);
				else if (r.members.containsKey(p.getUniqueId())) room(p, r);
				else if (waiting) rooms.join(p, r, false);
				else p.sendMessage("本局已开场，请等下一局");
			}, r.policy.label + " · " + r.state.label, "房主 " + r.members.get(r.host) + " · 人数 " + r.members.size(),
				waiting ? "点击加入或提出申请" : "当前不可加入");
		}
		if (slot == 9) v.button(22, PAPER, GRAY, "暂无房间", () -> games(p, true), "查看开放游戏");
		v.show(p, () -> { if (admin) admin(p); else home(p); });
	}

	void room(Player p, Room r) {
		UUID id = p.getUniqueId();
		if (!r.waiting() || !r.members.containsKey(id)) { home(p); return; }
		var v = new Page(r.title());
		viewing.put(id, v);
		v.button(4, NETHER_STAR, GOLD, "房主 " + r.members.get(r.host), null, r.policy.label,
			"已准备 " + r.ready.size() + " / " + r.members.size() + " · 上限 " + r.game.info().capacity());
		int slot = 10;
		for (var entry : r.members.entrySet()) {
			UUID member = entry.getKey();
			boolean ready = r.ready.contains(member);
			v.button(slot++, ready ? LIME_DYE : YELLOW_DYE, ready ? GREEN : YELLOW, entry.getValue(),
				r.host(p) && !member.equals(id) ? () -> member(p, r, member, false) : null,
				ready ? "已准备" : "未准备", r.host(p) ? "点其他成员可移交或移除" : "等待房主开始");
			if (slot == 17) slot = 19;
		}
		v.button(28, LIME_WOOL, GREEN, r.ready.contains(id) ? "取消准备" : "准备", () -> {
			if (!r.waiting() || !r.members.containsKey(id)) return;
			if (!r.ready.add(id)) r.ready.remove(id);
			refresh(r);
		});
		v.button(30, PAPER, AQUA, "邀请好友", () -> invite(p, r), "由房主邀请在线玩家");
		v.button(32, COMPARATOR, YELLOW, "游戏设置", () -> settings(p, r.game, r), "房主修改参数后需重新准备");
		if (r.host(p)) {
			v.button(34, FIREWORK_ROCKET, GOLD, "开始游戏", () -> rooms.start(p, r), "人数达标，全部准备再开始");
			v.button(42, TNT, RED, "解散房间", () -> confirm(p, "解散等待室", () -> {
				if (r.waiting() && r.host(p)) rooms.close(r);
			}, () -> room(p, r)));
		}
		v.button(38, RED_DYE, RED, "离开房间", () -> { if (rooms.of(id) == r) rooms.leave(id); home(p); });
		v.show(p, () -> home(p));
	}

	void member(Player p, Room r, UUID id, boolean admin) {
		var v = new Page("成员 · " + r.members.get(id));
		Runnable back = () -> { if (admin) manage(p, r); else room(p, r); };
		if (!admin) v.button(20, GOLDEN_HELMET, GOLD, "移交房主", () -> {
			if (r.host(p) && r.waiting() && r.members.containsKey(id)) {
				r.host = id;
				rooms.invites.values().removeIf(i -> i.room() == r);
				refresh(r);
			}
			back.run();
		});
		v.button(24, RED_DYE, RED, "移除成员", () -> {
			if (r.members.containsKey(id) && (admin ? a.admin(p) : r.host(p) && r.waiting())) rooms.leave(id);
			back.run();
		});
		v.show(p, back);
	}

	void invite(Player p, Room r) {
		if (!r.host(p)) { p.sendMessage("请由房主邀请"); return; }
		var v = new Page("邀请在线好友");
		int slot = 9;
		for (var target : Bukkit.getOnlinePlayers()) {
			if (rooms.of(target.getUniqueId()) == null)
				v.button(slot++, PLAYER_HEAD, GREEN, target.getName(), () -> rooms.invite(p, r, target, false));
		}
		if (slot == 9) v.button(22, CLOCK, GRAY, "暂时没有可邀请的玩家", null);
		v.show(p, () -> room(p, r));
	}

	void invitations(Player p) {
		var v = new Page("好友邀请 · 私人房申请");
		int slot = 9;
		for (var entry : rooms.invites.entrySet()) {
			var i = entry.getValue();
			if (!i.target().equals(p.getUniqueId()) || System.currentTimeMillis() > i.until()) continue;
			String code = entry.getKey().toString();
			v.button(slot, LIME_DYE, GREEN, "接受 · " + i.room().title(), () -> rooms.answer(p, code, true),
				"申请人或受邀人 " + Bukkit.getOfflinePlayer(i.guest()).getName());
			v.button(slot + 1, RED_DYE, RED, "拒绝", () -> { rooms.answer(p, code, false); invitations(p); });
			slot += 2;
		}
		if (slot == 9) v.button(22, PAPER, GRAY, "没有待处理邀请", null);
		v.show(p, () -> home(p));
	}

	void settings(Player p, Game g, Room r) {
		var v = new Page("玩法参数 · 点击轮换");
		int slot = 10;
		for (var o : g.options()) {
			int idx = r == null || r.game != g ? 0 : r.options.getOrDefault(o.title(), 0);
			v.button(slot++, COMPARATOR, GOLD, o.title() + " · " + o.choices().get(idx), () -> {
				if (r == null || r.game != g || !r.host(p) || !r.waiting()) { p.sendMessage("请由房主在等待时设置"); return; }
				if (o.choices().size()>10) { choices(p,g,r,o,0); return; }
				r.options.put(o.title(), (idx + 1) % o.choices().size());
				r.ready.clear();
				refresh(r);
				settings(p, g, r);
			}, o.choices().size()>10?"点击选择 · 单人指定题目优先":String.join(" / ", o.choices()));
		}
		v.show(p, () -> { if (r != null) room(p, r); else details(p, g); });
	}

	void choices(Player p,Game g,Room r,Game.Option o,int offset){
		var v=new Page(o.title());
		for(int i=offset;i<Math.min(offset+45,o.choices().size());i++){
			int index=i;
			v.button(i-offset,BRICKS,GOLD,o.choices().get(i),()->{
				if(!r.host(p)||!r.waiting())return;
				r.options.put(o.title(),index);
				r.ready.clear();
				refresh(r);
				settings(p,g,r);
			});
		}
		if(offset>0)v.button(46,PAPER,AQUA,"上一页",()->choices(p,g,r,o,offset-45));
		if(offset+45<o.choices().size())v.button(52,PAPER,AQUA,"下一页",()->choices(p,g,r,o,offset+45));
		v.show(p,()->settings(p,g,r));
	}

	void stats(Player p, boolean ranking) {
		var v = new Page(ranking ? "排行榜 · 选择游戏" : "战绩 · 选择游戏");
		int pos=20;
		for (Game g : a.games.values()) {
			v.button(pos,g.info().icon(),GOLD,g.info().title(),()->board(p,g,ranking));
			pos+=2;
		}
		v.show(p,()->home(p));
	}

	void board(Player p,Game game,boolean ranking) {
		if (a.records == null) { p.sendMessage("战绩暂不可用"); return; }
		var v = new Page(game.info().title() + (ranking ? " · 排行榜" : " · 我的战绩"));
		int slot = 9;
		{
			var rows = a.records.rows(game.info().id());
			for (var row : rows.entrySet().stream().filter(e -> ranking || e.getKey().equals(p.getUniqueId()))
					.sorted(Comparator.comparingInt(e -> -e.getValue().wins())).limit(27).toList()) {
				var s = row.getValue();
				if (slot >= 45) break;
				var lore = new ArrayList<String>();
				lore.add("共 " + s.games() + " 局 · 胜场 " + s.wins() + " · 连胜 " + s.streak());
				lore.add("累计 " + s.seconds() + " 秒 · " + s.last());
				var more=a.records.details(game.info().id(),row.getKey());
				if(more.getOrDefault("轮数",0L)>0) lore.add("平均完成度 · "+more.get("完成度总和")/more.get("轮数")/100.0+"%");
				more.entrySet().stream().filter(e->!e.getKey().equals("完成度总和")).toList().stream().sorted(Map.Entry.comparingByKey())
					.forEach(e -> lore.add(e.getKey().replaceFirst("^(min|max)[.]","") + " · " + switch(e.getKey()) {
						case "max.最佳完成度" -> e.getValue()/100.0+"%";
						case "min.最快完美" -> e.getValue()/20.0+" 秒";
						default -> e.getValue().toString();
					}));
				v.button(slot++, game.info().icon(), GOLD, s.name() + " · " + game.info().title(), null, lore.toArray(String[]::new));
			}
		}
		if (slot == 9) v.button(22, PAPER, GRAY, "暂无完整对局", null);
		v.show(p, () -> home(p));
	}

	void confirm(Player p, String text, Runnable yes, Runnable back) {
		var v = new Page("请确认");
		v.button(20, RED_WOOL, RED, text, () -> { p.closeInventory(); yes.run(); });
		v.button(24, GREEN_WOOL, GREEN, "取消", back);
		v.show(p, back);
	}

	void admin(Player p) {
		if (!a.admin(p)) return;
		var v = new Page("小游戏管理");
		v.admin = true;
		v.button(4, CLOCK, GOLD, "运行与地图自检", () -> p.sendMessage(a.report()), "TPS " + Math.round(Bukkit.getTPS()[0] * 10) / 10.0,
			"房间 " + rooms.all.size() + " · 待恢复 " + a.sessions.pending().size(), "地图仅允许已注册的服务端适配器", a.worlds.report());
		v.button(19, BOOK, YELLOW, "全部房间与成员", () -> list(p, true, true));
		v.button(21, GRASS_BLOCK, AQUA, "副本与维度", () -> a.worlds.show(p, 0));
		v.button(23, ENDER_CHEST, AQUA, "角色恢复与异常", () -> recovery(p));
		v.button(25, REDSTONE_BLOCK, RED, "安全重置空副本", () -> {
			if (a.admin(p)) p.sendMessage(a.worlds.release() ? "空副本已释放" : "请先结束游戏并完成恢复");
		});
		v.button(40, LANTERN, GOLD, "结束全部房间并回主城", () -> confirm(p, "通知后安全结束并回城", () -> a.evacuate(p), () -> admin(p)));
		int slot = 10;
		for (var g : a.games.values()) v.button(slot++, g.info().icon(), GREEN, g.info().title() + (a.open(g) ? " · 开放" : " · 关闭"),
			() -> {
				if (!a.admin(p)) return;
				a.getConfig().set("enabled." + g.info().id(), !a.open(g));
				a.saveConfig();
				admin(p);
			}, "点击切换接待新玩家");
		v.show(p, () -> p.performCommand("admin-menu"));
	}

	void recovery(Player p) {
		if (!a.admin(p)) return;
		var v = new Page("待恢复角色 · 历史记录");
		v.admin = true;
		int slot = 9;
		for (UUID id : a.sessions.pending()) {
			if (slot >= 44) break;
			v.button(slot++, CHEST, YELLOW, String.valueOf(Bukkit.getOfflinePlayer(id).getName()), () -> {
				Player target = Bukkit.getPlayer(id);
				if (target == null) { p.sendMessage("玩家离线，下次登录将自动恢复"); return; }
				if (a.admin(p)) a.exit(target, true);
			}, "点击安全退出并回城", "离线角色等待下次登录");
		}
		try (var paths = java.nio.file.Files.walk(a.sessions.root, 2)) {
			for (var path : paths.filter(f -> f.toString().endsWith(".log"))
					.sorted(Comparator.comparingLong(f -> -f.toFile().lastModified())).limit(12).toList()) {
				if (slot >= 45) break;
				var lines = java.nio.file.Files.readAllLines(path);
				String name = Bukkit.getOfflinePlayer(UUID.fromString(path.getFileName().toString().split("[.]")[0])).getName();
				v.button(slot++, PAPER, AQUA, name + " · " + path.getParent().getFileName().toString().substring(0, 8), null, lines.toArray(String[]::new));
			}
		} catch (IOException ex) { a.worlds.fail(ex); }
		v.show(p, () -> admin(p));
	}

	void manage(Player p, Room r) {
		if (!a.admin(p) || r.state == State.CLOSED) { admin(p); return; }
		var v = new Page(r.title());
		int slot = 10;
		for (var member : r.members.entrySet()) v.button(slot++, PLAYER_HEAD, AQUA, member.getValue(),
			() -> member(p, r, member.getKey(), true));
		v.button(40, REDSTONE_BLOCK, RED, "强制结束并恢复", () -> confirm(p, "结束这个房间", () -> {
			if (a.admin(p)) rooms.close(r);
		}, () -> manage(p, r)));
		v.show(p, () -> admin(p));
	}
}
