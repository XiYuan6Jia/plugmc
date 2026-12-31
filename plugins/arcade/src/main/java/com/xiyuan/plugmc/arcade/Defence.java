package com.xiyuan.plugmc.arcade;

import java.util.*;

/** Values in hearts of the core, blocks per second and server ticks. */
final class Defence {
	enum Breed {
		WALK("南瓜行尸",1,36,1.55,0,24,6), BONE("枯枝骷髅",3,32,1.7,0,26,7),
		RUSH("疾行蜘蛛",6,28,3.1,0,22,6), IRON("铁皮腐尸",8,65,1.25,22,48,10),
		MIST("迷雾幽魂",11,52,2.1,8,36,9), BOOM("爆裂南瓜",14,55,2,4,72,10),
		HEX("巫毒术士",17,60,1.45,6,44,12), SPLIT("分裂史莱姆",21,68,1.5,0,44,12),
		TINY("幼年史莱姆",0,16,2.4,0,12,2),
		SMASH("巨型南瓜怪",10,680,.82,6,250,90),
		ROOT("枯木领主",20,1000,.75,12,350,120),
		ICE("霜夜女巫",30,1450,.78,10,450,160),
		KING("永夜南瓜王",40,2000,.7,15,325,240);
		final String title;
		final int first,hp,armor,leak,sugar;
		final double speed;
		Breed(String title,int first,int hp,double speed,int armor,int leak,int sugar){
			this.title=title;this.first=first;this.hp=hp;this.speed=speed;this.armor=armor;this.leak=leak;this.sugar=sugar;
		}
		boolean boss(){return ordinal()>=SMASH.ordinal();}
	}
	enum Tower {
		BOW("箭塔",50,10,8,16,"锁定最接近核心的怪物"),
		FIRE("烈焰塔",75,9,6,30,"半径 3 格灼烧 3 秒"),
		FROST("寒霜塔",70,5,7,34,"群体减速 45% · 持续 2 秒"),
		ARC("雷霆塔",95,15,7,28,"电弧连击最多 4 个目标"),
		BOMB("火炮塔",110,27,8,52,"半径 4 格爆破"),
		AURA("祝福塔",80,0,7,20,"范围内攻击塔增伤，每级 15% · 取最强");
		final String title,skill;
		final int price,power,range,interval;
		Tower(String name,int price,int power,int range,int interval,String skill){
			title=name;this.price=price;this.power=power;this.range=range;this.interval=interval;this.skill=skill;
		}
		int power(int lv){return power*lv;}
		int reach(int lv){return range+lv-1;}
		int ticks(int lv){return interval-2*(lv-1);}
		int cost(int lv){return price*lv;}
		int sell(int lv){return price*lv*(lv+1)/4;}
		String stats(int lv, PumpkinCore core){return (this==AURA?"增伤 "+15*lv+"%":"伤害 "+power(lv)+" · 间隔 "+String.format(Locale.ROOT,"%.2f",core.interval(ticks(lv))/20)+"秒")+" · 范围 "+reach(lv);}
	}
	static List<Breed> wave(int no,int players){
		var pool=Arrays.stream(Breed.values()).filter(b->b.first>0&&!b.boss()&&b.first<=no).toList();
		int count=7+no+2*(players-1);
		var queue=new ArrayList<Breed>();
		for(int i=0;i<count;i++) {
			int index=i%4==0?pool.size()-1:Math.floorMod(i*7+i/3+no,pool.size());
			queue.add(pool.get(index));
		}
		for(Breed b:Breed.values())if(b.boss()&&b.first==no)queue.add(count/2,b);
		return queue;
	}
	static int health(Breed b,int wave,int players,int difficulty){
		return (int)Math.ceil(b.hp*(b.boss()?1:1+(wave-1)*.054)*(1+.19*(players-1))*new double[]{1,.75,1.32}[difficulty]);
	}
}
