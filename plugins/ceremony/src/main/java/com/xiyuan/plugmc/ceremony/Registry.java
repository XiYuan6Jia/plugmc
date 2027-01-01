package com.xiyuan.plugmc.ceremony;

import java.util.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import com.google.gson.Gson;
import org.bukkit.Location;
import org.bukkit.Bukkit;

final class Registry {
	static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(java.time.format.ResolverStyle.STRICT);
	static String time(long n) { return Instant.ofEpochMilli(n).atZone(ZONE).format(TIME); }
	static long parse(String s) { return LocalDateTime.parse(s,TIME).atZone(ZONE).toInstant().toEpochMilli(); }
	static final Gson JSON = new Gson();
	String current = "honors_2026";
	Map<String,Show> shows = new LinkedHashMap<>();
	Show gathering;
	Map<String,String> names = new LinkedHashMap<>();
	Map<String,Map<String,String>> reviews = new HashMap<>();
	Map<String,Spot> returns = new HashMap<>();
	List<String> audit = new ArrayList<>();
	long serial,nightSerial;
	Show live() { return shows.get(current); }
	record Spot(String world,double x,double y,double z,float yaw,float pitch) {
		Spot(Location at) { this(at.getWorld().getName(),at.getX(),at.getY(),at.getZ(),at.getYaw(),at.getPitch()); }
		Location at() {
			var w = Bukkit.getWorld(world);
			if(w==null) throw new IllegalStateException("目的世界未加载");
			return new Location(w,x,y,z,yaw,pitch);
		}
	}
	static final class Stop {
		String name, builder="", intro="待填写建筑介绍", cue="请建造者讲讲最难的一步。";
		boolean eligible;
		Spot where;
	}
	static final class Prize {
		String key, title, badge, words, model, reason="", metric="", issuer="";
		Map<String,String> scores = new LinkedHashMap<>();
		Set<String> winners = new LinkedHashSet<>();
		long recordedAt;
		boolean locked, revealed, confirmed;
		Map<String,Grant> grants = new LinkedHashMap<>();
	}
	static final class Grant {
		String code, name, reason, stat, giver, title, model, badge;
		long date;
		boolean delivered;
	}
	static final class Poll {
		String topic="年度建筑大师";
		String ticket=UUID.randomUUID().toString().replace("-","");
		Map<String,String> candidates = new LinkedHashMap<>();
		Map<String,String> ballots = new HashMap<>();
		boolean open, ended, building=true;
		long until;
		int minutes=3;
		boolean active() { return open && System.currentTimeMillis()<until; }
		void cast(String voter,String receipt,String target) {
			if(!active() || target.equals(voter) || (!target.isEmpty()&&!candidates.containsKey(target)))
				throw new IllegalStateException("已截止、候选人无效或不能投给自己");
			ballots.put(receipt,target);
		}
		int count(String id){return Collections.frequency(ballots.values(),id);}
		List<String> leaders(){
			int max=candidates.keySet().stream().mapToInt(this::count).max().orElse(0);
			return candidates.keySet().stream().filter(k->max>0 && count(k)==max).toList();
		}
	}
	static final class Step {
		String name, time, award, body, action, music, ask, note="";
		List<String> previous=new ArrayList<>();
	}
	static final class Show {
		String id, host="", state="筹备";
		int year, index, station=-1;
		long snapshot, cutoff, revision;
		List<Step> steps=new ArrayList<>();
		Map<String,Prize> prizes=new LinkedHashMap<>();
		List<Stop> stops=new ArrayList<>();
		Poll poll=new Poll();
		List<Poll> past=new ArrayList<>();
		Set<String> team=new LinkedHashSet<>(), arrived=new LinkedHashSet<>();
		Spot destination;
		boolean arc=true;
		Step step(){return steps.get(index);}
		boolean running(){return state.equals("进行中");}
		boolean settled(){
			return (running()||"暂停".equals(state))&&!poll.open&&!prizes.isEmpty()
				&&prizes.values().stream().allMatch(q->q.revealed&&!q.winners.isEmpty()
					&&q.winners.equals(q.grants.keySet())&&q.grants.values().stream().allMatch(g->g.delivered));
		}
		boolean closed(){return state.equals("已归档")||state.equals("已结束");}
		Show rehearsal(){
			var s=JSON.fromJson(JSON.toJson(this),Show.class);
			s.state="筹备";s.index=0;s.revision=0;s.host="";s.snapshot=0;
			s.team.clear();s.arrived.clear();s.poll=new Poll();s.past.clear();s.station=-1;s.destination=null;
			for(var p:s.prizes.values()){
				p.grants.clear();p.locked=p.revealed=p.confirmed=false;
				p.winners.clear();p.scores.clear();p.reason="";p.recordedAt=0;
			}
			return s;
		}
	}
	static Show create(String id,int year,List<String> script,List<String> prizes){
		if(!id.matches("[a-z0-9_]{1,28}")||year<2000||year>9999) throw new IllegalArgumentException("编号限小写英文、数字及下划线，年份四位");
		Show s=new Show(); s.id=id;s.year=year;
		for(String row:prizes){
			String[] a=row.split("；",-1);
			Prize p=new Prize();
			p.key=a[0];p.title=a[1];p.badge=a[2];p.model=a[3];p.words=a[4];s.prizes.put(p.key,p);
		}
		for(String row:script){
			String[] a=row.split("；",-1);
			Step t=new Step();
			t.time=a[0];t.name=a[1];t.award=a[2];t.body=a[3];t.action=a[4];t.music=a[5];t.ask=a[6];
			if(!t.award.isEmpty()&&!s.prizes.containsKey(t.award))throw new IllegalArgumentException(t.award);
			s.steps.add(t);
		}
		if(s.steps.isEmpty())throw new IllegalArgumentException("缺少流程");
		return s;
	}
}
