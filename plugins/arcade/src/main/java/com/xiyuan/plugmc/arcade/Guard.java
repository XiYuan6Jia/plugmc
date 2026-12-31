package com.xiyuan.plugmc.arcade;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.util.Vector;
import com.xiyuan.plugmc.arcade.PumpkinCore.Upgrade;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import static com.xiyuan.plugmc.arcade.Defence.*;
import com.xiyuan.plugmc.arcade.BattleMix.Cue;
import static com.xiyuan.plugmc.arcade.Defence.Breed.*;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.scoreboard.Scoreboard;

/** One synchronous loop. The world contains visual actors only, no vanilla AI or loot. */
final class Guard implements Game {
	private final Arcade plugin;
	Guard(Arcade a){plugin=a;}
	public Info info(){return new Info("gourd_guard","南瓜保卫战","暮色南瓜镇 · 合作塔防",JACK_O_LANTERN,
		"参考 Reddev · Gourd Guard，村庄及关卡由本服原创","守住三条路，合力抵挡怪潮与首领",1,4,"2～4",true);}
	public String reference(){return "https://www.minecraftmaps.com/53096-gourd-guard";}
	public String[] guide(){return new String[]{"全队共享金币 · 禁止队伤","右键铜座建塔，右键塔身升级、出售、查看范围","左键挥剑，右键射弩，远射抬高准星，装填 1.25 秒","右键大南瓜或绿宝石升级团队，受伤用蜂蜜回血","守住核心直到最后一波，每十波出现首领","阵亡五秒后复活 · 点击查看参考作者"};}
	public Option solo(){return new Option("难度",List.of("普通","轻松","困难"));}
	public List<Option> options(){return List.of(new Option("模式",List.of("快速 10 波","标准 20 波","完整 40 波")),solo());}
	public int limitSeconds(){return 7200;}
	public Round prepare(World w,List<UUID> players,Map<String,Integer> settings){
		return new Watch(w,players,new int[]{10,20,40}[settings.get("模式")],settings.get("难度"));
	}
	static final Material[] TOP={TARGET,MAGMA_BLOCK,BLUE_ICE,AMETHYST_BLOCK,OBSIDIAN,EMERALD_BLOCK};
	static final Particle[] FX={Particle.CRIT,Particle.FLAME,Particle.SNOWFLAKE,Particle.ELECTRIC_SPARK,Particle.EXPLOSION,Particle.HAPPY_VILLAGER};
	static final int RELOAD = 25;
	record Bolt(Location pos, Vector velocity, int damage, int expires) {}
	static class Hero {
		Bolt bolt;
		int loadedAt, feedbackUntil;
		String feedback = "";
		int respawn,attack,kills,damage,built,weapon=1,boost;
		Scoreboard old,board;
		final BattleMix mix = new BattleMix();
	}
	static class Gun {
		final Tower type;
		int level=1,frozen;
		double next;
		Gun(Tower type){this.type=type;}
	}
	static class Enemy {
		final Breed breed;
		final int lane,max;
		int hp,burn,ice,skill,attack,phase,ward,flash,labelUntil;
		double step;
		LivingEntity mob;
		Enemy(Breed b,int hp,int lane,double start){
			breed=b;max=hp;this.hp=hp;this.lane=lane;step=start;
		}
	}
	final class Watch extends HarvestTown implements Round {
		final Map<UUID,Hero> team=new LinkedHashMap<>();
		final Map<Point,Gun> towers=new LinkedHashMap<>();
		final Map<UUID,Enemy> actors=new LinkedHashMap<>();
		final Queue<Breed> waveQueue=new ArrayDeque<>();
		final BossBar core=BossBar.bossBar(Component.text("南瓜核心"),1,BossBar.Color.YELLOW,BossBar.Overlay.NOTCHED_10);
		final BossBar boss=BossBar.bossBar(Component.empty(),1,BossBar.Color.PURPLE,BossBar.Overlay.PROGRESS);
		final PumpkinCore tech = new PumpkinCore();
		final int waves,difficulty;
		int max;
		int hp,candy=260,kills,towerDamage,playerDamage,built,bosses,wave,now,next=400,spawnAt,interval;
		int startHP,startKills,earned,serial,end,peak;
		long nanos,maxNanos;
		boolean fighting,victory;
		final Map<UUID,Integer> ranks=new LinkedHashMap<>();
		Watch(World w,List<UUID> players,int waves,int difficulty){
			super(plugin,w);
			this.waves=waves;this.difficulty=difficulty;
			max=hp=1000+100*(players.size()-1);
			candy+=40*(players.size()-1);
			players.forEach(id->team.put(id,new Hero()));
			w.setPVP(false);
			buildTown();
		}
		public Location spawn(UUID id){return at(0,Y,9);}
		public boolean inside(Location l){return Math.abs(l.getX())<37&&l.getZ()>-37&&l.getZ()<31&&l.getY()>=80&&l.getY()<105;}
		public boolean friendly(UUID a,UUID b){return true;}
		public boolean fixedKit(){return true;}
		public boolean takesDamage(){return false;}
		boolean ready(UUID id){
			Hero h=team.get(id);
			return h!=null&&h.respawn==0&&end==0&&a.rooms.active!=null&&a.rooms.active.round==this;
		}
		void each(java.util.function.Consumer<Player> fn){
			for(var id:team.keySet()){var p=Bukkit.getPlayer(id);if(p!=null&&p.getWorld()==w)fn.accept(p);}
		}
		void tell(String text){each(p->p.sendMessage(Component.text(text,GOLD)));}
		void sound(Sound s,float pitch){each(p->p.playSound(p,s,.8f,pitch));}
		void cue(Cue cue, Location source, Sound s, float gain, float pitch) {
			each(p -> team.get(p.getUniqueId()).mix.offer(p, now, cue, source, s, SoundCategory.HOSTILE, gain, pitch));
		}
		void growl(Enemy enemy) {
			var pos = enemy.mob.getLocation();
			each(p -> team.get(p.getUniqueId()).mix.voice(p, now, enemy.breed, pos));
		}
		public void start(){
			sound(Sound.BLOCK_NOTE_BLOCK_PLING, 1.65f);
			each(p->{
				Hero h=team.get(p.getUniqueId());
				h.old=p.getScoreboard();
				h.board=Bukkit.getScoreboardManager().getNewScoreboard();
				var ob=h.board.registerNewObjective("harvest",org.bukkit.scoreboard.Criteria.DUMMY,Component.text("暮色南瓜镇",GOLD));
				ob.setDisplaySlot(org.bukkit.scoreboard.DisplaySlot.SIDEBAR);
				p.setScoreboard(h.board);
				p.showBossBar(core);
				noRegen(p);
				equip(p,h);
			});
			tell("北林、西矿、东农场来袭！右键铜座建塔，团队共享金币。");
			tell("左键剑击 · 右键弩射击 · 指南针就近建塔 · 受伤用蜂蜜回血");
			tell("右键大南瓜或绿宝石，升级铸币、全塔攻速和核心生命。金币仅当局有效。");
		}
		void equip(Player p,Hero h){
			var inv=p.getInventory();
			inv.setItem(0,tool(h.weapon==1?IRON_SWORD:h.weapon==2?DIAMOND_SWORD:NETHERITE_SWORD,"巡夜剑 · "+h.weapon+" 阶",1));
			equipBow(p,h);
			inv.setItem(7,tool(COMPASS,"最近的塔基 · 八格内",1));
			inv.setItem(8,tool(EMERALD,"核心升级与补给",1));
		}
		void noRegen(Player p){
			p.setFoodLevel(17);
			p.setSaturation(0);
			p.setExhaustion(0);
		}
		void equipBow(Player p,Hero h){
			var bow=tool(CROSSBOW,"星火弩 · 右键射击 · "+h.weapon+" 阶",1);
			if(h.loadedAt==0)bow.editMeta(CrossbowMeta.class,m->m.addChargedProjectile(new ItemStack(ARROW)));
			p.getInventory().setItem(1,bow);
		}
		void stopDraw(Player p){
			if(p.hasActiveItem()&&p.getActiveItem().getType()==CROSSBOW)p.clearActiveItem();
		}
		void shoot(Player p,Hero h){
			if(h.loadedAt!=0)return;
			Location eye=p.getEyeLocation().subtract(0,.12,0);
			h.bolt=new Bolt(eye,eye.getDirection().multiply(3.15),12*h.weapon*(h.boost>now?2:1),now+22);
			h.loadedAt=now+RELOAD;
			equipBow(p,h);
			p.setCooldown(CROSSBOW,RELOAD);
			p.playSound(p,Sound.ITEM_CROSSBOW_SHOOT,.65f,1.1f);
			w.spawnParticle(Particle.FLAME,eye.clone().add(eye.getDirection()),5,.07,.07,.07,.02);
			action(p,h);
		}
		void reload(Player p,Hero h){
			int left=h.loadedAt-now;
			if(left<=0){
				stopDraw(p);
				h.loadedAt=0;
				equipBow(p,h);
				p.playSound(p,Sound.ITEM_CROSSBOW_LOADING_END,.5f,1.15f);
				action(p,h);
			}else if(left==RELOAD-1){
				if(p.getInventory().getHeldItemSlot()==1)p.startUsingItem(EquipmentSlot.HAND);
				p.playSound(p,Sound.ITEM_CROSSBOW_LOADING_START,.45f,1);
			}else if(left==12)p.playSound(p,Sound.ITEM_CROSSBOW_LOADING_MIDDLE,.45f,1);
		}
		// Sweep each tick's travel, including empty shots. No vanilla arrows, loot or friendly fire.
		void fly(Hero h){
			Bolt b=h.bolt;
			Location from=b.pos();
			Vector v=b.velocity();
			var hit=w.rayTrace(from,v.clone().normalize(),v.length(),FluidCollisionMode.NEVER,true,.16,
				entity->actors.containsKey(entity.getUniqueId()));
			Location to=hit==null?from.clone().add(v):hit.getHitPosition().toLocation(w);
			trail(from.clone(),to,Particle.FLAME);
			w.spawnParticle(Particle.END_ROD,to,1,0,0,0,0);
			if(hit!=null){
				h.bolt=null;
				if(hit.getHitEntity()!=null)damage(actors.get(hit.getHitEntity().getUniqueId()),b.damage(),h);
				else w.spawnParticle(Particle.CRIT,to,7,.1,.1,.1,.09);
			}else if(now>=b.expires()||!inside(to))h.bolt=null;
			else{
				from.add(v);
				v.multiply(.99);
				v.setY(v.getY()-.05);
			}
		}
		void resetBow(Player p,Hero h){
			h.bolt=null;
			if(h.loadedAt!=0){
				stopDraw(p);
				p.setCooldown(CROSSBOW,0);
				h.loadedAt=0;
			}
		}
		public void release(UUID id){
			Player p=Bukkit.getPlayer(id);
			Hero h=team.get(id);
			if(p==null||h==null)return;
			resetBow(p,h);
			p.hideBossBar(core);p.hideBossBar(boss);
			if(h.old!=null&&p.getScoreboard()==h.board)p.setScoreboard(h.old);
		}
		public void out(UUID id){team.remove(id);}
		public boolean down(Player p){
			if(!ready(p.getUniqueId()))return true;
			Hero h=team.get(p.getUniqueId());
			h.respawn=now+100;
			resetBow(p,h);
			p.closeInventory();
			p.playSound(p,Sound.BLOCK_NOTE_BLOCK_BASS,.75f,.65f);
			p.setGameMode(GameMode.SPECTATOR);
			a.sessions.relocate(p,spawn(p.getUniqueId()));
			return true;
		}
		void hurt(Player p,int amount){
			if(!ready(p.getUniqueId()))return;
			if(p.getHealth()<=amount){down(p);return;}
			p.setHealth(p.getHealth()-amount);
			p.playSound(p,Sound.ENTITY_PLAYER_HURT,.55f,1);
		}
		public boolean interact(Player p,Block b,Material m){
			if(!ready(p.getUniqueId()))return true;
			if(m==CROSSBOW){shoot(p,team.get(p.getUniqueId()));return true;}
			if(b!=null&&Math.abs(b.getX())<=3&&Math.abs(b.getZ())<=3&&b.getY()>=Y&&b.getY()<=89){
				controls(p,p::closeInventory);return true;
			}
			Point site=nearest(b==null?p.getLocation():b.getLocation());
			if(b!=null&&distance(site,b.getLocation())<4&&b.getY()>=80&&b.getY()<88){menu(p,site);return true;}
			if(m==COMPASS){
				site=nearest(p.getLocation());
				if(distance(site,p.getLocation())<=81)menu(p,site);
				else p.sendMessage("请靠近发光的铜座再试");
			}else if(m==EMERALD||b!=null&&b.getZ()==16&&Math.abs(b.getX())<=2)controls(p,p::closeInventory);
			else if(m==HONEY_BOTTLE){
				if(p.getInventory().getHeldItemSlot()==2&&p.getHealth()<20){p.playSound(p,Sound.ITEM_HONEY_BOTTLE_DRINK,.55f,1.25f);p.setHealth(Math.min(20,p.getHealth()+10));p.getInventory().setItem(2,null);}
			}
			return true;
		}
		double distance(Point site,Location l){return Math.pow(site.x()+.5-l.getX(),2)+Math.pow(site.z()+.5-l.getZ(),2);}
		Point nearest(Location l){return SITES.stream().min(Comparator.comparingDouble(pt->distance(pt,l))).orElseThrow();}
		public boolean hit(Player p,Entity target,boolean ranged){
			Hero h=team.get(p.getUniqueId());
			Enemy e=actors.get(target.getUniqueId());
			if(ranged||!ready(p.getUniqueId())||e==null||h.attack>now||target.getLocation().distanceSquared(p.getLocation())>30)return false;
			if(!p.getInventory().getItemInMainHand().getType().name().endsWith("_SWORD"))return false;
			h.attack=now+9;
			p.playSound(p,Sound.ENTITY_PLAYER_ATTACK_SWEEP,.45f,1.18f);
			damage(e,18*h.weapon*(h.boost>now?2:1),h);
			return true;
		}
		boolean buy(Player p,int cost){
			if(!ready(p.getUniqueId())||p.getWorld()!=w)return false;
			if(candy<cost){p.sendMessage("团队金币不足");return false;}
			candy-=cost;
			p.playSound(p,Sound.BLOCK_NOTE_BLOCK_PLING,.6f,1.4f);
			return true;
		}
		public void controls(Player p,Runnable back){
			Hero h=team.get(p.getUniqueId());
			if(!ready(p.getUniqueId()))return;
			int lv=h.weapon;
			var v=new Page("核心与补给 · 团队金币 "+candy);
			if(lv<3)v.button(19,DIAMOND_SWORD,GOLD,"剑与弩升阶 · "+lv*85+" 金币",()->{
				if(h.weapon==lv&&buy(p,lv*85)){h.weapon++;equip(p,h);}controls(p,back);
			},"近战 +18 · 远射 +12");
			v.button(21,HONEY_BOTTLE,YELLOW,"蜂蜜 · 12 金币",()->{
				if(p.getInventory().getItem(2)==null&&buy(p,12))p.getInventory().setItem(2,tool(HONEY_BOTTLE,"右键恢复 10 生命",1));
				p.closeInventory();
			},"最多携带一瓶");
			v.button(23,JACK_O_LANTERN,GOLD,"修复核心 · 50 金币",()->{
				if(hp<max&&buy(p,50))hp=Math.min(max,hp+100);
				controls(p,back);
			},"恢复 100 点 · "+hp+" / "+max);
			v.button(25,BLAZE_POWDER,RED,"个人爆发 · 35 金币",()->{
				if(h.boost<=now&&buy(p,35))h.boost=now+600;
				p.closeInventory();
			},"30 秒双倍伤害 · 不叠加");
			for(Upgrade key:Upgrade.values()){
				int level=tech.level(key);
				boolean full=level==PumpkinCore.LIMIT;
				Material icon=switch(key){
					case YIELD->GOLD_INGOT;
					case SPEED->CLOCK;
					case HASTE->SPECTRAL_ARROW;
					case LIFE->GLISTERING_MELON_SLICE;
				};
				v.button(28+2*key.ordinal(),icon,full?GREEN:GOLD,key.title+" "+level+"/"+PumpkinCore.LIMIT,()->{
					if(tech.upgrade(key,level,cost->buy(p,cost))){
						if(key==Upgrade.LIFE){max+=PumpkinCore.HEALTH;hp+=PumpkinCore.HEALTH;startHP+=PumpkinCore.HEALTH;}
						tell(p.getName()+" 升级了"+key.title+" · "+key.effect(level+1));
						w.spawnParticle(Particle.TOTEM_OF_UNDYING,at(0,88,0),32,1,1,1,.1);
					}
					controls(p,back);
				},"全队共享 · "+key.effect(level),full?"已满级":"下一级 · "+key.effect(level+1),
					full?"本局有效":"升级消耗 "+key.price*(level+1)+" 金币",
					switch(key){
						case LIFE->"上限和当前生命同时增加";
						case HASTE->"所有现有及新建攻击塔生效";
						default->"核心每 "+tech.seconds()+" 秒产 "+tech.amount()+" 金币";
					});
			}
			v.show(p,back);
		}
		void menu(Player p,Point s){
			Gun g=towers.get(s);
			int lv=g==null?0:g.level;
			var v=new Page("防御塔 · 团队金币 "+candy);
			java.util.function.BooleanSupplier valid=()->ready(p.getUniqueId())&&distance(s,p.getLocation())<=81
				&&towers.get(s)==g&&(g==null||lv==g.level);
			if(g==null)for(Tower type:Tower.values()){
				v.button(19+type.ordinal(),TOP[type.ordinal()],GOLD,type.title+" · "+type.price+" 金币",()->{
					if(valid.getAsBoolean()&&buy(p,type.price)){
						towers.put(s,new Gun(type));built++;team.get(p.getUniqueId()).built++;draw(s);
					}
					p.closeInventory();
				},type.stats(1,tech),type.skill);
			}else{
				var type=g.type;
				v.button(4,TOP[type.ordinal()],GOLD,type.title+" · Lv."+lv,null,type.stats(lv,tech),type.skill);
				if(lv<3)v.button(20,ANVIL,GREEN,"升级 · "+type.cost(lv+1)+" 金币",()->{
					if(valid.getAsBoolean()&&buy(p,type.cost(lv+1))){g.level++;draw(s);}
					menu(p,s);
				},type.stats(lv,tech),"升至 "+type.stats(lv+1,tech));
				v.button(22,SPYGLASS,AQUA,"查看范围",()->{
					p.closeInventory();
					if(!valid.getAsBoolean())return;
					for(int i=0;i<60;i++)p.spawnParticle(Particle.END_ROD,at(s.x(),81.4,s.z()).add(Math.sin(i*Math.PI/30)*type.reach(lv),0,
						Math.cos(i*Math.PI/30)*type.reach(lv)),1,0,0,0,0);
				});
				v.button(24,RED_DYE,RED,"出售 · 返还 "+type.sell(lv)+" 金币",()->a.ui.confirm(p,"出售团队防御塔",()->{
					if(valid.getAsBoolean()){towers.remove(s);candy+=type.sell(lv);draw(s);}
				},()->menu(p,s)));
			}
			v.show(p,p::closeInventory);
		}
		void draw(Point s){
			Gun g=towers.get(s);
			box(s.x(),82,s.z(),1,5,1,AIR);
			var label=labels.get(s);
			each(p -> p.playSound(at(s.x(),82,s.z()),g==null?Sound.BLOCK_CHAIN_BREAK:Sound.BLOCK_ANVIL_USE,
				SoundCategory.BLOCKS,.42f,g==null?1.2f:.8f+.2f*g.level));
			if(g==null){label.teleport(at(s.x(),82.5,s.z()));label.text(Component.text("右键建塔",GOLD));return;}
			box(s.x(),82,s.z(),1,g.level,1,g.level==1?TUFF_BRICKS:g.level==2?POLISHED_BLACKSTONE_BRICKS:GOLD_BLOCK);
			set(s.x(),82+g.level,s.z(),TOP[g.type.ordinal()]);
			label.teleport(at(s.x(),83.4+g.level,s.z()));
			label.text(Component.text(g.type.title+" · "+g.level,GOLD));
		}
		void spawnEnemy(Breed b,int lane,double step){
			if(actors.size()>=48)return;
			var e=new Enemy(b,health(b,wave,team.size(),difficulty),lane,step);
			e.skill=now+120;
			create(e);
			actors.put(e.mob.getUniqueId(),e);
			peak=Math.max(peak,actors.size());
			growl(e);
			if(b.boss()){
				tell("首领登场 · "+b.title);
				sound(Sound.ENTITY_WITHER_SPAWN,.8f);
				each(p->p.showBossBar(boss));
			}
		}
		Location pos(Enemy e){
			var path=lanes.get(e.lane);
			int i=Math.min((int)e.step,path.size()-2);
			double f=Math.min(1,e.step-i);
			Point p=path.get(i),q=path.get(i+1);
			return at(p.x(),Y+(e.breed==MIST?.7:0),p.z()).add((q.x()-p.x())*f,0,(q.z()-p.z())*f)
				.setDirection(new org.bukkit.util.Vector(q.x()-p.x(),0,q.z()-p.z()));
		}
		void create(Enemy e){
			EntityType model=switch(e.breed){
				case BONE->EntityType.SKELETON;
				case RUSH->EntityType.SPIDER;
				case IRON->EntityType.HUSK;
				case MIST->EntityType.VEX;
				case HEX,ICE->EntityType.WITCH;
				case SPLIT,TINY->EntityType.SLIME;
				case ROOT->EntityType.IRON_GOLEM;
				case KING->EntityType.RAVAGER;
				default->EntityType.ZOMBIE;
			};
			e.mob=(LivingEntity)w.spawnEntity(pos(e),model);
			e.mob.setAI(false);
			e.mob.setPersistent(false);
			e.mob.setRemoveWhenFarAway(false);
			e.mob.setGravity(false);
			e.mob.setCollidable(false);
			// No vanilla AI, damage or loot. BattleMix supplies bounded, positional voices instead.
			e.mob.setSilent(true);
			if(e.mob instanceof Slime s)s.setSize(e.breed==TINY?1:2);
			if(e.mob instanceof Zombie z){z.setAdult();z.getEquipment().setHelmet(new ItemStack(e.breed==IRON?IRON_HELMET:e.breed==BOOM?JACK_O_LANTERN:CARVED_PUMPKIN));}
			if(e.breed.boss())e.mob.getAttribute(org.bukkit.attribute.Attribute.SCALE).setBaseValue(e.breed==SMASH?2:1.35);
			e.mob.customName(Component.text(e.breed.title,e.breed.boss()?GOLD:RED));
			e.mob.setCustomNameVisible(e.breed.boss());
		}
		void trail(Location from,Location to,Particle fx){
			var step=to.toVector().subtract(from.toVector()).multiply(.2);
			for(int i=0;i<5;i++)w.spawnParticle(fx,from.add(step),1,0,0,0,0);
		}
		void damage(Enemy e,int amount,Hero h){
			if(e.hp<=0||end!=0)return;
			int dealt=Math.min(e.hp,Math.max(1,amount*(100-e.breed.armor-(e.ward>now?20:0))/100));
			e.hp-=dealt;
			if(h==null)towerDamage+=dealt;
			else{h.damage+=dealt;playerDamage+=dealt;}
			var l=e.mob.getLocation().add(0,1,0);
			if(h!=null){
				h.feedback=(e.hp==0?"击杀 ":"命中 ")+e.breed.title+" −"+dealt;
				h.feedbackUntil=now+20;
				each(p->{
					if(team.get(p.getUniqueId())!=h)return;
					p.playSound(p,Sound.ENTITY_ARROW_HIT_PLAYER,.5f,e.hp==0?1.8f:1.15f);
					action(p,h);
				});
			}
			if(e.flash<=now||h!=null||e.hp==0){
				e.flash=now+5;
				e.mob.playHurtAnimation(0);
				if(e.hp>0){
					e.labelUntil=now+14;
					e.mob.customName(Component.text(e.breed.title+" ",GOLD)
						.append(Component.text("−"+dealt+" ",RED)).append(Component.text(e.hp+" / "+e.max,WHITE)));
					e.mob.setCustomNameVisible(true);
				}
				w.spawnParticle(Particle.DAMAGE_INDICATOR,l,3,.2,.25,.2,.05);
				w.spawnParticle(Particle.CRIT,l,e.hp==0?12:5,.2,.25,.2,.08);
			}
			if(e.hp>0){
				if(h!=null)cue(Cue.HURT,l,e.mob.getHurtSound(),.43f,1.07f);
				return;
			}
			cue(Cue.DEATH,l,e.mob.getDeathSound(),.48f,1);
			actors.remove(e.mob.getUniqueId());
			e.mob.remove();
			kills++;
			if(h!=null)h.kills++;
			earn(e.breed.sugar);
			if(e.breed==SPLIT)for(int i=0;i<2;i++)spawnEnemy(TINY,e.lane,Math.max(0,e.step-i));
			if(e.breed.boss()){
				bosses++;
				each(p->p.hideBossBar(boss));
				tell("击败 "+e.breed.title+" · 全队获得 "+e.breed.sugar+" 金币");
				sound(Sound.UI_TOAST_CHALLENGE_COMPLETE,1.3f);
				w.spawnParticle(Particle.FIREWORK,l,35,1,1,1,.12);
			}
		}
		void earn(int n){earned+=n;candy+=n;}
		void fire(Point site,Gun g,List<Enemy> targets){
			if(g.frozen>now||g.type==Tower.AURA){
				if(now%20==0)w.spawnParticle(g.frozen>now?Particle.SNOWFLAKE:Particle.HAPPY_VILLAGER,
					at(site.x(),83+g.level,site.z()),6,.5,.35,.5,.02);
				return;
			}
			if(g.next>now)return;
			int radius=g.type.reach(g.level);
			Enemy target=null;
			for(var e:targets)if(e.hp>0&&distance(site,e.mob.getLocation())<=radius*radius){target=e;break;}
			if(target==null)return;
			// Carry fractional ticks between shots, without banking idle time.
			g.next=(now-g.next<2?g.next:now)+tech.interval(g.type.ticks(g.level));
			int aura=0;
			Point support=null;
			for(var pair:towers.entrySet()){
				Gun other=pair.getValue();
				if(other.type==Tower.AURA && other.frozen<=now && other.level>aura
						&& site.distance(pair.getKey())<=Math.pow(other.type.reach(other.level),2)){
					aura=other.level;
					support=pair.getKey();
				}
			}
			int hit=g.type.power(g.level)*(100+aura*15)/100;
			var impact=target.mob.getLocation().add(0,1,0);
			var fx=FX[g.type.ordinal()];
			var muzzle=at(site.x(),83+g.level,site.z());
			var blessing=support==null?null:at(support.x(),83+aura,support.z());
			each(p -> {
				var mix=team.get(p.getUniqueId()).mix;
				mix.tower(p,now,g.type,muzzle,impact);
				if(blessing!=null)mix.tower(p,now,Tower.AURA,blessing,impact);
			});
			trail(muzzle,impact,g.type==Tower.BOMB?Particle.SMOKE:fx);
			if(g.type==Tower.BOMB)w.spawnParticle(fx,impact,1);
			int n=0;
			for(Enemy e:targets){
				if(e.hp<=0)continue;
				var l=e.mob.getLocation().add(0,1,0);
				if(l.distanceSquared(impact)>switch(g.type){case BOW->0;case BOMB->16;case ARC->36;default->9;})continue;
				if(g.type==Tower.ARC)trail(impact.clone(),l,fx);
				if(g.type==Tower.FIRE)e.burn=now+60;
				if(g.type==Tower.FROST)e.ice=now+40;
				damage(e,hit,null);
				if(++n>=(g.type==Tower.BOW?1:g.type==Tower.ARC?4:12))break;
			}
		}
		void skill(Enemy e){
			Breed b=e.breed;
			Location center=e.mob.getLocation();
			if(b.boss()){
				boss.name(Component.text(b.title+" · "+e.hp+" / "+e.max));
				boss.progress((float)e.hp/e.max);
				if(b==KING) {
					int phase=e.hp*3>2*e.max?0:e.hp*3>e.max?1:2;
					if(phase>e.phase){e.phase=phase;tell("永夜南瓜王 · 第 "+(phase+1)+" 形态！攻势加快");}
					b=new Breed[]{SMASH,ROOT,Breed.ICE}[phase];
				}
			}
			if(b==HEX&&now%20==0)for(Enemy ally:actors.values())
				if(center.distanceSquared(ally.mob.getLocation())<36)ally.ward=now+25;
			if(!b.boss())return;
			if(now==e.skill-40){
				tell("两秒后 · "+(b==Breed.ICE?"冰封附近塔基":b==ROOT?"召唤林地援军":"重击周围六格，快远离！"));
				w.spawnParticle(Particle.FLAME,center,26,2,.3,2,.04);
				sound(Sound.BLOCK_ANVIL_LAND,.7f);
			}
			if(now<e.skill)return;
			e.skill=now+180-20*e.phase;
			sound(b==ROOT?Sound.ENTITY_EVOKER_CAST_SPELL:b==Breed.ICE?Sound.BLOCK_GLASS_BREAK:Sound.ENTITY_RAVAGER_ROAR,
				b==Breed.ICE?1.45f:.82f);
			if(b==ROOT){
				for(int i=0;i<3;i++)spawnEnemy(WALK,i,4);
				w.spawnParticle(Particle.HAPPY_VILLAGER,center,30,2,1,2);
			}else if(b==Breed.ICE){
				towers.entrySet().stream().sorted(Comparator.comparingDouble(k->distance(k.getKey(),center))).limit(3).forEach(k->{
					k.getValue().frozen=now+80;
					w.spawnParticle(Particle.SNOWFLAKE,at(k.getKey().x(),84,k.getKey().z()),35,.7,1,.7);
				});
			}else {
				each(p->{if(p.getLocation().distanceSquared(center)<36)hurt(p,9);});
				w.spawnParticle(Particle.EXPLOSION,center,4,2,.2,2);
			}
		}
		void move(Enemy e){
			if(e.hp<=0||end!=0)return;
			if(!e.mob.isValid()){
				actors.remove(e.mob.getUniqueId());create(e);actors.put(e.mob.getUniqueId(),e);
			}
			if(e.labelUntil>0&&now>=e.labelUntil){
				e.labelUntil=0;
				e.mob.customName(Component.text(e.breed.title,e.breed.boss()?GOLD:RED));
				e.mob.setCustomNameVisible(e.breed.boss());
			}
			if(now%20==0&&e.burn>now)damage(e,5,null);
			if(e.hp<=0)return;
			skill(e);
			e.step+=e.breed.speed*.1*(e.ice>now?.55:1)*(1+.14*e.phase);
			if(e.breed==MIST&&now%60==0)e.step+=1.5;
			if(e.step>=lanes.get(e.lane).size()-1){
				if(!e.breed.boss()){
					actors.remove(e.mob.getUniqueId());
					e.mob.remove();
				}
				// A boss keeps attacking until slain. Reaching the final tile cannot count as a kill.
				if(e.breed.boss()){
					e.step=lanes.get(e.lane).size()-5;
					tell(e.breed.title+" 正在撞击核心，集中火力！");
				}
				if(e.breed==BOOM){
					w.spawnParticle(Particle.EXPLOSION,pos(e),3);
					each(p->{if(p.getLocation().distanceSquared(pos(e))<=36)hurt(p,7);});
				}
				int before=hp;
				hp=Math.max(0,hp-e.breed.leak);
				cue(Cue.BREACH,at(0,84,0),e.breed==BOOM?Sound.ENTITY_GENERIC_EXPLODE:Sound.BLOCK_WOOD_BREAK,.87f,.7f);
				w.spawnParticle(Particle.FLAME,at(0,85,0),32,2,2,2,.06);
				if(before>max/4&&hp<=max/4&&hp>0){
					sound(Sound.BLOCK_ANVIL_LAND,.55f);
					tell("核心不足四分之一，右键绿宝石修复！");
				}
				if(hp==0)finish(false);
				return;
			}
			// Re-project on the path every 2 ticks, even after entity displacement.
			Location loc=pos(e);
			if(!e.mob.teleport(loc))throw new IllegalStateException("怪物路线受阻");
			if(now>=e.attack)for(UUID id:team.keySet()){
				Player p=Bukkit.getPlayer(id);
				if(p==null||!ready(id))continue;
				boolean ranged=e.breed==Breed.BONE;
				if(p.getLocation().distanceSquared(loc)>(ranged?64:4))continue;
				cue(Cue.ATTACK,loc,ranged?Sound.ENTITY_SKELETON_SHOOT:Sound.ENTITY_PLAYER_ATTACK_STRONG,.60f,.86f);
				if(ranged)trail(loc.clone().add(0,1,0),p.getEyeLocation(),Particle.SMOKE);
				hurt(p,ranged?2:3);
				e.attack=now+50;break;
			}
		}
		void startWave(){
			fighting=true;
			startHP=hp;startKills=kills;earned=0;
			wave++;
			waveQueue.addAll(Defence.wave(wave,team.size()));
			interval=Math.max(8,680/waveQueue.size());
			spawnAt=now;
			tell("第 "+wave+" / "+waves+" 波 · "+waveQueue.size()+" 名来敌"+(wave%10==0?" · 首领来袭！":""));
			sound(Sound.BLOCK_BELL_USE,1);
		}
		void finish(boolean win){
			if(end!=0)return;
			end=now+100;
			victory=win;
			sound(win?Sound.ENTITY_PLAYER_LEVELUP:Sound.ENTITY_GENERIC_EXPLODE,1);
			tell((win?"守住了南瓜镇！":"灯芯熄灭")+" · "+wave+" 波 · "+now/20+" 秒 · 核心 "+hp+
				"\n团队击杀 "+kills+" · 首领 "+bosses+" · 建塔 "+built+" · 塔伤 "+towerDamage+" · 直接伤害 "+playerDamage);
			team.forEach((id,h)->tell(Bukkit.getOfflinePlayer(id).getName()+" · 击杀 "+h.kills+" · 建塔 "+h.built+" · 伤害 "+h.damage));
			a.getLogger().info("暮色南瓜镇 wave="+wave+" victory="+win+" core="+hp+" kills="+kills+" towers="+built+
				" boss="+bosses+" towerDamage="+towerDamage+" direct="+playerDamage);
		}
		void action(Player p,Hero h){
			String status=fighting?"剩余 "+(actors.size()+waveQueue.size())+" 只":"准备 "+((next-now+19)/20)+" 秒";
			if(h.feedbackUntil>now)status=h.feedback;
			if(h.loadedAt>now){
				int n=10-(h.loadedAt-now)*10/RELOAD;
				status+=" · 装填 "+"▰".repeat(n)+"▱".repeat(10-n);
			}else if(p.getInventory().getHeldItemSlot()==1)status+=" · 弩已就绪";
			p.sendActionBar(Component.text(end>0?"战斗结束":h.respawn>now?"复活 "+((h.respawn-now+19)/20)+" 秒":
				status+" · 金币 "+candy+" · 塔 "+towers.size(),h.feedbackUntil>now?GREEN:GOLD));
		}
		void hud(){
			core.name(Component.text("南瓜核心 "+hp+" / "+max+" · 第 "+wave+"/"+waves+" 波"));
			core.progress((float)hp/max);
			core.color(hp<=max/4?BossBar.Color.RED:BossBar.Color.YELLOW);
			each(p->{
				Hero h=team.get(p.getUniqueId());
				noRegen(p);
				if(h.respawn>0&&now>=h.respawn){
					h.respawn=0;
					a.sessions.relocate(p,spawn(p.getUniqueId()));
					p.setGameMode(GameMode.SURVIVAL);
					p.playSound(p,Sound.BLOCK_BEACON_ACTIVATE,.55f,1.4f);
					equipBow(p,h);
					p.setHealth(20);
				}
				action(p,h);
				if(now%20==0&&p.getScoreboard()==h.board){
					var ob=h.board.getObjective("harvest");
					ob.getScore("波次").setScore(wave);
					ob.getScore("核心").setScore(hp);
					ob.getScore("金币").setScore(candy);
					ob.getScore("每次产金").setScore(tech.amount());
					ob.getScore("产金间隔(秒)").setScore(tech.seconds());
					ob.getScore("我的击杀").setScore(h.kills);
					ob.getScore("我的伤害").setScore(h.damage);
				}
			});
		}
		public void tick(int tick){
			now=tick;
			if(end==0)each(p->{
				Hero h=team.get(p.getUniqueId());
				if(h.bolt!=null)fly(h);
				if(h.loadedAt>0){
					reload(p,h);
					if(now%2==0&&now%10!=0&&h.loadedAt>0)action(p,h);
				}
			});
			if(now%2!=0)return;
			long before=System.nanoTime();
			if(end>0){
				if(now%8==0){
					w.spawnParticle(victory?Particle.FIREWORK:Particle.LARGE_SMOKE,at(0,87,0),30,2,2,2,.18);
					if(!victory&&end-now<64)box(-3,81+(end-now)/8,-3,7,1,7,AIR);
				}
				if(now>=end)team.keySet().forEach(id->ranks.put(id,victory?1:0));
			}else{
				int coins=tech.pay(now);
				if(coins>0){
					earn(coins);
					w.spawnParticle(Particle.WAX_OFF,at(0,88,0),14,1.6,.6,1.6,.04);
				}
				if(!fighting && next>now && next-now<=60 && (next-now)%20==0)
					each(p->Rooms.countdown(p,(next-now)/20));
				if(!fighting&&now>=next)startWave();
				if(fighting){
					if(now>=spawnAt&&!waveQueue.isEmpty()&&actors.size()<48){
						spawnEnemy(waveQueue.remove(),serial++%3,0);
						spawnAt=now+interval;
					}
					var targets=new ArrayList<>(actors.values());
					for(Enemy e:targets){
						move(e);
						if(now%60==0 && end==0 && e.hp>0 && e.mob.isValid())growl(e);
					}
					if(end==0){
						targets.sort(Comparator.comparingDouble(e->lanes.get(e.lane).size()-e.step));
						towers.forEach((s,g)->fire(s,g,targets));
						if(waveQueue.isEmpty()&&actors.isEmpty()){
							earn(35+wave);
							tell("第 "+wave+" 波守住 · 击杀 "+(kills-startKills)+" · 获得 "+earned+" 金币 · 核心净损失 "+Math.max(0,startHP-hp));
							fighting=false;
							if(wave==waves)finish(true);
							else {sound(Sound.BLOCK_NOTE_BLOCK_BELL,1.28f);next=now+400;tell("20 秒后下一波，抓紧补给");}
						}
					}
				}
			}
			if(end==0)each(p->team.get(p.getUniqueId()).mix.flush(p,now));
			if(now%10==0)hud();
			long dt=System.nanoTime()-before;
			nanos+=dt;maxNanos=Math.max(maxNanos,dt);
		}
		public Map<UUID,Integer> result(){return ranks;}
		public boolean won(UUID id){return victory&&ranks.containsKey(id);}
		public String summary(UUID id){return (victory?"全队通关":"防线失守")+" · 第 "+wave+" 波";}
		public Map<String,Long> metrics(UUID id){
			var h=team.get(id);
			Map<String,Long> m=new HashMap<>();
			m.put("max.最高波次",(long)wave);
			m.put("击杀",(long)h.kills);m.put("建塔",(long)h.built);m.put("直接伤害",(long)h.damage);
			if(victory){
				String mode=waves+"波 · "+solo().choices().get(difficulty);
				m.put(mode+" 通关",1L);m.put("min."+mode+" 最快秒数",(long)now/20);
			}
			return m;
		}
		@Override public void close(){
			actors.values().forEach(e->e.mob.remove());
			actors.clear();
			super.close();
			a.getLogger().info("暮色南瓜镇 ticks="+now+" peak="+peak+" loopMeanUs="+nanos/Math.max(1,now/2)/1000+" loopMaxUs="+maxNanos/1000);
		}
	}
}
