package com.xiyuan.plugmc.newyear;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;

import com.xiyuan.plugmc.hub.KoiPond;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.Period.EVENT;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;
import static org.bukkit.persistence.PersistentDataType.STRING;

final class KoiAdmin implements Listener {
	private final KoiMenu menu;
	private final KoiFestival game;
	private final NewYearPlugin plugin;
	private record Prompt(Key key,String field) {}
	private final Map<UUID,Prompt> prompts=new HashMap<>();

	KoiAdmin(KoiMenu menu,NewYearPlugin plugin) {
		this.menu=menu;
		this.game=menu.game;
		this.plugin=plugin;
		Bukkit.getPluginManager().registerEvents(this,plugin);
	}

	void home(Player p) {
		if (!p.hasPermission("newyear.admin")) return;
		var r=game.rules;
		var page=new FestivalPage(p,game.tokens.settings,true,"锦鲤迎春 · 活动管理");
		page.button(4,COMPARATOR,GOLD,"活动自检与全服统计",()->{ p.closeInventory(); p.performCommand("newyear admin check"); },game.check());
		for (var pool:KoiPond.values()) {
			long n=game.tokens.journal.all().stream().filter(e->e.action()==ANGLING && e.shop().equals(pool.name())).count();
			page.button(10+pool.ordinal()*2,LILY_PAD,AQUA,pool.title+" · "+(pool.ready(Bukkit.getWorld("hub")) ? "水面正常" : "请检查"),()->FestivalSpots.run(p,"hub visit "+pool.name()),"有效垂钓 "+n+" 竿 · 点击前往");
		}
		page.button(19,r.enabled() ? LIME_DYE : GRAY_DYE,GOLD,r.enabled() ? "点击暂停活动" : "点击恢复活动",()->change(p,"enabled",!r.enabled()),"不能绕过灯市开放时间");
		page.button(20,PLAYER_HEAD,YELLOW,"玩家垂钓记录",()->prompt(p,"player","","玩家名，留空查全部"));
		page.button(21,NAME_TAG,AQUA,"锦鲤编号查询",()->prompt(p,"serial","","KOI-2027-000001 或数字"));
		page.button(22,GOLD_NUGGET,YELLOW,"放生流水",()->menu.history(p,0,true,e->e.action()==RELEASE));
		page.button(23,TROPICAL_FISH,LIGHT_PURPLE,"预览 TEST 样品",()->samples(p),"仅供预览，不产生物品与记录");
		page.button(24,BOOK,GREEN,"重载 koi.yml",()->change(p,null,null));
		page.button(25,FISHING_ROD,AQUA,"玩家视角",()->menu.home(p));
		field(page,28,"daily","每日放生额度",r.daily());
		field(page,29,"first","首条保底",r.first());
		field(page,30,"pity","连续保底",r.pity());
		field(page,31,"pond","每池基础款保底",r.pond());
		field(page,32,"weights","小鱼 福笺 莲瓣 基础 流光 龙锦 天命，合计一万",String.join(" ",r.weights().stream().map(Object::toString).toList()));
		field(page,33,"blessed-total","赐福概率 · 万分数",r.blessedTotal());
		field(page,38,"blessing-start","赐福开始 · 北京时间",KoiRules.time(r.start()));
		field(page,42,"blessing-end","赐福结束 · 北京时间",KoiRules.time(r.end()));
		page.show(()->FestivalSpots.run(p,"admin-menu"));
	}

	private void samples(Player p) {
		var page=new FestivalPage(p,game.tokens.settings,true,"TEST · 十种锦鲤预览");
		int i=0;
		for (var pond:KoiPond.values()) for(int g=3;g<=6;g++) {
			if (g>4 && pond!=KoiPond.JADE) continue;
			var e=game.order(p,SAMPLE,pond,0,new KoiLog.Catch(g,687,5260,g>=5).encode());
			page.put(11+i/5*18+i%5,KoiItems.item(e,true),null);
			i++;
		}
		page.show(()->home(p));
	}

	private void field(FestivalPage page,int slot,String key,String name,Object value) {
		page.button(slot,PAPER,YELLOW,name,()->prompt(page.owner,key,value.toString(),name),value.toString(),"点击修改 · 保存后立即生效");
	}

	private void change(Player p,String field,Object value) {
		try { game.reload(field,value); p.sendMessage("锦鲤配置已生效。"); }
		catch(Exception ex) { p.sendMessage("未更新，原配置保留。"+ex.getMessage()); }
		home(p);
	}

	private void prompt(Player p,String field,String value,String name) {
		p.closeInventory();
		Key key=Key.key("newyear","koi/"+UUID.randomUUID());
		var prompt=new Prompt(key,field);
		prompts.put(p.getUniqueId(),prompt);
		Bukkit.getScheduler().runTaskLater(plugin,()->prompts.remove(p.getUniqueId(),prompt),3600);
		p.showDialog(Dialog.create(b->b.empty().base(DialogBase.builder(Component.text("锦鲤管理"))
			.inputs(List.of(DialogInput.text("field",Component.text(name)).initial(value).maxLength(80).build()))
			.build()).type(DialogType.confirmation(ActionButton.builder(Component.text("确认",GREEN))
				.action(DialogAction.customClick(key,null)).build(),ActionButton.builder(Component.text("取消")).build()))));
	}

	@EventHandler public void quit(PlayerQuitEvent e) { prompts.remove(e.getPlayer().getUniqueId()); }

	@EventHandler public void answer(PlayerCustomClickEvent e) {
		if (!(e.getCommonConnection() instanceof PlayerGameConnection conn) || !e.getIdentifier().value().startsWith("koi/") || e.getDialogResponseView()==null) return;
		String input=e.getDialogResponseView().getText("field");
		Bukkit.getScheduler().runTask(plugin,()->{
			Player p=conn.getPlayer();
			var prompt=prompts.get(p.getUniqueId());
			if (!p.isOnline() || prompt==null || !prompt.key.equals(e.getIdentifier()) || !p.hasPermission("newyear.admin") || input==null) return;
			prompts.remove(p.getUniqueId());
			String raw=input.strip();
			try {
				switch(prompt.field) {
					case "player" -> menu.history(p,0,true,row->raw.isBlank() || row.name().equalsIgnoreCase(raw));
					case "serial" -> {
						long n=Long.parseLong(raw.toUpperCase(Locale.ROOT).replace("KOI-2027-",""));
						menu.history(p,0,true,row->row.action()==ANGLING ? row.number()==n && KoiLog.Catch.read(row).grade()>=3 : row.reference().equals(KoiItems.serial(n)));
					}
					case "weights" -> change(p,prompt.field,Arrays.stream(raw.split("[ ,，]+")).map(Integer::valueOf).toList());
					case "blessing-start","blessing-end" -> change(p,prompt.field,raw);
					default -> change(p,prompt.field,Integer.valueOf(raw));
				}
			} catch(NumberFormatException ex) { p.sendMessage("请检查数字输入。"); home(p); }
		});
	}
}
