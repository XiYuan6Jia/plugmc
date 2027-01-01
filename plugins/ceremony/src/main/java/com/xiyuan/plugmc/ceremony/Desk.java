package com.xiyuan.plugmc.ceremony;

import java.util.*;
import java.util.List;
import java.util.function.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import net.kyori.adventure.text.Component;
import static org.bukkit.Material.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static com.xiyuan.plugmc.ceremony.Ceremony.*;
import static com.xiyuan.plugmc.ceremony.Registry.*;

import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.meta.BookMeta;

final class Desk extends Panel {
	final Travel travel;
	final Honors awards;
	Desk(Ceremony app,Player p,Show s){
		super(app,p,s);travel=new Travel(this);awards=new Honors(this);
	}
	void guest(){
		var v=new Page("岁华城 · 年度荣誉盛典",false);
		v.b(4,NETHER_STAR,s.year+" · "+s.state,null,s.step().name);
		v.b(19,RED_CARPET,"前往会场",travel::join,"入队参观 · 可返回原位");
		v.b(20,PAPER,"参与匿名投票",travel::vote,s.poll.topic);
		v.b(21,GOLD_INGOT,"荣誉殿堂",awards::history);
		v.b(22,CHEST,Honors.pending(app,id(p))?"领取荣誉 · 有待领取奖品":"领取荣誉",()->Honors.claim(app,p));
		v.b(23,NAME_TAG,"佩戴永久称号",()->p.performCommand("newyear titles"));
		v.b(24,ENDER_PEARL,"返回出发地",()->Travel.back(app,p));
		v.b(25,LEATHER_BOOTS,"退出队伍",()->{s.team.remove(id(p));app.sound.endTeamMember(id(p),s);log("自愿离队");guest();});
		v.b(30,BOOK,"年度报告",()->p.performCommand("newyear report"));
		v.b(31,WRITTEN_BOOK,"年终特刊",()->p.performCommand("newyear special"));
		v.b(32,MAP,"服务器新闻",()->p.performCommand("news"));
		v.b(40,JUKEBOX,"个人音乐设置",()->p.performCommand("newyear music"));
		v.show(admin(p) ? this::home : () -> p.performCommand("server-menu:menu world"));
	}
	void home(){
		var v=new Page("活动与典礼管理");
		v.b(4,CLOCK,s.year+" · "+s.id+" · "+s.state,this::events,"主持 "+app.name(s.host),"点击新建、恢复或归档");
		var icons=List.of(BELL,WRITABLE_BOOK,REPEATER,GOLD_BLOCK,SPYGLASS,CHEST,JUKEBOX,FIREWORK_ROCKET,ENDER_PEARL,LEAD,MAP,PAPER,NETHER_STAR,ARMOR_STAND,COMPARATOR);
		for(int i=0;i<MENU.length;i++){
			int j=i;
			v.b(11+9*(i/5)+i%5,icons.get(i),MENU[i],()->go(j));
		}
		v.b(38,BOOK,"玩家入口",this::guest);
		if(app.getConfig().getBoolean("show-review-shortcuts",false))v.b(40,LANTERN,"年度荣誉盛典验收",()->review(0));
		v.b(42,REDSTONE_TORCH,test?"退出彩排，回到正式场":"场次与主持人",test?this::drill:this::events);
		v.show(()->p.performCommand("admin-menu"));
	}
	static final String[] MENU={"当前典礼控制台","主持手册","活动流程编辑","年度奖项管理","获奖名单预览","奖杯与纪念品管理","音乐控制台","舞台特效控制","集体传送管理","活动队伍管理","建筑巡游管理","投票管理","荣誉历史记录","典礼彩排","系统自检"};
	void go(int i){
		switch(i){
			case 0->controlPage();case 1->read(bookmark(),lastPage());case 2->contents(true);
			case 3,5->awards.all(false);case 4->awards.all(true);
			case 6->app.sound.menu(this);case 7->app.stage.menu(this);
			case 8,9->travel.team();case 10->travel.tour();case 11->travel.poll();
			case 12->awards.history();case 13->drill();case 14->status();
		}
	}
	void status(){
		var v=new Page("典礼自检");
		v.b(13,COMPARATOR,"状态与待办",null,app.check(),"巡游 "+s.stops.size()+" 站 · 参与 "+s.team.size()+" 人","已锁奖项 "+s.prizes.values().stream().filter(q->q.locked).count(),"快照 "+(s.snapshot>0?time(s.snapshot):"待生成"));
		v.b(21,CLOCK,"最近操作",null,app.db.audit.stream().filter(l->l.contains(" "+s.id+" ")).toList().reversed().stream().limit(8).toArray(String[]::new));
		v.b(23,MAP,"主城自检",()->p.performCommand("hub check"));
		v.show(this::home);
	}
	void drill(){
		confirm(test?"退出彩排":"进入个人彩排",test?"丢弃模拟流程。原始位置仍可返回。":"从当前稿件创建模拟场，不写正式奖项。传送和公开舞台仍可见。",()->{
			app.sound.stop();app.stage.reset();
			app.cues.leave(p.getUniqueId());
			if(test)app.drills.remove(p.getUniqueId());
			else{
				Show d=s.rehearsal();d.host=id(p);d.team.add(id(p));d.arrived.add(id(p));
				Honors.capture(app,d,true);d.poll.candidates.put("demo1","云台 · 示例甲");d.poll.candidates.put("demo2","水榭 · 示例乙");
				d.poll.ballots.put("demo2","demo1");d.poll.ended=true;
				app.drills.put(p.getUniqueId(),d);
			}
			p.performCommand("ceremony");
			success(test?"已退出彩排，回到正式场":"已进入个人彩排");
		},this::home);
	}
	void events(){
		var v=new Page("场次管理 · "+s.state);
		if(!s.closed())v.b(11,PLAYER_HEAD,"接任主持 · "+app.name(s.host),()->confirm("接任主持人","关键操作将交给 "+p.getName(),()->{if(!id(p).equals(s.host))app.cues.invalidate(s);s.host=id(p);log("接任主持");controlPage();success("已接任主持");},this::events));
		v.b(13,BOOK,"保存本场",()->{log("手动保存");home();},"每次操作同时自动保存，彩排仅在内存");
		if(!test&&!s.running()&&!s.poll.open){
			v.b(15,WRITABLE_BOOK,"创建活动",()->ask("输入新编号和年份，例如 friends_27 2027",raw->{
				var a=raw.split(" +");require(a.length==2&&!app.db.shows.containsKey(a[0]),"需新编号和年份");
				var next=app.create(a[0],Integer.parseInt(a[1]));next.host=id(p);
				app.db.shows.put(next.id,next);switchTo(next);
			}),"从配置模板创建，旧场次可恢复");
			v.b(20,CHEST,"恢复已保存活动",()->list("切换场次",new ArrayList<>(app.db.shows.keySet()),k->k+" · "+app.db.shows.get(k).state,k->switchTo(app.db.shows.get(k)),0,this::events));
		}
		if(s.state.equals("已结束"))v.b(24,ENDER_CHEST,"归档本场",()->confirm("归档","封存奖单，仍可补领",()->{s.state="已归档";log("归档");home();},this::events));
		v.b(31,CLOCK,"控制台",this::controlPage);v.show(this::home);
	}
	void switchTo(Show other){
		if(s!=other)app.cues.invalidate(s);
		app.sound.stop();app.stage.reset();app.db.current=other.id;
		app.log(other,p.getName(),"恢复场次");p.performCommand("ceremony");success("当前场次 · "+other.id);
	}
	void controlPage(){
		var v=new Page("现场 · "+s.state);
		v.b(4,CLOCK,(s.index+1)+" / "+s.steps.size()+" · "+s.step().name,this::events,"主持 "+app.name(s.host),"点击管理场次与接任主持");
		if(!s.closed()){
			String act=s.running()?"暂停":s.state.equals("暂停")?"继续":"开始";
			v.b(10,LIME_DYE,act+"典礼",()->confirm(act+"典礼","当前环节 "+s.step().name,()->{
				require(s.host.isBlank()||s.host.equals(id(p)),"请先接任主持");
				if(!s.running()&&s.snapshot==0)Honors.capture(app,s,test);
				s.host=id(p);s.state=s.running()?"暂停":"进行中";
				if(!s.running())app.sound.stop();
				else for(String k:s.team)if(app.stage.ready&&Travel.near(player(k),app.stage.hall(),18))Finale.present(app,s,k);
				log(act);controlPage();if(s.running())prompt();else success("典礼已暂停 · 配乐已停止");
			},this::controlPage));
			v.b(11,BOOK,"本节全文",this::readCurrent);
			v.b(12,PAPER,"私发提词",this::prompt);
			v.b(13,JUKEBOX,"音乐",()->go(6));v.b(14,FIREWORK_ROCKET,"舞台",()->go(7));
			v.b(15,GOLD_INGOT,"本节奖项",()->{if(s.step().award.isEmpty())awards.all(false);else awards.one(s.prizes.get(s.step().award));});
			v.b(16,COMPASS,"队伍与集合",travel::team);
			if(s.index>0)v.b(20,ARROW,"退回上一环节",()->advance(s.index-1));
			v.b(22,MAP,"跳到指定环节",()->contents(true));
			if(s.index+1<s.steps.size())v.b(24,SPECTRAL_ARROW,"推进到 "+s.steps.get(s.index+1).name,()->advance(s.index+1));
			v.b(29,SPYGLASS,"巡游",travel::tour);v.b(31,LECTERN,"投票",travel::poll);
			v.b(33,RED_CONCRETE,"结束典礼",()->confirm("结束本场","封存流程，未发奖项无法补发。已登记待领不受影响。",()->{
				require(id(p).equals(s.host),"仅主持可结束");
				require(s.prizes.values().stream().noneMatch(q->q.revealed&&!q.confirmed),"请先发放并确认已揭晓的奖项");
				if(s.poll.open)app.finishPoll(s);
				app.sound.stop();app.stage.reset();s.state="已结束";app.cues.invalidate(s);log("结束");events();success("本场已结束");
			},this::controlPage));
		}
		v.b(40,REDSTONE_BLOCK,"紧急停演 · 恢复日常音乐",()->{
			app.sound.stop();app.stage.reset();if(s.running())s.state="暂停";log("停演");controlPage();success("已停演 · 配乐已停止");
		});v.show(this::home);
	}
	void advance(int i){
		control();require(i>=0&&i<s.steps.size(),"已是最后一节");
		if(i==s.index){success("当前已是最新流程 · "+stepName());return;}
		int from=s.index;
		confirm("切换环节",s.step().name+" → "+s.steps.get(i).name,()->{
			control();
			require(s.index==from,"环节已变更，请核对最新提词");
			app.cues.invalidate(s);
			if(Finale.special(s,s.prizes.get(s.step().award)))app.sound.releaseShow(s);
			s.index=i;
			if(Finale.special(s,s.prizes.get(s.step().award)))app.sound.finishPhrase(s);
			boolean silent=s.step().music.equals("日常")||s.step().music.equals("让出音频");
			if(silent)app.sound.stop();
			log("切换到 "+s.step().name);
			p.sendMessage(Component.text("✓ 已切换至"+stepName()+(silent?" · 配乐已停止":""),GREEN));
			prompt();
		},this::controlPage);
	}
	String stepName(){return "第 "+(s.index+1)+" 环节「"+s.step().name+"」";}
	boolean hosting(){return admin(p)&&current()&&!s.closed()&&id(p).equals(s.host);}
	void openControl(){
		controlPage();
		success("已打开典礼控制台 · "+stepName());
	}
	void stale(){
		var message=Component.text("↻ 旧提示已失效，未执行 · "+(test?"彩排":"正式场")+" · "+stepName(),YELLOW);
		p.sendMessage(message.append(hosting()?link("最新提词","prompt"):link("当前控制台","control")));
		bar();
	}
	void prompt(){
		require(hosting(),"请先在当前场次接任主持");
		p.sendMessage(Component.text((test?"【彩排】":"")+"提词 · "+stepName()+"\n"+text(s.index),GOLD));
		bar();
	}
	void bar(){
		if(!hosting())return;
		String cmd="cue "+app.cues.key(p.getUniqueId(),s)+" ";
		Component line=Component.text((test?"彩排":"现场")+" "+(s.index+1)+" · "+s.step().name,GOLD)
			.append(link("全文",cmd+"read"));
		if(s.running()){
			line=line.append(link("配乐",cmd+"music"));
			var prize=s.prizes.get(s.step().award);
			if(prize!=null)line=line.append(prize.revealed?link("查看发放",cmd+"award"):link("揭晓",cmd+"show"));
			if(s.index+1<s.steps.size())line=line.append(link("推进",cmd+"next"));
		}
		p.sendMessage(line.append(link("控制台",cmd+"control")));
	}
	void cueAction(String action){
		require(hosting(),"主持已变更");
		switch(action){
			case "read"->readCurrent();
			case "control"->openControl();
			case "music"->{control();app.sound.suggest(this,s.step().music);}
			case "award","show"->{
				control();
				var q=s.prizes.get(s.step().award);
				require(q!=null,"本环节没有奖项");
				if(action.equals("show"))awards.reveal(q);
				else{
					require(q.revealed,"本节奖项尚未揭晓");
					awards.one(q);
					success("已打开发放记录 · "+q.title);
				}
			}
			case "next"->advance(s.index+1);
			default->stale();
		}
	}

