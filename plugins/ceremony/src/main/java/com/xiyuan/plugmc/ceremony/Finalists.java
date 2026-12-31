package com.xiyuan.plugmc.ceremony;

import java.util.*;
import static com.xiyuan.plugmc.ceremony.Ceremony.require;
import static com.xiyuan.plugmc.ceremony.Registry.*;

/** Two steps so the operator can inspect the saved snapshot before committing the slate. */
final class Finalists {
	static String execute(Ceremony app,String[] args){
		Show s=app.db.live();
		require(!app.frozen&&"筹备".equals(s.state)&&args.length>=2&&s.id.equals(args[1]),"请核实筹备中的活动编号");
		if(args[0].equals("snapshot")){
			require(args.length==2&&s.snapshot==0&&s.prizes.values().stream().noneMatch(q->q.locked),"已有快照或名单，请先核对");
			Honors.capture(app,s,false);
			app.log(s,"控制台",Honors.cutoff(s.snapshot)+" · 仅取样");
			return "已生成候选快照 "+s.snapshot+" · 版本 "+s.revision;
		}
		require(args.length==6||args.length==7&&args[6].equals("reserve-story"),
			"seal 活动编号 快照毫秒 版本 生电玩家 竞速玩家 [reserve-story]");
		String engineer=find(app.db.names,args[4]),runner=find(app.db.names,args[5]);
		seal(s,Long.parseLong(args[2]),Long.parseLong(args[3]),engineer,runner,args.length==7);
		app.log(s,"控制台","锁定六项数据奖、主城跑酷与指定生电奖 · "+Honors.cutoff(s.snapshot)+(args.length==7?" · 故事留白":""));
		return "已锁定 8 项，未揭晓，未发奖 · "+Honors.cutoff(s.snapshot);
	}
	static String find(Map<String,String> names,String name){
		var ids=names.keySet().stream().filter(k->name.equalsIgnoreCase(names.get(k))).toList();
		require(ids.size()==1,"玩家缺失或重名，请核实存档");
		return ids.getFirst();
	}
	static void seal(Show s,long at,long revision,String engineer,String runner,boolean reserve){
		require(at>0&&s.snapshot==at&&s.revision==revision&&"筹备".equals(s.state),"快照或活动版本已变化");
		Map<Prize,List<String>> plan=new LinkedHashMap<>();
		var fields=new LinkedHashSet<>(Honors.METRICS.keySet());
		fields.add("speed");fields.add("redstone");
		for(String key:fields){
			Prize q=s.prizes.get(key);
			require(q!=null&&!q.locked&&!q.revealed&&q.winners.isEmpty()&&q.grants.isEmpty()&&q.reason.isBlank(),
				"已有人工选择或奖项状态变化，请逐项确认 "+key);
			if(key.equals("redstone")){
				plan.put(q,List.of(engineer));continue;
			}
			var leaders=Honors.leaders(q);
			require(q.recordedAt==at&&!leaders.isEmpty(),"缺少本次有效记录 "+q.title);
			if(key.equals("speed"))require(leaders.contains(runner),"指定竞速玩家与跑酷第一名不符");
			plan.put(q,leaders);
		}
		if(reserve)reserveStory(s);
		s.cutoff=at;
		plan.forEach((q,ids)->{
			q.winners.addAll(ids);
			if(q.key.equals("redstone"))q.reason="服主指定";
			q.locked=true;
		});
	}
	private static void reserveStory(Show s){
		Step story=s.steps.stream().filter(t->"22:56".equals(t.time)&&t.award.isBlank()).findFirst()
			.orElseThrow(()->new IllegalStateException("缺少故事环节"));
		if(story.name.equals("朋友故事")&&story.body.equals("【故事留白】"))return;
		require(story.name.equals("一盏灯到一条街")&&story.previous.isEmpty()&&story.note.isBlank()
			&&story.body.startsWith("这阵子有整整一个月"),"故事稿已修改，请在手册中编辑");
		for(Step t:s.steps)if("tonight".equals(t.award)&&t.previous.isEmpty()&&t.body.contains("刚刚我说过，这个广场曾经很空。")){
			t.previous.add(JSON.toJson(t));
			t.body=t.body.replace("刚刚我说过，这个广场曾经很空。","这个广场曾经很空。");
		}
		story.previous.add(JSON.toJson(story));
		story.name="朋友故事";story.body="【故事留白】";story.action="现场自由讲述，或直接跳到下一章";story.ask="【留白】";
	}
}
