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

/** 仅控制已加载叠加包的听众。原版没有修改已播放流增益的包，切换用短间隔。 */
final class SoundDesk {
	static final List<String> LABEL=List.of("入场","开场","服主致辞","年度回顾","趣味颁奖","悬念揭晓","正式颁奖","投票等待","集体合影","闭幕致辞");
	static final String[] CLIPS={"intro","gold","quiet","quiet","play","wait","gold","wait","intro","quiet"};
	static final Map<String,Integer> LENGTH=Map.of("intro",16,"gold",12,"quiet",12,"play",13,"wait",19);
	static final String[] EFFECT={"掌声","欢呼","悬念鼓点","获奖提示","礼花","投票结束"};
	final Ceremony app;
	final Map<UUID,Options> settings=new HashMap<>();
	final Map<UUID,Stream> active=new HashMap<>();
	static final class Options {
		int scope,volume=5,fx=7;
		boolean loop,duck;
	}
	record Stream(String id,long until,boolean loop,int volume,Show show,int scope){}
	SoundDesk(Ceremony a){app=a;}
	Options opts(Player p){return settings.computeIfAbsent(p.getUniqueId(),k->new Options());}
	List<Player> audience(Panel d){
		int scope=opts(d.p).scope;
		if(scope==0)return List.of(d.p);
		return Bukkit.getOnlinePlayers().stream().filter(who->app.eligible(who)==null
			&&(scope==1?d.s.team.contains(id(who)):Travel.near(who,app.stage.hall(),24))
			&&(!d.test||d.s.team.contains(id(who)))).map(Player.class::cast).toList();
	}
	void menu(Panel d){
		var v=d.new Page("声音 · "+(app.festival.ceremonyWindow()?"典礼":"倒计时保护"));
		var o=opts(d.p);
		for(int i=0;i<LABEL.size();i++){
			int k=i;v.b(10+i/5*9+i%5,JUKEBOX,LABEL.get(i),()->{play(d,k);menu(d);},"曲目 "+CLIPS[i]+" · "+LENGTH.get(CLIPS[i])+" 秒");
		}
		for(int i=0;i<6;i++){
			int k=i;v.b(28+i,NOTE_BLOCK,EFFECT[i],()->{
				require(app.festival.ceremonyWindow(),"已让出音频");
				int count=0;for(var who:audience(d))if(effect(who,k,o.fx))count++;
				d.p.sendMessage("音效发送至 "+count+" 人");menu(d);
			});
		}
		v.b(16,PLAYER_HEAD,"听众 · "+List.of("个人试听","活动队伍","会场 24 格").get(o.scope),()->{o.scope=(o.scope+1)%3;menu(d);},"彩排仅已加入队伍者");
		v.b(25,REPEATER,"下首循环 · "+(o.loop?"开":"关"),()->{o.loop=!o.loop;menu(d);});
		v.b(37,REDSTONE,"音乐 "+o.volume*10+"%",()->{o.volume=(o.volume+1)%11;retune(d);menu(d);});
		v.b(38,GLOWSTONE_DUST,"音效 "+o.fx*10+"%",()->{o.fx=(o.fx+1)%11;menu(d);});
		v.b(39,GOAT_HORN,o.duck?"恢复音量":"讲话压低至三成",()->{o.duck=!o.duck;retune(d);menu(d);},"原版需从头播放才可更改音量");
		v.b(41,BARRIER,"停止并恢复日常音乐",()->{stopAudience(d);menu(d);});
		v.b(42,PAPER,"个人静音与资源包",()->d.p.performCommand("newyear music"));
		v.show(d::home);
	}
	// Let the client's current phrase fade out, holding the daily playlist until the host cues the next track.
	void finishPhrase(Show show){
		active.replaceAll((id,stream)->stream.show==show
			?new Stream(stream.id,Long.MAX_VALUE,false,stream.volume,show,stream.scope):stream);
	}
	void releaseShow(Show show){
		for(var id:List.copyOf(active.keySet()))if(active.get(id).show==show){
			var p=Bukkit.getPlayer(id);
			if(p==null)active.remove(id);else end(p);
		}
	}
	void suggest(Panel d,String label){
		if(app.festival.closingCue()&&!d.test&&d.s.running()&&d.s.host.equals(id(d.p))
				&&Set.of("服主致辞","集体合影","闭幕致辞").contains(label)){
			require(app.stage.ready,"会场未就绪");
			String clip=label.equals("集体合影")?"intro":"quiet";
			int count=0;
			for(Player who:Bukkit.getOnlinePlayers()){
				if(!Travel.near(who,app.stage.hall(),24)||app.eligible(who)!=null)continue;
				if(app.festival.closingClip(who,clip,level(opts(d.p))/100f)){
					active.put(who.getUniqueId(),new Stream(clip,System.currentTimeMillis()+LENGTH.get(clip)*1000L,false,38,d.s,3));
					count++;
				}
			}
			feedback(d,"会场收尾 · 仅播一遍 · 23:59:28 停止",count);
			return;
		}
		if(Finale.special(d.s,d.s.prizes.get(d.s.step().award))&&label.equals("闭幕致辞")){
			require(app.festival.ceremonyWindow(),"已让出音频");
			var o=opts(d.p);
			int count=0;
			for(var who:audience(d))if(begin(who,"quiet",true,o.volume*3,d.s,o.scope))count++;
			feedback(d,"静夜 · 讲话音量，下一章自动结束",count);
			return;
		}
		if(label.equals("日常")||label.equals("让出音频")){stopAudience(d);return;}
		int i=LABEL.indexOf(label);
		require(i>=0,"没有找到配乐「"+label+"」，请在音乐控制台选择");
		play(d,i);
	}
	void stopAudience(Panel d){
		var listeners=audience(d);
		listeners.forEach(this::end);
		d.success("配乐已停止 · 当前范围 "+listeners.size()+" 人");
	}
	void feedback(Panel d,String label,int count){
		require(count>0,"未播放「"+label+"」 · 请检查听众范围、个人静音和资源包");
		d.success("已播放「"+label+"」音乐 · "+count+" 人");
	}
	void retune(Panel d){
		for(Player who:audience(d)){
			var stream=active.get(who.getUniqueId());
			if(stream!=null)begin(who,stream.id,stream.loop,level(opts(d.p)),stream.show,stream.scope);
		}
	}
	int level(Options o){return o.volume*(o.duck?3:10);}
	void play(Panel d,int index){
		require(app.festival.ceremonyWindow(),"已让出音频");
		var o=opts(d.p);int count=0;
		for(Player who:audience(d))if(begin(who,CLIPS[index],o.loop,level(o),d.s,o.scope))count++;
		feedback(d,LABEL.get(index),count);
	}
	boolean begin(Player p,String id,boolean loop,int volume,Show show,int scope){
		if(!app.festival.ceremonyAudio(p,id,volume/100f,false))return false;
		active.put(p.getUniqueId(),new Stream(id,System.currentTimeMillis()+LENGTH.get(id)*1000L,loop,volume,show,scope));return true;
	}
	boolean effect(Player who,int i,int level){
		if(!app.festival.ceremonyAudible(who)||app.eligible(who)!=null||level==0)return false;
		if(i<3)return app.festival.ceremonyAudio(who,List.of("clap","cheer","drum").get(i),level/10f,true);
		who.playSound(who,List.of(Sound.ENTITY_PLAYER_LEVELUP,Sound.ENTITY_FIREWORK_ROCKET_BLAST,Sound.BLOCK_BELL_USE).get(i-3),SoundCategory.RECORDS,level/10f,1);
		return true;
	}
	void tick(){
		long now=System.currentTimeMillis();
		for(var k:List.copyOf(active.keySet())){
			var p=Bukkit.getPlayer(k);var stream=active.get(k);
			if(p==null){active.remove(k);continue;}
			if(stream.scope==3){
				if(now>=stream.until||!app.festival.closingCue()||app.eligible(p)!=null||!Travel.near(p,app.stage.hall(),24))end(p);
				continue;
			}
			if(!app.festival.ceremonyAudible(p)||app.eligible(p)!=null
				||stream.scope==1&&!stream.show.team.contains(id(p))
				||stream.scope==2&&!Travel.near(p,app.stage.hall(),24))end(p);
			else if(now>=stream.until&&(!stream.loop||!begin(p,stream.id,true,stream.volume,stream.show,stream.scope)))end(p);
		}
	}
	void endTeamMember(String k,Show s){
		var who=player(k);
		if(who==null)return;
		var stream=active.get(who.getUniqueId());
		if(stream!=null&&stream.scope==1&&stream.show==s)end(who);
	}
	void end(Player p){active.remove(p.getUniqueId());app.festival.releaseCeremony(p);}
	void stop(){for(var p:Bukkit.getOnlinePlayers())end(p);active.clear();}
}
