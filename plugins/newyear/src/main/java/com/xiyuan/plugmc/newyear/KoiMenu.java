package com.xiyuan.plugmc.newyear;

import com.xiyuan.plugmc.hub.KoiPond;
import org.bukkit.*;
import org.bukkit.entity.Player;
import java.util.*;
import java.util.function.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.Action.*;
import static com.xiyuan.plugmc.newyear.KoiItems.*;
import static com.xiyuan.plugmc.newyear.FestivalSpots.run;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

final class KoiMenu {
	final KoiFestival game;
	final FestivalTokens tokens;
	final KoiAdmin admin;
	KoiMenu(KoiFestival game,NewYearPlugin plugin) {
		this.game=game;
		tokens=game.tokens;
		admin=new KoiAdmin(this,plugin);
	}
	FestivalPage page(Player p,String label) { return new FestivalPage(p,tokens.settings,false,label); }

	void open(Player p,String action) {
		switch (action) {
			case "book" -> album(p);
			case "rank" -> rank(p,0,0);
			case "release" -> release(p);
			case "history" -> history(p,0,false,e->e.player().equals(p.getUniqueId()));
			case "help" -> help(p);
			case "admin" -> { if (p.hasPermission("newyear.admin")) admin.home(p); else p.sendMessage("需要活动管理权限。"); }
			default -> home(p);
		}
	}

	private String quota(Player p) {
		return "今日放生 "+game.stats(p).paid(FestivalClock.now())+" / "+game.rules.daily()+" 枚 · 四池共享";
	}
	void home(Player p) {
		var pond=game.near(p);
		var page=page(p,"锦鲤迎春 · "+(pond==null ? "四池游记" : pond.title));
		var stats=game.stats(p);
		page.button(4,LANTERN,GOLD,"一竿钓起旧岁月，满池锦鲤迎新春",null,stats.summary(),quota(p),
			game.open() ? "手持迎春钓竿右键抛竿，听见水声再收" : "垂钓与放生已关闭，图鉴和纪念品保留");
		if (game.open()) {
			page.button(10,FISHING_ROD,GOLD,pond==null ? "先去迎春池领竿" : "免费领取或补领迎春钓竿",() -> {
				if (pond==null) run(p,"hub visit spring");
				else { p.closeInventory(); game.issue(p); }
			},"本人专用 · 免饵 · 不损耐久","补领会使旧竿失效，间隔至少一分钟");
			page.button(14,LILY_PAD,GREEN,"放生祈福",() -> release(p),quota(p),"以背包内的锦鲤换通宝");
		}
		page.button(12,WRITABLE_BOOK,AQUA,"锦鲤图鉴 · "+stats.found.size()+"/10",() -> album(p),"按亲手钓获解锁，赠送后仍保留");
		page.button(16,BOOK,YELLOW,"我的垂钓记录",() -> open(p,"history"),stats.summary(),"连续未中 "+stats.misses+" 竿");
		page.button(20,GOLDEN_HELMET,GOLD,"五项排行榜",() -> rank(p,0,0),"体长、重量、钓获、图鉴、放生");
		page.button(22,MAP,AQUA,"玩法与概率",() -> help(p),"四池基础锦鲤可解锁「四季有福」");
		page.button(24,BARREL,YELLOW,"活动商店",() -> run(p,"newyear shop"),"背包持有 "+tokens.balance(p)+" 枚通宝");
		for (var lake:KoiPond.values()) {
			boolean got=stats.found.contains(lake.name()+"3");
			page.button(37+lake.ordinal()*2,List.of(CHERRY_SAPLING,GOLD_INGOT,AMETHYST_SHARD,EMERALD).get(lake.ordinal()),GOLD,
				"前往"+lake.direction+" · "+lake.title,() -> run(p,"hub visit "+lake.name()),lake.fish+"锦鲤 · "+lake.wish,
				"池心 "+lake.x+"，"+lake.z+" · 桥头牌匾右键打开",got ? "已钓获基础款" : "本池保底 "+stats.visits.getOrDefault(lake.name(),0)+"/"+game.rules.pond());
		}
		page.show(() -> run(p,"newyear shop"));
	}

