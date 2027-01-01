package com.xiyuan.plugmc.bulletin;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.*;

import static com.xiyuan.plugmc.bulletin.Board.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Views {
	enum Tab {
		NOW("正在进行", CAMPFIRE), NEXT("即将开启", CLOCK), GUIDES("玩法指南", WRITABLE_BOOK),
		UPDATES("更新公告", ANVIL), REWARDS("活动奖励", CHEST), HISTORY("历史活动", BOOKSHELF);
		final String title;
		final Material icon;
		Tab(String title, Material icon) { this.title = title; this.icon = icon; }
	}

	private final Bulletin plugin;
	private final Board board;
	private final Readers readers;

	Views(Bulletin plugin) { this.plugin = plugin; board = plugin.board; readers = plugin.readers; }

	private record Row(Post post, String guide) {}

	private List<Row> entries(Tab tab, String filter, long now) {
		List<Row> rows = new ArrayList<>();
		for (var post : board.visible(now)) {
			String state = post.state(now);
			if (tab == Tab.GUIDES) {
				if (post.event() && !ENDED.equals(state)) for (String id : post.guides()) rows.add(new Row(post, id));
				continue;
			}
			boolean include = switch (tab) {
				case NOW, REWARDS -> post.event() && state.equals(LIVE);
				case NEXT -> post.event() && SOON.equals(state);
				case HISTORY -> post.event() && ENDED.equals(state);
				case UPDATES -> !post.event() && (filter.isBlank() || post.sections().contains(filter));
				default -> false;
			};
			if (include) rows.add(new Row(post, null));
		}
		return rows;
	}

	private void route(Page page, int slot, Material icon, String id, boolean preview, Runnable after, String... hint) {
		var r = board.route(id);
		if (r == null || !r.available()) {
			page.button(slot, GRAY_DYE, GRAY, "暂停开放", null, "入口暂不可用，稍后再来");
			return;
		}
		page.button(slot, icon, GOLD, r.label(), () -> {
			var p = page.player;
			if (preview) { p.sendMessage("公告预览 · 正式按钮将" + r.label()); return; }
			if (!r.available()) { p.sendMessage("入口暂停开放。"); return; }
			p.closeInventory();
			if (!p.performCommand(r.command())) p.sendMessage("入口暂不可用，请稍后再试。");
			if (after != null) after.run();
		}, hint);
	}

	void home(Player p) {
		long now = System.currentTimeMillis();
		var page = new Page(plugin, p, "服务器公告 · 活动与更新", false);
		var posts = board.visible(now);
		for (var item : posts) readers.seen(item, p.getUniqueId());
		page.button(4, BELL, GOLD, "活动公告 · 未读 " + plugin.unread(p.getUniqueId()), () -> home(p),
			"所有时间均为北京时间", "› 点击刷新");
		for (var tab : Tab.values()) {
			var rows = entries(tab, "", now);
			int slot = new int[]{11,13,15,29,31,33}[tab.ordinal()];
			String first = rows.isEmpty() ? "暂无内容" : tab == Tab.GUIDES ? "查看地点、步骤、奖励和个人进度" : rows.getFirst().post.title();
			page.button(slot, tab.icon, tab == Tab.NOW ? GOLD : AQUA, tab.title + " · " + rows.size(),
				() -> list(p,tab,"",0), first, "› 点击浏览");
		}
		var lead = posts.stream().filter(post -> !ENDED.equals(post.state(now))).findFirst();
		lead.ifPresent(post -> postButton(page, 22, post, () -> open(p, post, false, () -> home(p))));
		boolean muted = readers.muted(p.getUniqueId());
		page.button(48, muted ? GRAY_DYE : NOTE_BLOCK, YELLOW, "普通提醒 · " + (muted ? "关闭" : "开启"),
			() -> { readers.toggle(p.getUniqueId()); home(p); }, "重要公告仍会提醒", "› 点击切换");
		route(page, 50, PAPER, "news", false, null, "周报、物产与财经行情");
		page.show(Bukkit.getPluginManager().isPluginEnabled("server-menu") ? () -> p.performCommand("server-menu:menu world") : null);
	}

	private void postButton(Page page, int slot, Post post, Runnable action) {
		boolean unread = readers.unread(post,page.player.getUniqueId());
		page.timer(() -> post.event() ? post.clock(System.currentTimeMillis()) : String.join(" / ", post.sections()),
			status -> page.button(slot, post.event() ? LANTERN : WRITTEN_BOOK, unread ? YELLOW : WHITE,
			(unread ? "● " : "") + (post.pinned() ? "置顶 · " : "") + post.title(), action,
			(post.important() ? "重要 · " : "") + status,
			shortText(post.summary()), "发布于 " + time(post.publishedAt()), unread ? "› 未读 · 点击查看" : "› 已读 · 再次查看"));
	}

	void current(Player p) {
		var rows = entries(Tab.NOW,"",System.currentTimeMillis());
		if (rows.size() == 1) open(p,rows.getFirst().post,false,() -> back(p, Tab.NOW));
		else list(p,Tab.NOW,"",0);
	}

	void list(Player p, Tab tab, String filter, int requested) {
		var rows = entries(tab,filter,System.currentTimeMillis());
		int index = Math.min(requested, Math.max(0, (rows.size()-1) / 21));
		var page = new Page(plugin,p,tab.title + (filter.isEmpty() ? "" : " · " + filter),false);
		Runnable back = () -> list(p,tab,filter,index);
		page.button(4,tab.icon,GOLD,tab.title + " · " + rows.size(), back, "● 表示未读 · 点击刷新");
		if (rows.isEmpty()) page.button(22, PAPER, GRAY,"本栏暂无内容", () -> home(p), "› 返回公告首页");
		for (int i = 21*index; i < Math.min(rows.size(),21*(index+1)); i++) {
			var row = rows.get(i);
			var post = row.post;
			int slot = Page.grid(i % 21);
			if (row.guide != null) guideIcon(page,slot,post,row.guide,() -> {
				readers.read(post,p.getUniqueId());
				guide(p,post,row.guide,false,back);
			});
			else postButton(page,slot,post,() -> {
				if (tab == Tab.REWARDS) {
					readers.read(post,p.getUniqueId());
					rewards(p,post,false,back,0);
				} else open(p,post,false,back);
			});
		}
		if (tab == Tab.UPDATES) {
			page.button(37, BOOK, GOLD,"全部更新", () -> list(p,tab,"",0));
			for (int i = 0; i < CATEGORIES.size(); i++) {
				String type = CATEGORIES.get(i);
				page.button(38+i,List.of(LIME_DYE,LIGHT_BLUE_DYE,YELLOW_DYE,RED_DYE,PURPLE_DYE,BELL).get(i),
					type.equals(filter) ? YELLOW : WHITE,type,() -> list(p,tab,type,0),"› 按类别筛选");
			}
		}
		page.pages(index,rows.size(),21,n -> list(p,tab,filter,n));
		page.show(() -> back(p, tab));
	}

	private void back(Player p, Tab tab) {
		String target = tab == Tab.NOW ? "current" : tab.name().toLowerCase(java.util.Locale.ROOT);
		if (!com.xiyuan.plugmc.ui.MenuOrigin.back(p, target)) home(p);
	}

	void open(Player p, Post post, boolean preview, Runnable back) {
		if (!preview) readers.read(post,p.getUniqueId());
		if (post.event()) topic(p,post,preview,back,0);
		else article(p,post,preview,back,0);
	}

	private void guideIcon(Page page, int slot, Post post, String id, Runnable open) {
		var g = post.guide(id);
		String status = board.guideState(post,g,System.currentTimeMillis());
		Material icon = Material.getMaterial(g.getString("icon","BOOK"));
		page.button(slot,icon == null || !icon.isItem() || icon.isAir() ? BOOK : icon, LIVE.equals(status) ? AQUA : GRAY,
			g.getString("title"),open,status + " · " + post.title(),g.getString("intro",""),"› 查看玩法详情");
	}

	private String stamp(Post post, boolean preview) {
		return preview ? "预览 · 尚未发布本次修改" : "发布时间  " + time(post.publishedAt());
	}

	private void topic(Player p, Post post, boolean preview, Runnable back, int index) {
		var page = new Page(plugin,p,(preview ? "预览 · " : "") + post.title(),preview);
		var values = post.details(p);
		var c = post.c();
		var guides = post.guides();
		Runnable refresh = () -> topic(p,post,preview,back,index);
		long now = System.currentTimeMillis();
		page.button(4,LANTERN,GOLD,post.title(),refresh,post.summary(),stamp(post,preview),"› 刷新剩余时间和进度");
		page.button(10,BOOK,YELLOW,"活动介绍",() -> read(p,post.title(),c.getString("intro",post.summary()),preview,refresh,0),
			shortText(c.getString("intro",post.summary())),"› 阅读完整介绍");
		page.timer(() -> post.clock(System.currentTimeMillis()), status ->
			page.button(11,CLOCK,AQUA,status,refresh,"北京时间","开始  " + time(post.start()),"结束  " + time(post.end()),"› 点击刷新"));
		page.button(12,COMPASS,YELLOW,"举办地点",null,c.getString("location","详见各玩法"));
		page.button(14,CHEST,GOLD,"活动奖励",() -> rewards(p,post,preview,refresh,0),format(c.getString("reward","详见各玩法"),values),"› 查看奖励");
		page.button(15,PLAYER_HEAD,GREEN,"我的参与进度",refresh,readers.progress(post,p,"progress",values),"› 点击刷新");
		page.button(16,WRITABLE_BOOK,YELLOW,"规则与注意事项",() -> read(p,"活动规则",c.getString("rules","详见各玩法"),preview,refresh,0),
			shortText(c.getString("rules","详见各玩法")),"› 阅读完整规则");
		for (int i = index*21; i < Math.min(guides.size(),index*21+21); i++) {
			String id = guides.get(i);
			guideIcon(page,Page.grid(i%21)+9,post,id,() -> guide(p,post,id,preview,refresh));
		}
		if (GameNight.ID.equals(post.id()) && c.contains("schedule")) {
			String schedule = GameNight.plan(c);
			page.button(13, BELL, GOLD, "今晚安排 · 北京时间", () -> read(p,"今晚安排",schedule,preview,refresh,0),
				schedule.split("\n"));
			if (LIVE.equals(post.state(now))) {
				route(page,48,FIREWORK_STAR,"arcade",preview,null);
				route(page,50,ENDER_PEARL,"arcade-home",preview,null);
			}
		}
		if (post.festival() && LIVE.equals(post.state(now)) && festivalReady(post)) {
			route(page,48,GOLD_NUGGET,"coins",preview,null);
			route(page,50,BARREL,"shop",preview,null);
		}
		page.pages(index,guides.size(),21,n -> topic(p,post,preview,back,n));
		page.show(back);
	}

	private boolean festivalReady(Post post) {
		return post.linked() && FestivalLink.available("shop");
	}

	private void guide(Player p, Post post, String id, boolean preview, Runnable back) {
		var g = post.guide(id);
		var fields = post.details(p);
		var state = board.guideState(post,g,System.currentTimeMillis());
		var page = new Page(plugin,p,(preview ? "预览 · " : "") + g.getString("title"),preview);
		Runnable refresh = () -> guide(p,post,id,preview,back);
		String steps = format(g.getString("steps","开放前会在这里公布操作步骤。"),fields);
		if (g.contains("sound-tip")) steps += "|" + g.getString("sound-tip");
		StringBuilder numbered = new StringBuilder();
		int n = 0;
		for (String step : steps.split("[|\\n]")) if (!step.isBlank()) numbered.append(++n).append("  ").append(step.strip()).append('\n');
		String reward = format(g.getString("reward","奖励将在开放时公布。"),fields);
		String limit = format(g.getString("limit","开放前公布"),fields);
		String after = g.getString("after","物品规则将在开放时公布。");
		String where = g.getString("location",post.c().getString("location","待公布"));
		String full = String.join("\n",g.getString("intro",""),"地点  " + where,numbered.toString(),"奖励  " + reward,"次数  " + limit,"活动结束后  " + after);
		page.button(4,BOOK,GOLD,state + " · " + g.getString("title"),() -> read(p,g.getString("title"),full,preview,refresh,0),
			shortText(g.getString("intro","")),"› 阅读完整指南");
		page.button(11,COMPASS,AQUA,"在哪里参加",null,shortText(where));
		page.button(13,WRITABLE_BOOK,YELLOW,"怎样参加",() -> read(p,"操作步骤",numbered.toString(),preview,refresh,0),
			shortText(numbered.toString()),"› 阅读完整步骤");
		page.button(15,CHEST,GOLD,"能获得什么",() -> read(p,"奖励说明",reward,preview,refresh,0),shortText(reward),"› 查看详情");
		page.button(29,CLOCK,AQUA,"参与次数",null,shortText(limit));
		page.button(31,PLAYER_HEAD,GREEN,"我的进度",refresh,
			SOON.equals(state) ? "即将开放，尚未开始" : readers.progress(post,p,id,fields),"› 刷新进度");
		page.button(33,BOOKSHELF,YELLOW,"活动结束后",null,shortText(after));
		if (LIVE.equals(state)) {
			var r = board.route(g.getString("route"));
			page.button(22,ENDER_PEARL,GOLD,"▶ " + r.label(),() -> {
				if (preview) { p.sendMessage("预览模式，不会执行实际操作。"); return; }
				if (!LIVE.equals(board.guideState(post,g,System.currentTimeMillis()))) { refresh.run(); return; }
				p.closeInventory();
				if (!p.performCommand(r.command())) p.sendMessage("暂时无法进入该玩法。");
				p.sendMessage(Bulletin.link("返回专题","view " + post.id(),AQUA));
			},"› 点击参与");
			if (GameNight.ID.equals(post.id()) && (id.equals("builders") || id.equals("gourd_guard"))) {
				boolean build=id.equals("builders");
				route(page,37,FEATHER,build?"build-solo":"guard-solo",preview,null);
				route(page,41,OAK_DOOR,build?"build-room":"guard-room",preview,null);
			}
			if (post.festival()) {
				if (Set.of("music","fireworks","snow").contains(id)) route(page,37,LANTERN,"city",preview,null);
				if (id.equals("fireworks")) {
					route(page,39,END_CRYSTAL,"mega",preview,null);
					route(page,41,FIREWORK_ROCKET,"preview",preview,null,"三地同时开始，影响全服", "› 点击启动 10 秒预演倒计时");
				}
				if (id.equals("shop")) route(page,39,BOOK,"progress",preview,null);
				if (festivalReady(post)) route(page,50,BARREL,id.equals("shop") ? "coins" : "shop",preview,null);
			}
		} else page.button(22,GRAY_DYE,GRAY,state,null,"当前不可参与");
		page.button(48,GOLD_INGOT,GOLD,"查看活动奖励",() -> rewards(p,post,preview,refresh,0));
		page.button(49,LANTERN,AQUA,"返回专题",() -> topic(p,post,preview,() -> home(p),0));
		page.show(back);
	}

	private static String shortText(String s) {
		var lines = Page.wrap(s);
		return lines.size() > 7 ? String.join("\n",lines.subList(0,7)) + "…" : s;
	}

	private void rewards(Player p, Post post, boolean preview, Runnable back, int index) {
		var page = new Page(plugin,p,"活动奖励 · " + post.title(),preview);
		var values = post.details(p);
		List<String> ids = post.guides().stream().filter(id -> post.guide(id).contains("reward")
			&& post.guide(id).getBoolean("show-reward",true)
			&& LIVE.equals(board.guideState(post,post.guide(id),System.currentTimeMillis()))).toList();
		Runnable refresh = () -> rewards(p,post,preview,back,index);
		String text = format(post.c().getString("reward","详情见各玩法"),values);
		page.button(4,CHEST,GOLD,post.title(),() -> read(p,"活动奖励",text,preview,refresh,0),shortText(text));
		for (int i = 21*index; i < Math.min(ids.size(),21*(index+1)); i++) {
			String id = ids.get(i);
			var g = post.guide(id);
			page.button(Page.grid(i%21),id.equals("snow") ? SNOWBALL : id.equals("shop") ? BARREL : GOLD_NUGGET,YELLOW,g.getString("title"),() -> guide(p,post,id,preview,refresh),
				shortText(format(g.getString("reward"),values)),board.guideState(post,g,System.currentTimeMillis()),"› 打开指南");
		}
		if (post.festival() && LIVE.equals(post.state(System.currentTimeMillis())) && festivalReady(post)) {
			var stores = List.of("flowers", "tea", "cake", "candy");
			for (int i=0;i<stores.size();i++) {
				String store = stores.get(i);
				route(page,37+i*2,List.of(PINK_TULIP,FLOWER_POT,CAKE,SWEET_BERRIES).get(i),store,preview,null,
					values.getOrDefault("stock_"+store,"库存暂不可用"),"› 进入店铺");
			}
			route(page,48,BOOK,"progress",preview,null);
			route(page,50,BARREL,"shop",preview,null);
		}
		page.pages(index,ids.size(),21,n -> rewards(p,post,preview,back,n));
		page.show(back);
	}

	private void article(Player p, Post post, boolean preview, Runnable back, int index) {
		var page = new Page(plugin,p,(preview ? "预览 · " : "") + post.title(),preview);
		Runnable refresh = () -> article(p,post,preview,back,index);
		page.button(4,WRITTEN_BOOK,GOLD,post.title(),() -> read(p,post.title(),post.summary(),preview,refresh,0),
			stamp(post,preview),shortText(post.summary()));
		for (String type : post.sections()) {
			int i = CATEGORIES.indexOf(type);
			String body = post.c().getString("sections." + type);
			page.button(new int[]{11,13,15,20,22,24}[i],List.of(LIME_DYE,LIGHT_BLUE_DYE,YELLOW_DYE,RED_DYE,PURPLE_DYE,BELL).get(i),
				YELLOW,type,() -> read(p,type,body,preview,refresh,0),shortText(body),"› 阅读全文");
		}
		var links = post.c().getStringList("links");
		if (!post.archive()) {
			for (int i = index*7; i < Math.min(links.size(),index*7+7); i++)
				route(page,37+i%7,ENDER_PEARL,links.get(i),preview,null);
			page.pages(index,links.size(),7,n -> article(p,post,preview,back,n));
		}
		page.show(back);
	}

	private void read(Player p, String title, String body, boolean preview, Runnable back, int index) {
		var lines = Page.wrap(body);
		var page = new Page(plugin,p,title,preview);
		page.button(4,BOOK,GOLD,title,null,"依次查看下方书页");
		for (int i = index*32; i < Math.min(lines.size(),(index+1)*32); i+=8)
			page.button(19+(i%32)/4,WRITTEN_BOOK,WHITE,"第 " + (i/8+1) + " 段",null,
				lines.subList(i,Math.min(i+8,lines.size())).toArray(String[]::new));
		page.pages(index,lines.size(),32,n -> read(p,title,body,preview,back,n));
		page.show(back);
	}
}