	String text(int n){
		var t=s.steps.get(n);var q=s.prizes.get(t.award);
		Stop stop=s.station>=0&&s.station<s.stops.size()?s.stops.get(s.station):null;
		String line=t.body;
		String action=t.action;
		if(stop==null&&line.contains("{建筑}")){
			line="谁想带大家去看看自己的作品？咱们跟你走。到了地方，先请主人给我们讲讲。";
			action="跟随建造者，安全落地后点「活动队伍管理 → 队伍到我身边」。";
		}
		if(q!=null&&!Honors.record(q).isEmpty()){
			if(!line.contains("{数据}"))line+=" {数据}。";
			line=Honors.cutoff(q.recordedAt)+"。\n"+line;
			if(q.key.equals("speed")&&action.equals("服主确认比赛经历后再读"))action="读出主城跑酷用时和统计截止时间";
		}
		String body="【正文】"+line+"\n"+(q==null?"":"【颁奖词】"+q.words+"\n")+"【操作】"+action+"\n【音乐】"+t.music+
			"\n【互动】"+t.ask+"\n【备注】"+t.note+(stop!=null&&t.body.contains("{建筑}")?"\n【本站】"+stop.cue:"");
		return body.replace("{主持}",app.name(s.host)).replace("{时间}",time(System.currentTimeMillis())).replace("{活动时间}",t.time)
			.replace("{获奖人}",q==null?"待填写":names(q.winners)).replace("{数据}",q==null?"待填写":Honors.spoken(q))
			.replace("{建筑}",stop==null?"待填写":stop.name).replace("{建造者}",stop==null?"待填写":app.name(stop.builder))
			.replace("{介绍}",stop==null?"待填写":stop.intro);
	}
	NamespacedKey mark(){return new NamespacedKey(app,"chapter_"+s.id+(test?"_test":""));}
	int bookmark(){return Math.min(s.steps.size()-1,p.getPersistentDataContainer().getOrDefault(mark(),PersistentDataType.INTEGER,0));}
	static List<String> paginate(String text){
		var chunks=wrap(text,102);List<String> out=new ArrayList<>();
		for(int i=0;i<chunks.size();i+=11)out.add(String.join("\n",chunks.subList(i,Math.min(i+11,chunks.size()))));
		return out;
	}
	ItemStack copy(boolean writable){
		ItemStack book=new ItemStack(writable?WRITABLE_BOOK:WRITTEN_BOOK);
		BookMeta meta=(BookMeta)book.getItemMeta();
		meta.setTitle("司仪手册");meta.setAuthor(p.getName());
		meta.displayName(Component.text((test?"TEST · ":"")+"✦ "+s.year+" 司仪手册 · "+p.getName(),GOLD));
		meta.getPersistentDataContainer().set(BOOK_KEY,PersistentDataType.STRING,id(p));
		meta.lore(List.of(Component.text("右键读当前稿 · 潜行右键进现场控制台",AQUA)));
		List<Component> pages=new ArrayList<>();
		for(int i=0;i<s.steps.size();i++){
			var t=s.steps.get(i);
			for(var part:paginate(text(i)))if(pages.size()<100)pages.add(Component.text((i+1)+" "+t.name+"\n"+part));
		}
		meta.pages(pages);book.setItemMeta(meta);return book;
	}
	int lastPage(){
		return p.getPersistentDataContainer().getOrDefault(new NamespacedKey(app,mark().getKey()+"_page"),PersistentDataType.INTEGER,0);
	}
	void readCurrent(){read(s.index,0,true);}
	void read(int n,int page){read(n,page,false);}
	void read(int n,int page,boolean live){
		var t=s.steps.get(n);var parts=paginate(text(n));
		int ix=Math.min(page,parts.size()-1);
		if(!live){
			p.getPersistentDataContainer().set(mark(),PersistentDataType.INTEGER,n);
			p.getPersistentDataContainer().set(new NamespacedKey(app,mark().getKey()+"_page"),PersistentDataType.INTEGER,ix);
		}
		var v=new Page((live?"当前稿 · ":"翻阅 · ")+(n+1)+" · "+t.name);
		v.b(4,CLOCK,"流程 · "+stepName(),this::readCurrent,"点击读当前稿 · 翻阅不推进流程");
		v.b(6,PAPER,"阅读书签 · 第 "+(bookmark()+1)+" 章",()->read(bookmark(),lastPage()),
			s.steps.get(bookmark()).name,"点击续读 · 与典礼进度分开保存");
		v.b(13,BOOK,"第 "+(ix+1)+" / "+parts.size()+" 页 · 点击聊天阅读",()->{
			p.sendMessage(text(n));p.sendMessage(link("继续阅读",live?"book":"bookmark"));bar();
		},parts.get(ix));
		if(ix>0)v.b(11,FEATHER,"上一页",()->read(n,ix-1,live));
		if(ix+1<parts.size())v.b(15,FEATHER,"下一页",()->read(n,ix+1,live));
		if(n>0)v.b(19,ARROW,"上一节",()->read(n-1,0));
		if(n+1<s.steps.size())v.b(25,SPECTRAL_ARROW,"下一节",()->read(n+1,0));
		v.b(21,MAP,"目录",()->contents(false));
		v.b(22,WRITTEN_BOOK,"书页预览",()->p.openBook(copy(false)));
		v.b(23,WRITABLE_BOOK,"领取或刷新实体手册",()->{
			require(app.eligible(p)==null,"请先回到正常角色");
			var inv=p.getInventory();int slot=inv.firstEmpty();
			for(int i=0;i<36;i++){
				var it=inv.getItem(i);
				if(it!=null&&id(p).equals(it.getPersistentDataContainer().get(BOOK_KEY,PersistentDataType.STRING))){slot=i;break;}
			}
			require(slot>=0,"背包已满");inv.setItem(slot,copy(true));p.sendMessage("右键读当前环节，潜行右键进现场控制台。");
		});
		v.b(31,INK_SAC,"修改本章",()->edit(n));v.b(40,BELL,"现场控制台",this::openControl);v.show(this::home);
		if(ix==0)success("已打开第 "+(n+1)+" 章《"+t.name+"》 · "+(live?"当前稿":"仅翻阅，流程仍在"+stepName()));
		else bar();
	}
	void contents(boolean edit){
		List<String> ix=new ArrayList<>();for(int i=0;i<s.steps.size();i++)ix.add(""+i);
		list(edit?"流程编辑 · 点击章节":"主持手册 · 目录",ix,k->{var t=s.steps.get(Integer.parseInt(k));return t.time+" "+t.name;},k->{
			int i=Integer.parseInt(k);if(edit)edit(i);else read(i,0);
		},0,this::home);
	}
	void edit(int n){
		var t=s.steps.get(n);var v=new Page("编辑 · "+t.name);
		v.b(4,BOOK,"预览本章",()->read(n,0));
		String[] labels={"正文","操作","音乐","互动","备注","时间","标题"};
		String[] fields={t.body,t.action,t.music,t.ask,t.note,t.time,t.name};
		for(int i=0;i<fields.length;i++){
			int field=i;
			v.b(10+i,PAPER,labels[i],()->{editable();ask("填写"+labels[field]+"，支持 {获奖人} {数据} {建筑} {时间}",raw->{
				require(field<5||raw.length()<=16,"标题和时间限 16 字");
				var draft=JSON.fromJson(JSON.toJson(t),Step.class);
				switch(field){
					case 0->draft.body=raw;case 1->draft.action=raw;case 2->draft.music=raw;case 3->draft.ask=raw;
					case 4->draft.note=raw;case 5->draft.time=raw;case 6->draft.name=raw;
				}
				confirm("保存"+labels[field],raw,()->{
					var history=t.previous;t.previous=new ArrayList<>();history.add(JSON.toJson(t));draft.previous=history;
					s.steps.set(n,draft);log("改稿 "+draft.name);read(n,0);
				},()->edit(n));
			});},fields[i]);
		}
		if(!t.previous.isEmpty())v.b(20,CLOCK,"恢复上一稿",()->{
			editable();var old=JSON.fromJson(t.previous.getLast(),Step.class);
			confirm("恢复上一稿",old.body,()->{t.previous.removeLast();old.previous=t.previous;old.award=t.award;s.steps.set(n,old);log("恢复稿件");edit(n);},()->edit(n));
		});
		v.b(22,ENDER_PEARL,"正式跳转此环节",()->advance(n));
		if(!s.running()&&!s.closed()){
			v.b(24,GOLD_INGOT,"关联本节奖项",()->{
				List<String> keys=new ArrayList<>(s.prizes.keySet());keys.add("");
				list("关联奖项",keys,k->k.isEmpty()?"不颁奖":s.prizes.get(k).title,k->{
					require(t.award.isEmpty()||!s.prizes.get(t.award).revealed,"已揭晓环节不可解绑");
					if(n==s.index&&!t.award.equals(k))app.cues.invalidate(s);t.award=k;log("调整环节奖项");edit(n);
				},0,()->edit(n));
			});
			if(n>0)v.b(29,ARROW,"提前一节",()->{if(n==s.index||n-1==s.index)app.cues.invalidate(s);Collections.swap(s.steps,n,n-1);log("调整顺序");edit(n-1);});
			v.b(31,WRITABLE_BOOK,"在后面加一节",()->ask("新章节标题",name->{
				require(name.length()<=16,"标题过长");
				var added=new Step();added.name=name;added.time=t.time;added.body="待填写";added.award=added.music=added.ask=added.action="";
				if(n<s.index)app.cues.invalidate(s);s.steps.add(n+1,added);log("加节");edit(n+1);
			}));
			if(s.steps.size()>1)v.b(33,SHEARS,"移除本节",()->confirm("移除章节",t.name,()->{require(t.award.isBlank()||!s.prizes.get(t.award).locked,"该奖已锁定");if(n<=s.index)app.cues.invalidate(s);s.steps.remove(n);s.index=Math.min(s.index,s.steps.size()-1);log("移除 "+t.name);contents(true);},()->edit(n)));
		}
		v.show(()->contents(true));
	}
	void review(int filter){
		var marks=app.db.reviews.computeIfAbsent(id(p),k->new HashMap<>());
		var v=new Page("年度荣誉盛典验收");
		int next=-1,passed=0;
		for(int i=0;i<MENU.length;i++){
			String label=MENU[i],state=marks.getOrDefault(label,"待验");
			if(state.equals("通过"))passed++;else if(next<0)next=i;
			if(filter==1&&!state.equals("待修")||filter==2&&!state.equals("待验"))continue;
			int j=i;
			v.b(11+i%5+i/5*9,state.equals("通过")?LIME_DYE:state.equals("待修")?RED_DYE:PAPER,label+" · "+state,()->reviewOne(j,filter));
		}
		int resume=next;
		v.b(38,BOOK,"全部 · 通过 "+passed+"/"+MENU.length,()->review(0));
		v.b(39,ANVIL,"仅待修",()->review(1));v.b(41,CLOCK,"仅待验",()->review(2));
		if(resume>=0)v.b(42,FEATHER,"继续验收",()->reviewOne(resume,0));v.show(this::home);
	}
	void reviewOne(int i,int filter){
		String[] tests={"开始、暂停、继续并重登核对进度","领书，翻章，潜行打开，核对提词","改稿预览、保存再恢复","彩排锁定并揭晓，拒绝重复发放","核对六项指标与并列名单","检查编号、称号和满包待领","个人试听、静音、压低和恢复","登台、揭晓、金雨、双侧礼花","核对人数、安全落点与返回","确认非队员不随队","保存建筑并带队往返","修改票、弃权、平票与结束","确认彩排不进入正式档案","使用模拟名单与 TEST 预览","检查主城、快照和操作记录"};
		var v=new Page("验收 · "+MENU[i]);
		v.b(13,SPYGLASS,"进入体验",()->go(i),tests[i],"先进入彩排再体验，验收页不自动授奖");
		for(String mark:List.of("通过","待修","待验")){
			boolean pass=mark.equals("通过");
			v.b(pass?20:mark.equals("待修")?24:22,pass?LIME_DYE:mark.equals("待修")?RED_DYE:PAPER,mark,()->{
				app.db.reviews.get(id(p)).put(MENU[i],mark);app.save();
				if(pass&&i+1<MENU.length)reviewOne(i+1,filter);else review(filter);
			});
		}
		v.show(()->review(filter));
	}
}