	private void help(Player p) {
		var page=page(p,"锦鲤迎春 · 垂钓手册");
		var r=game.rules;
		page.button(4,FISHING_ROD,GOLD,"在桥外或岸边抛向水面",null,"站在桥边，平视略向下，主手右键","等待约 5～12 秒","听到水声后两秒内再右键","空竿、换手、离开、提前收竿不计次数");
		var types=List.of(COD,PAPER,PINK_PETALS,TROPICAL_FISH,GLOW_INK_SAC,DRAGON_HEAD,NETHER_STAR);
		for(int i=0;i<7;i++) page.button(10+i,types.get(i),AQUA,List.of("小鱼","福笺","岁华莲瓣","本池锦鲤","本池流光","岁华龙锦","天命锦鲤").get(i),null,
			QUALITY.get(i)+" · 基础概率 "+r.weights().get(i)/100.0+"%",i<3 ? List.of("自动游回池中","显示一句新年祝福","可叠放收藏").get(i) : "放生 "+VALUE.get(i)+" 枚通宝");
		page.button(29,GOLD_NUGGET,YELLOW,"保底与放生",null,"首条最多 "+r.first()+" 竿，以后最多 "+r.pity()+" 竿",
			"每池 "+r.pond()+" 竿内必出基础款",quota(p),"背包不足或额度不足不扣鱼");
		page.button(31,CLOCK,GOLD,"锦鲤赐福 · 北京时间",null,KoiRules.time(r.start())+" 至 "+KoiRules.time(r.end()),
			"综合概率 "+r.total()/100.0+"% → "+r.blessedTotal()/100.0+"%","赐福期间的鱼有永久题记");
		page.button(33,ENDER_CHEST,GREEN,"收藏与赠送",null,"可把锦鲤交给朋友，原垂钓者不变","由持有人放生，按持有人计算额度","休市后永久保留，停止兑换");
		page.show(() -> home(p));
	}

	private void album(Player p) {
		var stats=game.stats(p);
		var page=page(p,"岁华锦鲤图鉴 · "+stats.found.size()+" / 10");
		for (var pond:KoiPond.values()) for (int grade=3;grade<=4;grade++)
			entry(page,stats,11+pond.ordinal()*2+9*(grade-3),pond,grade);
		entry(page,stats,30,KoiPond.SPRING,5);
		entry(page,stats,32,KoiPond.SPRING,6);
		page.button(39,BOOK,AQUA,"垂钓记录",()->open(p,"history"),stats.summary());
		page.button(41,NAME_TAG,GOLD,"永久称号收藏",()->run(p,"newyear titles"),"四季有福 · 基础款 "+stats.bases()+"/4");
		page.show(() -> home(p));
	}

	private void entry(FestivalPage page,KoiLog stats,int slot,KoiPond pond,int grade) {
		boolean found=stats.found.contains(KoiLog.key(pond.name(),grade));
		page.button(slot,found ? grade==6 ? NETHER_STAR : grade==5 ? DRAGON_HEAD : grade==4 ? GLOW_INK_SAC : TROPICAL_FISH : GRAY_DYE,
			found ? GOLD : GRAY, (grade>=5 ? "四池" : pond.title)+" · "+(found ? title(pond,grade) : "？？？"),null,
			QUALITY.get(grade)+" · "+(found ? "亲手钓获" : "尚未发现"));
	}

	void release(Player p) {
		var pond=game.near(p);
		if (!game.ready(p,pond)) { p.sendMessage("请在活动开放时到池边放生。"); home(p); return; }
		var page=page(p,"放生祈福 · "+pond.title);
		int pos=0;
		for (int i=0;i<=40;i++) {
			final int slot=i;
			Entry e=game.verified(p.getInventory().getItem(i));
			if (e!=null) page.put(pos++,item(e,false),()->confirm(p,e,slot,pond,false));
		}
		page.button(49,LILY_PAD,GREEN,pos==0 ? "背包中暂无可放生的锦鲤" : "选择一条锦鲤",null,quota(p),"史诗及以上需再次确认");
		page.show(()->home(p));
	}

	private void confirm(Player p,Entry e,int slot,KoiPond pond,boolean twice) {
		int g=KoiLog.Catch.read(e).grade();
		var page=page(p,twice ? "珍稀藏品 · 再次确认" : "是否放归"+pond.title+"？");
		page.put(13,item(e,false),null);
		page.button(twice ? 31 : 20,twice ? RED_CONCRETE : LIME_CONCRETE,twice ? RED : GREEN,twice ? "确认永久放生" : "确认放生",()->{
			if (g>=4 && !twice) { confirm(p,e,slot,pond,true); return; }
			p.closeInventory();
			game.release(p,e,slot,pond);
		},"获得 "+VALUE.get(g)+" 枚通宝",quota(p),"放生不可撤销，图鉴保留");
		page.button(24,CHEST,YELLOW,"保留收藏",()->release(p));
		page.show(()->release(p));
	}

