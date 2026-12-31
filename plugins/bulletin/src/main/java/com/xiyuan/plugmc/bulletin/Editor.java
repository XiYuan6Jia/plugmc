package com.xiyuan.plugmc.bulletin;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static com.xiyuan.plugmc.bulletin.Board.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class Editor implements Listener {
	private final Bulletin plugin;
	private final Board board;
	private record Input(long generation, long expires, Consumer<String> submit, Runnable back) {}
	private final Map<UUID, Input> input = new ConcurrentHashMap<>();

	Editor(Bulletin plugin) { this.plugin = plugin; board = plugin.board; }
	private Page page(Player p, String title) { return new Page(plugin,p,title,true); }

	private void ask(Player p, String label, Consumer<String> submit, Runnable back) {
		p.closeInventory();
		input.put(p.getUniqueId(), new Input(board.generation, System.currentTimeMillis()+120000,submit,back));
		p.sendMessage(Component.text("编辑 · " + label + "\n请在两分钟内输入，| 可分隔步骤。输入 cancel 取消。",YELLOW)
			.append(Bulletin.link("取消并返回","cancel",AQUA)));
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void chat(AsyncChatEvent e) {
		var p = e.getPlayer();
		Input prompt = input.remove(p.getUniqueId());
		if (prompt == null) return;
		e.setCancelled(true);
		String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
		Bukkit.getScheduler().runTask(plugin, () -> finish(p,prompt,text));
	}

	void submit(Player p, String text) {
		Input prompt = input.remove(p.getUniqueId());
		if (prompt != null) finish(p,prompt,text.trim());
		else home(p);
	}

	private void finish(Player p, Input prompt, String text) {
		if (!p.isOnline() || !p.hasPermission(Bulletin.ADMIN)) return;
		if (prompt.generation != board.generation || System.currentTimeMillis() > prompt.expires) {
			p.sendMessage("编辑已过期或公告已被修改，请重新打开。");
			home(p);
			return;
		}
		if (text.isBlank() || text.equalsIgnoreCase("cancel")) { prompt.back.run(); return; }
		try { prompt.submit.accept(text); }
		catch (RuntimeException ex) {
			p.sendMessage(Component.text("未保存 · " + ex.getMessage(), RED));
			prompt.back.run();
		}
	}

	@EventHandler public void open(InventoryOpenEvent e) { input.remove(e.getPlayer().getUniqueId()); }
	@EventHandler public void quit(PlayerQuitEvent e) { input.remove(e.getPlayer().getUniqueId()); }

	void home(Player p) { list(p,0); }

	private void list(Player p, int index) {
		var page = page(p,"活动公告管理");
		page.button(2,LANTERN,GOLD,"新建活动专题",() -> create(p,true),"先保存为管理员草稿");
		page.button(4,WRITTEN_BOOK,AQUA,"新建更新公告",() -> create(p,false),"可填写六类更新并关联玩法");
		page.button(6,BELL,YELLOW,"活动提醒设置",() -> reminders(p));
		var ids = new LinkedHashSet<>(keys(board.data,"drafts"));
		ids.addAll(keys(board.data,"posts"));
		int i = 0;
		for (var id : ids.stream().skip(index*28L).limit(28).toList()) {
			var live = board.post(id,false);
			var draft = board.post(id,true);
			var post = draft == null ? live : draft;
			String state = live == null ? "未发布" : live.published() ? "已发布" : live.archive() ? "已归档" : "已撤回";
			page.button(Page.grid(i++),post.event()?LANTERN:WRITTEN_BOOK,GOLD,post.title(),() -> edit(p,id),
				state + (draft != null ? " · 有草稿" : ""),live == null ? "暂无阅读记录" : plugin.readers.stats(live),
				post.event() ? "实际参与 " + plugin.readers.participants(post) + " 人" : "阅读率按本版上线后触达玩家计算",
				"› 编辑、预览与发布");
		}
		page.pages(index,ids.size(),28,n -> list(p,n));
		page.button(48,REPEATER,YELLOW,"重载 board.yml",() -> { plugin.reload(p); home(p); },"配置校验失败保留当前内容");
		page.button(50,COMPARATOR,GREEN,"检查公告与统计",() -> { p.closeInventory(); p.performCommand("bulletin check"); });
		page.show(() -> { p.closeInventory(); p.performCommand("admin-menu"); });
	}

	private void reminders(Player p) {
		var page = page(p,"活动提醒设置");
		Runnable back = () -> reminders(p);
		toggle(page,13,"reminders","全服上线与定时提醒",true,back);
		if (board.data.contains(GameNight.ROOT + "schedule"))
			page.button(22,FIREWORK_STAR,GOLD,"老友游戏局 · 日程提醒",() -> party(p));
		for (int i=0;i<2;i++) {
			String path = i == 0 ? "before-minutes" : "ending-minutes";
			String name = i == 0 ? "开始前" : "结束前";
			page.button(29+4*i,CLOCK,YELLOW,name + " " + board.data.getInt(path) + " 分钟",() ->
				ask(p,"提醒提前分钟数，填 0 关闭",value -> {
					int n = Integer.parseInt(value);
					if (n<0 || n>525600) throw new IllegalArgumentException("分钟数超出范围");
					board.change(y -> y.set(path,n));
					back.run();
				},back),"› 输入分钟数");
		}
		page.show(() -> home(p));
	}

	private void party(Player p) {
		var page = page(p, "老友游戏局 · 北京时间");
		Runnable back = () -> party(p);
		toggle(page,4,GameNight.ROOT + "party-reminders","聚会提醒",true,back);
		int slot = 19;
		for (var key : GameNight.TIMES) {
			String path = GameNight.ROOT + "schedule." + key;
			var pair = board.data.getStringList(path);
			boolean notify = GameNight.NOTIFY.contains(key);
			page.button(slot++, CLOCK, notify ? GOLD : AQUA, pair.get(0), () ->
				ask(p,"北京时间，格式 2026-12-31 22:30", text -> {
					parse(text);
					board.change(y -> y.set(path,List.of(text,pair.get(1))));
					back.run();
				}, back),pair.get(1),notify ? "点击调整提醒时间" : "仅调整展示，倒计时和烟花另行配置");
		}
		page.show(() -> reminders(p));
	}

	private void create(Player p, boolean event) {
		ask(p,event ? "专题名称" : "更新标题",title -> {
			String id = (event ? "event-" : "update-") + UUID.randomUUID().toString().substring(0,12);
			String root = "drafts." + id + ".";
			long now = System.currentTimeMillis();
			board.change(y -> {
				y.set(root+"type",event?"event":"update");
				y.set(root+"title",title);
				y.set(root+"summary",title);
				y.set(root+"published",time(now));
				if (event) {
					y.set(root+"start",time(now));
					y.set(root+"end",time(now+7*86_400_000L));
				}
			});
			edit(p,id);
		},() -> home(p));
	}

	private void toggle(Page page, int slot, String path, String title, boolean fallback, Runnable back) {
		boolean on = board.data.getBoolean(path,fallback);
		page.button(slot,on?LIME_DYE:GRAY_DYE,on?GREEN:GRAY,title + (on?" · 开":" · 关"),() -> {
			board.change(y -> y.set(path,!on));
			back.run();
		},"› 点击切换");
	}

	private void field(Page page, int slot, Material icon, String path, String title, Runnable back) {
		String current = board.data.getString(path,"未填写");
		boolean date = path.endsWith(".start") || path.endsWith(".end");
		page.button(slot,icon,YELLOW,title,() -> ask(page.player,title + (date?" · 北京时间 yyyy-MM-dd HH:mm":""),text -> {
			if (date) parse(text);
			board.change(y -> {
				y.set(path,path.endsWith(".priority") ? Integer.parseInt(text) : text);
				if (date && path.startsWith("drafts.suihua-2027.")) y.set("drafts.suihua-2027.use-festival-time",false);
			});
			back.run();
		},back),current.length()>80?current.substring(0,80)+"…":current,"› 点击编辑");
	}

	private void edit(Player p, String id) {
		String root = "drafts." + id;
		if (board.post(id,true)==null) board.change(y -> copy(y,"posts."+id,root));
		var draft = board.post(id,true);
		var live = board.post(id,false);
		var page = page(p,"编辑草稿 · " + draft.title());
		Runnable back = () -> edit(p,id);
		String prefix = root+".";
		field(page,2,NAME_TAG,prefix+"title","标题",back);
		field(page,4,BOOK,prefix+"summary","宣传语或摘要",back);
		field(page,6,HOPPER,prefix+"priority","展示顺序 · 数字越大越靠前",back);
		toggle(page,10,prefix+"pin","置顶",false,back);
		toggle(page,12,prefix+"important","重要公告",false,back);
		toggle(page,14,prefix+"remind","发送提醒",true,back);
		if (draft.event()) {
			toggle(page,16,prefix+"paused","暂停活动入口",false,back);
			field(page,19,CLOCK,prefix+"start","开始时间",back);
			field(page,20,CLOCK,prefix+"end","结束时间",back);
			field(page,21,COMPASS,prefix+"location","举办地点",back);
			field(page,22,BOOK,prefix+"intro","背景介绍",back);
			field(page,23,WRITABLE_BOOK,prefix+"rules","规则与注意事项",back);
			field(page,24,CHEST,prefix+"reward","奖励说明",back);
			page.button(25,LANTERN,AQUA,"玩法指南与跳转",() -> guides(p,id,0),"已有 " + draft.guides().size() + " 项");
			if (draft.festival()) toggle(page,31,prefix+"use-festival-time","跟随实际商店起止时间",true,back);
		} else {
			for (int i=0;i<CATEGORIES.size();i++) {
				String key = CATEGORIES.get(i);
				field(page,19+i,PAPER,prefix+"sections."+key,key,back);
			}
			page.button(25,ENDER_PEARL,AQUA,"关联玩法按钮",() -> routes(p,id,null,0));
		}
		page.button(37,SPYGLASS,AQUA,"预览玩家页面",() -> plugin.views.open(p,draft,true,back),"不计阅读，不执行跳转");
		page.button(39,LIME_CONCRETE,GREEN,"发布新版本",() -> confirm(p,id,"publish"),"发布后成为新未读，保留旧版本阅读统计");
		if (live != null) {
			page.button(41,RED_CONCRETE,RED,"撤回公告",() -> confirm(p,id,"withdrawn"),"从玩家页面隐藏");
			page.button(43,BOOKSHELF,YELLOW,"归档公告",() -> confirm(p,id,"archive"),"归档当前公开版本，保留历史内容");
		}
		page.button(49,LAVA_BUCKET,RED,"放弃草稿",() -> confirm(p,id,"discard"),"不会影响已发布版本");
		page.show(() -> home(p));
	}

	private void confirm(Player p,String id,String action) {
		var page = page(p,"确认公告操作");
		Runnable back = () -> edit(p,id);
		String label = switch (action) {
			case "publish" -> "发布新版本";
			case "archive" -> "归档";
			case "withdrawn" -> "撤回";
			default -> "放弃草稿";
		};
		page.button(20,LIME_CONCRETE,RED,"确认" + label,() -> {
			String draft = "drafts."+id, live = "posts."+id;
			board.change(y -> {
				if (action.equals("publish")) {
					int revision = y.getInt(live+".revision",0);
					copy(y,draft,live);
					y.set(live+".revision",revision+1);
					y.set(live+".state","live");
					y.set(live+".published",time(System.currentTimeMillis()));
					y.set(draft,null);
				} else if (action.equals("discard")) y.set(draft,null);
				else y.set(live+".state",action);
			});
			p.sendMessage("已" + label + " · " + id);
			home(p);
		},board.post(id,true).title());
		page.button(24,RED_CONCRETE,GRAY,"取消",back);
		page.show(back);
	}

	private void guides(Player p, String id, int index) {
		var page = page(p,"专题玩法");
		String root = "drafts."+id+".guides.";
		var guides = board.post(id,true).guides();
		page.button(4,FEATHER,GOLD,"新增玩法",() -> ask(p,"玩法名称",text -> {
			String key = "play-" + UUID.randomUUID().toString().substring(0,8);
			board.change(y -> {
				y.set(root+key+".title",text);
				y.set(root+key+".status",SOON);
			});
			guide(p,id,key);
		},() -> guides(p,id,index)));
		for (int i=index*28; i<Math.min(guides.size(),index*28+28);i++) {
			String key = guides.get(i);
			page.button(Page.grid(i%28),BOOK,AQUA,board.data.getString(root+key+".title"),
				() -> guide(p,id,key),board.data.getString(root+key+".status"));
		}
		page.pages(index,guides.size(),28,n -> guides(p,id,n));
		page.show(() -> edit(p,id));
	}

	private void guide(Player p,String id,String key) {
		var page = page(p,"编辑玩法介绍");
		String root = "drafts."+id+".guides."+key+".";
		Runnable back = () -> guide(p,id,key);
		String[] props = {"title","intro","location","steps","reward","limit","after"};
		String[] names = {"名称","玩法说明","地点","操作步骤 · 用 | 分隔","奖励","参与次数","结束后的处理"};
		for (int i=0;i<props.length;i++) field(page,10+i,WRITABLE_BOOK,root+props[i],names[i],back);
		String status = board.data.getString(root+"status");
		toggle(page,31,root+"show-reward","列入活动奖励",true,back);
		page.button(21,CLOCK,YELLOW,status,() -> {
			board.change(y -> y.set(root+"status",MODES.get((MODES.indexOf(status)+1)%MODES.size())));
			back.run();
		},"› 点击轮换开放状态");
		var r = board.route(board.data.getString(root+"route"));
		page.button(23,ENDER_PEARL,GOLD,r==null?"选择跳转按钮":r.label(),() -> routes(p,id,key,0));
		page.show(() -> guides(p,id,0));
	}

	private void routes(Player p,String id,String guide,int index) {
		var page = page(p,guide == null ? "勾选更新入口" : "选择玩法入口");
		String root = "drafts."+id+".";
		String path = root+"guides."+guide+".route";
		var options = keys(board.data,"routes");
		for (int i = index*28; i < Math.min(options.size(),index*28+28); i++) {
			String key = options.get(i);
			var route = board.route(key);
			var links = new ArrayList<>(board.data.getStringList(root+"links"));
			boolean chosen = guide == null ? links.contains(key) : key.equals(board.data.getString(path));
			page.button(Page.grid(i%28),chosen?LIME_DYE:ENDER_PEARL,chosen?GREEN:WHITE,route.label(),() -> {
				if (guide == null) {
					if (!links.remove(key)) links.add(key);
					board.change(y -> y.set(root+"links",links));
					routes(p,id,null,index);
				} else {
					board.change(y -> y.set(path,key));
					guide(p,id,guide);
				}
			},route.available()?"入口可用":"功能暂未开放",chosen?"已选择":"点击选择");
		}
		page.pages(index,options.size(),28,n -> routes(p,id,guide,n));
		page.show(() -> { if (guide==null) edit(p,id); else guide(p,id,guide); });
	}
}
