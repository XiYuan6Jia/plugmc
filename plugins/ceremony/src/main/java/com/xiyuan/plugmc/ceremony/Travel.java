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

import org.bukkit.block.Block;
import org.bukkit.event.player.PlayerTeleportEvent;

final class Travel extends Panel {
	Travel(Panel d){super(d);}
	static final Set<Material> BAD=Set.of(MAGMA_BLOCK,CACTUS,LAVA,WATER,POWDER_SNOW,FIRE,SOUL_FIRE,SWEET_BERRY_BUSH,CAMPFIRE,SOUL_CAMPFIRE,WITHER_ROSE,END_PORTAL,NETHER_PORTAL,END_GATEWAY,POINTED_DRIPSTONE);
	static boolean normal(World w){
		return w!=null&&!w.getName().startsWith("arcade_")&&!w.getName().startsWith("cloudmachine_");
	}
	static boolean safe(Location at){
		World w=at.getWorld();
		if(!normal(w)||!w.getWorldBorder().isInside(at)||at.getY()<=w.getMinHeight()||at.getY()+2>=w.getMaxHeight())return false;
		Block feet=at.getBlock(),floor=feet.getRelative(0,-1,0),head=feet.getRelative(0,1,0);
		return floor.getType().isSolid()&&!BAD.contains(floor.getType())&&!BAD.contains(feet.getType())&&!BAD.contains(head.getType())
			&&feet.isPassable()&&head.isPassable()&&!feet.isLiquid()&&!head.isLiquid()
			&&floor.getBoundingBox().getMaxY()<=feet.getY()&&floor.getBoundingBox().getMaxY()>=feet.getY()-.5;
	}
	static Location landing(Location target,Set<Block> used,boolean arc,int n,int total){
		require(normal(target.getWorld()),"不能进入隔离世界");
		double theta=Math.toRadians(target.getYaw()+(total==1?0:-75+150d*n/(total-1)));
		var center=target.clone();
		if(arc){
			center.add(-3*Math.sin(theta),0,3*Math.cos(theta));center.setYaw(target.getYaw()+180);
		}
		for(int r=0;r<=5;r++)for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++){
			if(Math.max(Math.abs(x),Math.abs(z))!=r)continue;
			for(int y:new int[]{0,1,-1,2,-2}){
				var l=center.clone().add(x,y,z).toBlockLocation().add(.5,0,.5);
				l.setYaw(center.getYaw());l.setPitch(0);
				if(!used.contains(l.getBlock())&&safe(l)&&l.getNearbyPlayers(.85).isEmpty()){
					used.add(l.getBlock());return l;
				}
			}
		}
		throw new IllegalStateException("附近没有安全空位");
	}
	static void move(Ceremony a,Player who,Location dest,boolean remember){
		String reason=a.eligible(who);require(reason==null,reason);
		require(normal(dest.getWorld())&&safe(dest),"目标不安全或属于隔离世界");
		String k=id(who);
		boolean added=remember&&a.db.returns.putIfAbsent(k,new Spot(who.getLocation()))==null;
		if(added)a.save();
		boolean ok=who.teleport(dest,PlayerTeleportEvent.TeleportCause.PLUGIN);
		if(!ok&&added){a.db.returns.remove(k);a.save();}
		require(ok,"被传送保护拒绝");
		who.setFallDistance(0);
		if(remember)who.sendMessage(link("返回出发地","return"));
	}
	static void back(Ceremony a,Player who){
		var spot=a.db.returns.get(id(who));require(spot!=null,"没有待返回位置");
		var dest=spot.at();
		if(!safe(dest))dest=landing(dest,new HashSet<>(),false,0,1);
		move(a,who,dest,false);a.db.returns.remove(id(who));a.save();
	}
	static boolean near(Player who,Spot where,double distance){
		return who!=null&&who.getWorld().getName().equals(where.world())&&who.getLocation().distanceSquared(where.at())<=distance*distance;
	}
	void join(){
		editable();require(!test||admin(p),"彩排仅供管理");
		Spot hall=app.stage.hall();
		String reason=app.eligible(p);require(reason==null,reason);
		if(!near(p,hall,10))move(app,p,landing(hall.at(),new HashSet<>(),false,0,1),true);
		s.team.add(id(p));
		if(s.running()&&near(p,hall,18))Finale.present(app,s,id(p));
		log("入场");desk().guest();
	}
	void invite(Collection<String> ids,Spot where,String title){
		editable();
		for(String key:ids){
			Player who=player(key);if(who==null)continue;
			String token=token();
			app.invites.put(token,new Ceremony.Invitation(s,where,key,System.currentTimeMillis()+120000));
			who.sendMessage(Component.text((test?"【彩排】":"")+p.getName()+" 邀请你"+title+"，两分钟内有效",GOLD).append(link("接受并入队","accept "+token)));
		}
		log("邀请 "+title+" "+ids.size()+" 人");p.sendMessage("已发出邀请");
	}
	static void accept(Ceremony a,Player who,String key){
		var i=a.invites.get(key);
		require(i!=null&&i.guest().equals(id(who))&&System.currentTimeMillis()<i.expires()&&!i.show().closed()
			&&(i.show()==a.db.live()||i.show()==a.db.gathering||a.drills.containsValue(i.show())),"邀请已过期");
		var target=landing(i.spot().at(),new HashSet<>(),false,0,1);
		move(a,who,target,true);a.invites.remove(key);
		i.show().team.add(id(who));if(a.stage.ready&&i.show().running()&&near(who,a.stage.hall(),18))Finale.present(a,i.show(),id(who));
		a.log(i.show(),who.getName(),"接受邀请");
	}
	List<String> online(){return Bukkit.getOnlinePlayers().stream().map(Ceremony::id).toList();}
	Set<String> chosen(){return app.selected.computeIfAbsent(p.getUniqueId(),k->new LinkedHashSet<>());}
	void team(){
		var v=new Page((s==app.db.gathering?"常驻队伍 · ":"典礼队伍 · ")+s.team.size()+" 人");
		v.b(4,LEAD,"当前队伍",null,names(s.team),"已到场 "+names(s.arrived));
		var here=new Spot(p.getLocation());
		v.b(10,BELL,"全服邀请到我这里",()->confirm("发送集合邀请",describe(here),()->invite(online(),here,"集合"),this::team));
		v.b(11,ENDER_PEARL,"全员到我身边",()->group(online().stream().filter(x->!x.equals(id(p))).toList(),here,-1,this::team));
		v.b(12,PAPER,"勾选在线玩家 · "+chosen().size(),()->list("勾选玩家 · 返回后操作",online(),k->(chosen().contains(k)?"✔ ":"○ ")+app.name(k),this::toggle,0,this::team),names(chosen()));
		v.b(13,COMPASS,"选中玩家到我身边",()->group(chosen(),here,-1,this::team));
		v.b(14,LEATHER_HELMET,"将选中玩家加入队伍",()->{editable();s.team.addAll(chosen());chosen().clear();log("添加队员");team();});
		v.b(15,SHEARS,"移除队员",()->list("移除队员",List.copyOf(s.team),app::name,k->{s.team.remove(k);app.sound.endTeamMember(k,s);log("移除 "+app.name(k));team();},0,this::team));
		v.b(16,TRIPWIRE_HOOK,"加入自己",()->{editable();s.team.add(id(p));log("加入队伍");team();});
		v.b(20,RED_CARPET,"队伍回会场",()->group(s.team,app.stage.hall(),-1,this::team));
		v.b(21,RECOVERY_COMPASS,"各自回原位",()->group(s.team,null,-1,this::team));
		v.b(22,MAP,"建筑巡游与指定地点",this::tour);
		v.b(23,GOAT_HORN,"只补传掉队者",this::catchUp);
		v.b(24,ARMOR_STAND,s.arc?"阵形 · 面向中心半圆":"阵形 · 统一朝向",()->{s.arc=!s.arc;log("切换阵形");team();});
		if(s==app.db.gathering)v.b(30,PAPER,"常驻投票",this::poll);
		else v.b(30,LANTERN,"登记会场附近队员",()->{
			editable();require(s.running()||test,"正式开始后再登记到场人员");
			for(String k:s.team)if(near(player(k),app.stage.hall(),18))Finale.present(app,s,k);
			log("核对到场");team();
		});
		v.b(32,BOOK,"返回自己的出发点",()->back(app,p));
		v.b(38,FEATHER,"队伍到我身边",()->group(s.team.stream().filter(k->!k.equals(id(p))).toList(),here,-1,this::team));
		v.b(40,ENDER_EYE,"勾选者 · 送回出发地",()->group(chosen(),null,-1,this::team));
		v.b(42,RED_DYE,"解散临时队伍",()->confirm("解散队伍","保留到场记录和返回位置",()->{s.team.forEach(k->app.sound.endTeamMember(k,s));s.team.clear();log("解散");team();},this::team));
		v.show(this::home);
	}
	void toggle(String key){
		if(!chosen().add(key))chosen().remove(key);
		list("勾选玩家 · 返回后操作",online(),k->(chosen().contains(k)?"✔ ":"○ ")+app.name(k),this::toggle,0,this::team);
	}
	void catchUp(){
		var to=s.destination;require(to!=null,"尚未设置集合点");
		group(s.team.stream().filter(k->!near(player(k),to,10)).toList(),to,s.station,this::tour);
	}
	static String describe(Spot a){return a==null?"各自的出发地":a.world()+" ("+Math.floor(a.x())+", "+Math.floor(a.y())+", "+Math.floor(a.z())+")";}
	void group(Collection<String> src,Spot target,int station,Runnable back){
		var ids=List.copyOf(src);List<String> ok=new ArrayList<>(),bad=new ArrayList<>();
		for(String k:ids){
			String why=app.eligible(player(k));
			if(target==null&&!app.db.returns.containsKey(k))why="无返程点";
			if(test&&!k.equals(id(p))&&!s.team.contains(k))why="不在彩排队伍";
			if(why!=null)bad.add(app.name(k)+" · "+why);else ok.add(k);
		}
		if(target!=null)require(normal(target.at().getWorld()),"禁止前往隔离维度");
		if(ok.isEmpty()){p.sendMessage("没有符合条件的队员 "+String.join("，",bad));back.run();return;}
		confirm("传送 "+ok.size()+" 人",describe(target)+"\n"+names(ok)+"\n"+String.join("\n",bad),()->{
			var used=new HashSet<Block>();int count=0;
			for(String k:ok){
				Player q=player(k);
				try{
					String reason=app.eligible(q);require(reason==null,reason);
					if(target==null)back(app,q);
					else{
						boolean arc=s.arc&&(!app.stage.ready||!target.equals(app.stage.hall()));
						move(app,q,landing(target.at(),used,arc,count,ok.size()),true);
						if(app.stage.ready&&s.running()&&s.team.contains(k)&&near(q,app.stage.hall(),18))Finale.present(app,s,k);
					}
					count++;
				}catch(RuntimeException ex){bad.add(app.name(k)+" · "+ex.getMessage());}
			}
			if(count>0&&target!=null){s.destination=target;s.station=station;}
			String report="传送 "+count+" 人 → "+describe(target)+" "+String.join("，",bad);
			log(report);p.sendMessage(report);back.run();
		},back);
	}

	void tour(){
		var v=new Page("巡游 · "+s.stops.size()+" 站");
		if(s.station>=0){
			var stop=s.stops.get(s.station);
			v.b(4,BOOK,stop.name,()->stop(stop),stop.intro,stop.cue);
		}
		v.b(11,LODESTONE,"保存脚下的建筑",()->{
			editable();var loc=p.getLocation();
			require(p.getWorld()==Bukkit.getWorlds().getFirst()&&safe(loc),"请在主世界安全平地登记");
			ask("输入建筑名称",n->{var station=new Stop();station.name=n;station.where=new Spot(loc);s.stops.add(station);log("登记 "+n);stop(station);});
		});
		v.b(13,MAP,"地点与顺序",()->list("选择巡游站点",s.stops.stream().map(a->""+s.stops.indexOf(a)).toList(),
			k->(Integer.parseInt(k)+1)+" · "+s.stops.get(Integer.parseInt(k)).name,k->stop(s.stops.get(Integer.parseInt(k))),0,this::tour));
		v.b(15,LEAD,"管理队伍",this::team);
		if(s.station>0)v.b(20,ARROW,"上一站",()->visit(s.station-1));
		if(s.station+1<s.stops.size())v.b(24,SPECTRAL_ARROW,"下一站",()->visit(s.station+1));
		v.b(22,RED_CARPET,"回到会场",()->group(s.team,app.stage.hall(),-1,this::tour));
		v.b(30,BELL,"补传掉队者",this::catchUp);
		v.b(32,PAPER,"建筑评选",this::poll);v.show(this::home);
	}
	void visit(int i){group(s.team,s.stops.get(i).where,i,this::tour);}
	void stop(Stop a){
		editable();int i=s.stops.indexOf(a);var v=new Page("第 "+(i+1)+" 站 · "+a.name);
		v.b(4,COMPASS,"带队前往",()->visit(i),describe(a.where));
		v.b(10,PLAYER_HEAD,"建造者 · "+app.name(a.builder),()->people("选择建造者",k->{a.builder=k;log("设置建造者");stop(a);},()->stop(a)));
		v.b(12,PAPER,"介绍",()->ask("建筑介绍",r->{a.intro=r;log("修改介绍");stop(a);}),a.intro);
		v.b(14,BOOK,"本站提词",()->ask("主持提词",r->{a.cue=r;log("修改提词");stop(a);}),a.cue);
		v.b(16,NAME_TAG,"建筑名称",()->ask("新名称",r->{a.name=r;log("更名");stop(a);}));
		v.b(20,LIME_DYE,a.eligible?"已参评 · 点击取消":"点击参加建筑评选",()->{
			require(!a.builder.isEmpty(),"请选择建造者");a.eligible=!a.eligible;log("修改参评");stop(a);
		});
		if(i>0)v.b(22,ARROW,"提前一站",()->{
			var current=s.station<0?null:s.stops.get(s.station);
			Collections.swap(s.stops,i,i-1);s.station=s.stops.indexOf(current);log("巡游排序");stop(a);
		});
		v.b(24,SHEARS,"删除本站",()->confirm("删除站点",a.name,()->{
			s.stops.remove(i);if(s.station>=i)s.station--;log("删除站点");tour();
		},this::tour));v.show(this::tour);
	}
	void configure(){
		editable();require(!s.poll.open&&!s.poll.ended,"请先建立新一轮投票");
	}
	void poll(){
		var q=s.poll;var v=new Page("匿名投票 · "+q.topic);
		v.b(4,CLOCK,q.ended?"已截止":q.open?"进行中 · "+time(q.until):"筹备中",null,
			"已投 "+q.ballots.size()+" · 候选人 "+q.candidates.size(),"投票前先核对候选人。仅队员可投，允许改票。");
		v.b(10,BOOK,"新建常驻投票",()->{editable();require(!q.open,"请先截止");
			ask("输入新投票标题",raw->{s.past.add(q);s.poll=new Poll();s.poll.topic=raw;s.poll.building=false;log("新投票");poll();});});
		v.b(11,MAP,"新一轮建筑评选",()->{
			editable();require(!q.open,"请先截止");
			s.past.add(q);s.poll=new Poll();
			for(Stop a:s.stops)if(a.eligible&&!a.builder.isEmpty())s.poll.candidates.merge(a.builder,a.name,(x,y)->x+"、"+y);
			log("从巡游导入候选人");poll();
		});
		v.b(12,PLAYER_HEAD,"添加候选人",()->{configure();people("选择候选人",k->{q.candidates.put(k,app.name(k));log("添加候选人");poll();},this::poll);});
		v.b(13,SHEARS,"候选人 · 筹备中点选移除",()->list("候选人",List.copyOf(q.candidates.keySet()),k->app.name(k)+" · "+q.candidates.get(k),k->{configure();q.candidates.remove(k);log("移除候选人");poll();},0,this::poll));
		v.b(14,CLOCK,"投票时长 · "+q.minutes+" 分钟",()->{configure();ask("输入 1 到 1440 分钟",raw->{
			int n=Integer.parseInt(raw);require(n>=1&&n<=1440,"时长超出范围");q.minutes=n;log("设置时长");poll();
		});});
		if(!q.open&&!q.ended)v.b(15,LIME_CONCRETE,"开始投票",()->{
			configure();require(!q.candidates.isEmpty()&&q.candidates.size()<=36,"请选择 1 至 36 名候选人");
			q.open=true;q.until=System.currentTimeMillis()+60000L*q.minutes;log("开票 "+q.topic);
			for(String k:s.team)if(player(k)!=null&&(!test||k.equals(id(p))))player(k).sendMessage(Component.text(q.topic+" · "+time(q.until)+" 截止",GOLD).append(link("匿名投票",s==app.db.gathering?"groupvote":"vote")));
			poll();
		});
		if(q.open)v.b(16,RED_CONCRETE,"手动截止",()->confirm("停止收票",q.topic,()->{app.finishPoll(s);poll();},this::poll));
		v.b(20,PAPER,"去投票",this::vote);
		if(q.ended){
			v.b(22,WRITTEN_BOOK,"结果 · "+names(q.leaders()),()->{
				for(String k:q.candidates.keySet())p.sendMessage(app.name(k)+" · "+q.count(k)+" 票");
				p.sendMessage("弃权 "+q.count(""));poll();
			},"点此查看票数，不显示个人选票");
			if(q.building&&s!=app.db.gathering)v.b(24,GOLD_BLOCK,"导入建筑大师 · 平票并列",()->{
				var prize=s.prizes.get("build");editable();require(!prize.locked&&!q.leaders().isEmpty(),"已锁定或无有效票");
				prize.winners=new LinkedHashSet<>(q.leaders());prize.reason="匿名评选 · "+q.count(q.leaders().getFirst())+" 票";
				log("导入建筑投票");new Honors(this).one(prize);
			});
		}
		v.b(31,LEAD,"核对活动队伍",this::team);v.show(this::home);
	}
	// A ballot is indexed by a per-poll random receipt. No voter names or UUIDs in the ballot box.
	String receipt(Poll q){
		if(test)return "rehearsal";
		var key=new NamespacedKey(app,"ballot_"+q.ticket);
		var data=p.getPersistentDataContainer();
		var type=org.bukkit.persistence.PersistentDataType.STRING;
		if(!data.has(key,type)){data.set(key,type,token());p.saveData();}
		return data.get(key,type);
	}
	void vote(){
		var q=s.poll;String self=id(p);String receipt=s.team.contains(self)?receipt(q):"";
		var v=new Page("投票 · "+q.topic,false);
		v.b(4,PAPER,q.active()?"截止 "+time(q.until):"暂未开放或已截止",null,
			"只向活动队员开放，其他人看不到你的选票","我的选择 "+(!q.ballots.containsKey(receipt)?"未投":q.ballots.get(receipt).isEmpty()?"弃权":app.name(q.ballots.get(receipt))));
		if(q.active()&&s.team.contains(self)){
			int slot=9;
			for(String k:q.candidates.keySet())v.b(slot++,PLAYER_HEAD,app.name(k),k.equals(self)?null:()->cast(q,k),q.candidates.get(k),k.equals(self)?"不能投自己":"点击投票，可改选");
			v.b(49,GRAY_DYE,"弃权",()->cast(q,""));
		}else if(q.active())v.b(22,LEAD,"请先加入活动队伍",null);
		v.show(s==app.db.gathering?this::home:()->desk().guest());
	}
	void cast(Poll q,String key){
		require(s.poll==q&&s.team.contains(id(p))&&!s.closed(),"投票已变化");
		q.cast(id(p),receipt(q),key);if(!test)app.save();
		p.sendMessage("已匿名记录，截止前可以改选。");vote();
	}
}
