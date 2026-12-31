package com.xiyuan.plugmc.ceremony;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.GOLD;
import static com.xiyuan.plugmc.ceremony.Registry.*;
import static com.xiyuan.plugmc.ceremony.Ceremony.*;

/** Attendance is independent of the midnight roll call and survives leaving the team. */
final class Finale {
	static final String EVENT="honors_2026";
	static final long START=parse("2026-12-31 20:30"), END=parse("2027-01-01 00:30");
	static boolean window(long now){return now>=START&&now<END;}
	static boolean special(Show s,Prize q){return EVENT.equals(s.id)&&q!=null&&"tonight".equals(q.key);}

	// Keep the original prize objects, snapshot, vote, host, tour and story revisions.
	static boolean upgrade(Show s,Show template){
		if(s==null||!EVENT.equals(s.id)||!"筹备".equals(s.state)||s.index!=0||s.steps.size()!=24
			||!s.steps.get(18).award.equals("tonight")||!s.steps.get(5).award.equals("wealth")
			||!s.prizes.keySet().containsAll(template.prizes.keySet()))return false;
		var q=s.prizes.get("tonight");
		if(q.locked||q.revealed||!q.grants.isEmpty())return false;
		int[] source={0,1,2,3,4,9,8,7,10,11,12,13,14,15,16,6,5,18,17,19,20,21,22,23};
		List<Step> order=new ArrayList<>();
		for(int i=0;i<source.length;i++){
			Step old=s.steps.get(source[i]),next=template.steps.get(i);
			if(!old.award.equals(next.award))return false;
			if(Set.of(5,16,17,18,22).contains(i)){
				var copy=JSON.fromJson(JSON.toJson(old),Step.class);
				copy.previous.clear();
				next.previous.addAll(old.previous);
				next.previous.add(JSON.toJson(copy));
				next.note=old.note;
				order.add(next);
			}else{
				var kept=JSON.fromJson(JSON.toJson(old),Step.class);
				kept.time=next.time;order.add(kept);
			}
		}
		s.steps=order;
		Map<String,Prize> prizes=new LinkedHashMap<>();
		for(String key:template.prizes.keySet())prizes.put(key,s.prizes.get(key));
		prizes.putAll(s.prizes);s.prizes=prizes;
		q.title=template.prizes.get(q.key).title;q.words=template.prizes.get(q.key).words;
		return true;
	}

	static String number(Registry db){
		long seq=++db.nightSerial;
		return seq<=999?String.format(Locale.ROOT,"NY2027-%03d",seq):"NY2027-H"+seq;
	}
	static void register(Registry db,Show s,Prize q,String key,long now){
		if(q.grants.containsKey(key))return;
		Grant g=new Grant();
		g.code=number(db);g.name=db.names.getOrDefault(key,key);g.giver="horn";g.title=q.title;
		g.badge="今夜有你";g.model="nether_star";g.stat="跨年夜实际参与";g.reason=q.words;g.date=now;
		q.winners.add(key);q.grants.put(key,g);
	}

	static void present(Ceremony a,Show s,String key){
		if(s!=a.db.shows.get(EVENT)||window(System.currentTimeMillis()))s.arrived.add(key);
	}

	static void scan(Ceremony a){
		long now=System.currentTimeMillis();
		if(!window(now))return;
		for(Player p:Bukkit.getOnlinePlayers())attend(a,p,false,now);
	}
	static void attend(Ceremony a,Player p,boolean joinedOrClaimed,long now){
		if(!window(now)||a.frozen||a.drills.containsKey(p.getUniqueId()))return;
		Show s=a.db.shows.get(EVENT);
		if(s==null)return;
		Prize q=s.prizes.get("tonight");
		if(q==null)return;
		String k=id(p);
		boolean issued=q.revealed&&!q.grants.isEmpty();
		if(!s.arrived.contains(k)&&!("hub".equals(p.getWorld().getName())||a.games.playing(p.getUniqueId())
			||(s.running()&&s.team.contains(k))||(q.revealed&&joinedOrClaimed)))return;
		boolean first=s.arrived.add(k);
		if(issued&&!q.grants.containsKey(k)){
			register(a.db,s,q,k,now);
			a.db.audit.add(time(now)+" "+s.id+" 追加到场资格 "+k);
			a.save();
			if(!joinedOrClaimed)p.sendMessage(Component.text("今夜有你 · 已保留纪念礼",GOLD).append(link("领取","claim")));
		}else if(first){
			a.db.audit.add(time(now)+" "+s.id+" 跨年夜到场 "+k);
			a.save();
		}
	}
}
