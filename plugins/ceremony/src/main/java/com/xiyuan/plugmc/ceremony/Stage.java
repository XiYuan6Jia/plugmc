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

import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Display;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Stairs;
import net.kyori.adventure.title.Title;
import org.joml.Matrix4f;

final class Stage {
	static final int X=53,Z=86;
	final Ceremony app;
	final World w;
	final Map<Block,Material> plan=new LinkedHashMap<>();
	final Set<Chunk> chunks=new HashSet<>();
	final List<TextDisplay> labels=new ArrayList<>();
	TextDisplay backdrop;
	boolean ready;
	int generation;
	Stage(Ceremony app){
		this.app=app;w=Bukkit.getWorld("hub");
		if(w==null||!w.getPersistentDataContainer().has(new NamespacedKey("hub","grand_city")))return;
		design();
		// Refuse the entire installation before writing if any unrelated block occupies the footprint.
		int air=0;
		for(var entry:plan.entrySet()){
			var b=entry.getKey();
			if(b.isEmpty())air++;
			else if(b.getType()!=entry.getValue()){
				app.getLogger().warning("舞台区域已有建筑，未覆盖 "+b.getLocation()+" "+b.getType());return;
			}
		}
		for(var entry:plan.entrySet()){
			var block=entry.getKey();
			if(chunks.add(block.getChunk()))block.getChunk().addPluginChunkTicket(app);
			if(!block.isEmpty())continue;
			var data=entry.getValue().createBlockData();
			if(data instanceof Stairs stair)stair.setFacing(block.getZ()-Z>=10?BlockFace.SOUTH:BlockFace.NORTH);
			block.setBlockData(data,false);
		}
		ready=true;
		label(0,7.05,1.6,4.5f,"✦  "+app.db.live().year+"  年 度 荣 誉 盛 典  ✦");
		backdrop=label(0,4.6,1.65,2.7f,"");reset();
		label(-5,3.45,5,1.2f,"致 辞");label(1,3.5,5,1.2f,"领 奖");
		app.getLogger().info("荣誉舞台 · 东南花桥外场 · 规划 "+plan.size()+" 格 · 新增 "+air+" 格 · 覆盖旧方块 0");
	}
	void put(int x,int h,int z,Material m){plan.put(w.getBlockAt(X+x,64+h,Z+z),m);}
	void design(){
		for(int x=-9;x<=9;x++){
			int a=java.lang.Math.abs(x);
			for(int z=0;z<=7;z++){
				put(x,1,z,POLISHED_BLACKSTONE_BRICKS);
				put(x,2,z,a==9||z==7?GOLD_BLOCK:a<4?RED_WOOL:STRIPPED_MANGROVE_WOOD);
			}
			for(int h=3;h<=8;h++)put(x,h,1,a==9||a==6?RED_NETHER_BRICKS:
				h==3||h==8||a==8?GOLD_BLOCK:h>=7?POLISHED_BLACKSTONE:a==7?OCHRE_FROGLIGHT:RED_CONCRETE);
			for(int z=0;z<=3;z++){
				int ridge=9+(a>=8?a-7:0);
				put(x,ridge,z,z==3?DARK_PRISMARINE:WARPED_PLANKS);
				if(z==2)put(x,ridge+1,z,a%4==0?GOLD_BLOCK:DARK_PRISMARINE);
				if(a>7)put(x,9,z,CRIMSON_PLANKS);
			}
			if(a<=5){
				put(x,1,8,RED_NETHER_BRICKS);put(x,2,8,RED_NETHER_BRICK_STAIRS);
				put(x,1,9,RED_NETHER_BRICK_STAIRS);
			}
			if(a<=2)for(int z=10;z<=16;z++)put(x,1,z,a==2?YELLOW_CARPET:RED_CARPET);
			if(a>=4&&a<=7)for(int z:new int[]{11,14})put(x,1,z,DARK_OAK_STAIRS);
		}
		for(int side:new int[]{-1,1}){
			for(int h=3;h<=8;h++)put(side*8,h,3,h==3||h==8?GOLD_BLOCK:RED_CONCRETE);
			for(int u:new int[]{6,8}){
				int x=side*u;
				put(x,8,4,GOLD_BLOCK);put(x,7,4,SHROOMLIGHT);put(x,6,4,RED_STAINED_GLASS);put(x,5,4,GOLD_BLOCK);
				put(x,8,3,STRIPPED_DARK_OAK_WOOD);
			}
			put(8*side,3,7,CHISELED_POLISHED_BLACKSTONE);put(8*side,4,7,OCHRE_FROGLIGHT);
			for(int z:new int[]{10,13,16}){
				put(side*9,1,z,RED_NETHER_BRICKS);put(side*9,2,z,OCHRE_FROGLIGHT);put(side*9,3,z,DARK_PRISMARINE_SLAB);
			}
		}
		put(-5,3,5,LECTERN);put(1,3,5,GOLD_BLOCK);
		// The host can cover the six footlights with the surrounding deck.
		// Keep those blocks (including their axis) and still reject unrelated materials.
		for(int x=-5;x<=5;x+=2){
			var block=w.getBlockAt(X+x,66,Z+6);
			plan.put(block,footlight(plan.get(block),block.getType(),true));
		}
		var podiumLight=w.getBlockAt(X+1,66,Z+4);
		plan.put(podiumLight,footlight(plan.get(podiumLight),podiumLight.getType(),false));
	}
	static Material footlight(Material deck, Material existing, boolean litByDefault){
		if(existing==deck || existing==OCHRE_FROGLIGHT)return existing;
		return litByDefault ? OCHRE_FROGLIGHT : deck;
	}
	Location at(double x,double h,double z){return new Location(w,X+.5+x,64+h,Z+.5+z);}
	Spot hall(){require(ready,"舞台未就绪");return new Spot("hub",X+.5,65,Z+17.5,180,-12);}
	Spot podium(){require(ready,"舞台未就绪");return new Spot(at(1,4,5));}
	TextDisplay label(double x,double y,double z,float scale,String value){
		var text=w.spawn(at(x,y,z),TextDisplay.class,t->{
			t.setPersistent(false);t.setShadowed(true);t.setBackgroundColor(Color.fromARGB(0));t.setLineWidth(340);
			t.setBrightness(new Display.Brightness(15,15));t.text(Component.text(value,GOLD));
			t.setTransformationMatrix(new Matrix4f().scaling(scale));
		});
		labels.add(text);return text;
	}
	void reset(){generation++;if(ready)backdrop.text(Component.text("岁 华 城   ·   星 光 有 你",GOLD));}
	void close(){generation++;labels.forEach(TextDisplay::remove);chunks.forEach(c->c.removePluginChunkTicket(app));}
	String status(){return ready?"舞台 "+plan.size()+" 格 · 标牌 "+labels.stream().filter(TextDisplay::isValid).count():"舞台未就绪";}
	void title(Player who,String prize,String names,boolean test){
		who.showTitle(Title.title(Component.text((test?"TEST · ":"")+prize,GOLD),Component.text(names,YELLOW)));
	}
	void reveal(Panel d,Prize prize){
		boolean finale=Finale.special(d.s,prize)&&!d.test;
		String names=d.names(prize.winners);
		if(ready&&finale)backdrop.text(Component.text("✦ 2026 年度特别纪念奖 ✦\n今 夜 有 你\n献给今晚的每一位你",GOLD));
		else if(ready&&!d.test)backdrop.text(Component.text((d.test?"TEST · ":"")+prize.title+"\n"+names,GOLD));
		for(Player who:Bukkit.getOnlinePlayers())if((d.s.team.contains(id(who))||d.p==who||finale&&prize.winners.contains(id(who)))&&app.eligible(who)==null){
			if(finale){
				who.sendMessage(Component.text("✦ 2026 年度特别纪念奖 ✦",GOLD));
				title(who,"今夜有你","献给今晚的每一位你",false);
			}else title(who,prize.title,names,d.test);
			app.sound.effect(who,3,app.sound.opts(d.p).fx);
			who.sendMessage(Component.text((d.test?"TEST · ":"")+prize.words,GOLD));
			String evidence=Honors.record(prize);
			if(!evidence.isEmpty())who.sendMessage(Component.text(evidence,GOLD));
		}
	}
	void fx(Panel d,int mode,Prize prize){
		require(app.festival.ceremonyWindow(),"倒计时保护中");int run=++generation;
		for(int i=0;i<22;i++){
			int frame=i;
			Bukkit.getScheduler().runTaskLater(app,()->{
				if(generation!=run||!app.festival.ceremonyWindow())return;
				for(String k:!d.test&&Finale.special(d.s,prize)&&prize.revealed?prize.winners:d.s.team){
					var who=player(k);if(who==null||app.eligible(who)!=null)continue;
					if(mode==2){
						if(prize==null)continue;
						for(String key:prize.winners){
							var winner=player(key);
							if(winner!=null&&winner.getWorld()==who.getWorld()&&winner.getLocation().distanceSquared(who.getLocation())<1600){
								double t=frame*.62;
								who.spawnParticle(Particle.END_ROD,winner.getLocation().add(java.lang.Math.cos(t),frame*.11,java.lang.Math.sin(t)),3,.07,.07,.07,.01);
							}
						}
					}else if(Travel.near(who,hall(),32)){
						if(mode==0)who.spawnParticle(Particle.FALLING_DUST,at(0,8,6),18,4,.1,1,0,GOLD_BLOCK.createBlockData());
						else for(int side:new int[]{1,-1}){
							if(frame==0&&side==1)app.sound.effect(who,4,app.sound.opts(d.p).fx);
							var center=at(side*8,5+java.lang.Math.min(6,frame*.7),7);
							if(frame<9)who.spawnParticle(Particle.FIREWORK,center,7,.1,.1,.1,.025);
							if(frame==9||frame==15)who.spawnParticle(Particle.FIREWORK,center,96,.35,.35,.35,.19);
						}
					}
				}
			},i*2L);
		}
	}
	void menu(Panel d){
		require(ready,status());
		var page=d.new Page("红金颁奖台 · 东南花桥外场");
		Prize q=d.s.prizes.get(d.s.step().award);
		page.b(4,BELL,status(),null,"仅向队员发送效果，主持可先加入队伍");
		page.b(10,RED_CARPET,"前往会场并入队",()->new Travel(d).join());
		page.b(11,LECTERN,"走上致辞台",()->Travel.move(app,d.p,at(-5,3,4),true));
		page.b(12,MAP,"合影模式",()->{
			var keys=List.copyOf(d.s.team);
			d.confirm("合影集合 "+keys.size()+" 人","会场 53 / 67 / 92 · "+d.names(keys),()->{
				backdrop.text(Component.text("岁 华 城  ·  合影请站在金灯上",GOLD));
				int placed=0;var used=new HashSet<Block>();
				for(String key:keys){
					var who=player(key);var why=app.eligible(who);
					if(why!=null){d.p.sendMessage(app.name(key)+" · "+why);continue;}
					try{
						var spot=at(-5+2*(placed%6),3,6-(placed/6)*2);
						var target=Travel.landing(spot,used,false,0,1);
						Travel.move(app,who,target,true);placed++;
					}catch(IllegalStateException error){d.p.sendMessage(app.name(key)+" · "+error.getMessage());}
				}
				d.log("合影站位 "+placed+" 人");menu(d);
			},()->menu(d));
		});
		page.b(13,GOLD_BLOCK,"金色粒子雨",()->{fx(d,0,q);menu(d);});
		page.b(14,FIREWORK_ROCKET,"双侧礼花",()->{fx(d,1,q);menu(d);});
		page.b(15,SPONGE,"恢复屏风并停止特效",()->{reset();menu(d);});
		if(q!=null){
			if(!d.test&&(!Finale.special(d.s,q)||q.revealed))page.b(20,NAME_TAG,"显示奖项",()->{backdrop.text(Component.text(q.title,GOLD));menu(d);});
			page.b(21,BOOK,"揭晓与发奖",()->new Honors(d).one(q));
			if(q.revealed){
				page.b(22,NETHER_STAR,"重播获奖人和大标题",()->{reveal(d,q);menu(d);});
				page.b(23,ENDER_PEARL,"邀请登台",()->new Travel(d).invite(q.winners,podium(),"登台"));
				page.b(24,END_ROD,"星光环绕",()->{fx(d,2,q);menu(d);});
			}
		}
		page.show(d::home);
	}
}