	void history(Player p,int index,boolean manage,Predicate<Entry> filter) {
		var list=tokens.journal.all().stream().filter(e->e.action()==ANGLING || e.action()==RELEASE).filter(filter)
			.sorted(Comparator.comparingLong(Entry::number).reversed()).toList();
		var page=new FestivalPage(p,tokens.settings,manage,"垂钓与放生 · "+list.size()+" 笔");
		for(int i=index;i<Math.min(index+36,list.size());i++) {
			Entry e=list.get(i);
			var pond=KoiPond.valueOf(e.shop());
			if (e.action()==RELEASE) page.button(i-index,LILY_PAD,GREEN,"放生 "+e.reference(),null,e.name()+" · "+pond.title,
				FestivalSettings.time(e.time()),"通宝 +"+e.amount()+" · 单号 #"+e.number());
			else {
				var c=KoiLog.Catch.read(e);
				if (c.grade()>=3) {
					var fish=item(e,false);
					var lore=new ArrayList<>(fish.lore());
					lore.add(EventCurrency.text(tokens.journal.reserved(serial(e.number())) ? "已放生或待核对" : "尚未放生",YELLOW));
					fish.lore(lore);
					page.put(i-index,fish,null);
				} else page.button(i-index,c.grade()==0 ? COD : c.grade()==1 ? PAPER : PINK_PETALS,AQUA,title(pond,c.grade()),null,
					e.name()+" · "+pond.title,FestivalSettings.time(e.time()));
			}
		}
		if (list.isEmpty()) page.button(22,BOOK,GRAY,"暂无记录",null);
		if (index>0) page.button(47,ARROW,YELLOW,"上一页",()->history(p,index-36,manage,filter));
		if (index+36<list.size()) page.button(51,ARROW,YELLOW,"下一页",()->history(p,index+36,manage,filter));
		page.show(()->{ if (manage) admin.home(p); else if (!com.xiyuan.plugmc.ui.MenuOrigin.back(p, "fishing")) home(p); });
	}

	private void rank(Player p,int type,int offset) {
		var names=List.of("体长","重量","钓获","图鉴","放生");
		var icons=List.of(BAMBOO,ANVIL,FISHING_ROD,BOOK,LILY_PAD);
		List<ToIntFunction<KoiLog>> metrics=List.of(s->s.longest,s->s.heaviest,s->s.koi,s->s.found.size(),s->s.releases);
		Map<UUID,KoiLog> data=new LinkedHashMap<>();
		for (Entry e:tokens.journal.all()) if (e.action()==ANGLING || e.action()==RELEASE)
			data.computeIfAbsent(e.player(),k->new KoiLog()).add(e);
		var score=metrics.get(type);
		var list=data.values().stream().filter(s->score.applyAsInt(s)>0).sorted(Comparator.comparingInt(score).reversed()).toList();
		var page=page(p,"岁华锦鲤 · "+names.get(type)+"榜");
		for(int i=0;i<5;i++) {
			final int n=i;
			page.button(2+i,icons.get(i),i==type ? GOLD : AQUA,names.get(i)+"榜",()->rank(p,n,0));
		}
		if (list.isEmpty()) page.button(22,PAPER,GRAY,"虚位以待",null);
		for (int i=offset;i<Math.min(offset+27,list.size());i++) {
			var s=list.get(i);
			int value=score.applyAsInt(s);
			page.button(9+i-offset,i==0 ? GOLDEN_HELMET : PLAYER_HEAD,YELLOW,"第 "+(i+1)+" 名 · "+s.name,null,
				type==0 ? value/10.0+" cm" : type==1 ? value/1000.0+" kg" : type==3 ? value+" / 10" : value+" 条",s.summary());
		}
		if (offset>0) page.button(47,ARROW,YELLOW,"上一页",()->rank(p,type,offset-27));
		if (offset+27<list.size()) page.button(51,ARROW,YELLOW,"下一页",()->rank(p,type,offset+27));
		page.show(()->home(p));
	}
}
