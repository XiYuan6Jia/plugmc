package com.xiyuan.plugmc.arcade;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;

import java.io.IOException;
import org.bukkit.block.data.BlockData;
import static com.xiyuan.plugmc.arcade.Blueprints.*;

final class Builders implements Game {
	private final Arcade a;
	private final List<Plan> plans;
	private final List<String> themes=new ArrayList<>(List.of("全部"));
	private final List<String> pick=new ArrayList<>(List.of("随机"));
	Builders(Arcade a) throws IOException {
		this.a=a;
		plans=Blueprints.load(a);
		for (Plan q:plans) {
			if (!themes.contains(q.theme())) themes.add(q.theme());
			pick.add(q.name());
		}
		a.getLogger().info("天空工坊 · 题库 "+plans.size());
	}
	public Info info(){return new Info("builders","极速建造","天空工坊 · 记忆与手速",BRICKS,
		"参考 FeelsBatMan2137 · Speed Builders，场景与题库由本服原创","记住样板，在彩边内复原 · 单人练习或多人竞技",1,8,"3～6",false);}
	public String reference(){return "https://www.minecraftmaps.com/52860-speed-builders";}
	public String[] guide(){return new String[]{"金色箭头朝北 · 先观察再动手","左键快速拆除，玻璃可垫脚，完工前拆掉","右键第九格提交、撤回或清空","正确数 ÷（目标数＋多余数），同分比用时","单人练习不计胜场 · 点击查看参考作者"};}
	public Option solo(){return new Option("难度",List.of("随机关卡","简单","普通","困难","专家"));}
	public List<Option> options(){return List.of(
		new Option("赛制",List.of("积分赛","淘汰赛")),new Option("轮数",List.of("5轮","1轮","3轮","7轮")),
		solo(),new Option("主题",themes),new Option("观察",List.of("按题目","10秒","15秒","20秒")),
		new Option("建造",List.of("按题目","45秒","60秒","90秒","120秒")),
		new Option("飞行",List.of("开启","关闭")),new Option("状态",List.of("检查方向与形态","仅材料")),
		new Option("提示",List.of("允许","关闭")),new Option("跨年",List.of("包含","排除")),
		new Option("单人选题",pick));}
	List<Plan> pool(int n,Map<String,Integer> opt) {
		int choice=opt.get("单人选题"),d=opt.get("难度"),theme=opt.get("主题");
		if (n==1 && choice>0) return List.of(plans.get(choice-1));
		return plans.stream().filter(q->(d==0||q.level()==d)&&(theme==0||themes.get(theme).equals(q.theme()))
			&&(opt.get("跨年")==0||!q.theme().equals("跨年"))).toList();
	}
	public String validate(int n,Map<String,Integer> opt) {
		return pool(n,opt).isEmpty()?"没有匹配的题目，请放宽主题或难度":"";
	}
	public Round prepare(World w,List<UUID> ids,Map<String,Integer> opt){return new Match(w,ids,opt);}

	record Pad(int x,int z,Material color) {}
	static final Pad CENTER=new Pad(0,0,GOLD_BLOCK);
	static final Material[] COLORS={RED_CONCRETE,ORANGE_CONCRETE,YELLOW_CONCRETE,LIME_CONCRETE,
		CYAN_CONCRETE,BLUE_CONCRETE,PURPLE_CONCRETE,PINK_CONCRETE};
	static final Color[] MARK={Color.LIME,Color.RED,Color.YELLOW,Color.AQUA};
	enum Stage { WATCH, BUILD, REVIEW, PODIUM }
	static class Entry {
		Pad pad;
		int time=-1,points,number,sum,best,perfect,fastest=Integer.MAX_VALUE;
		BuildScore last;
		boolean gone,watching;
		Map<Cell,Integer> marks=new LinkedHashMap<>();
		Entry(Pad pad){this.pad=pad;}
	}
	final class Match extends Arena implements Round {
		final Map<UUID,Entry> people=new LinkedHashMap<>();
		final Map<UUID,Integer> ranks=new LinkedHashMap<>();
		final Map<String,Integer> opt;
		final boolean knockout,solo,flight;
		final int rounds;
		final List<Plan> pool,deck=new ArrayList<>();
		final List<TextDisplay> clocks=new ArrayList<>();
		Stage stage;
		Plan q;
		int now,until,number,start;
		boolean done;
		Match(World w,List<UUID> ids,Map<String,Integer> options){
			super(Builders.this.a,w);
			opt=options;
			solo=ids.size()==1;
			flight=opt.get("飞行")==0;
			knockout=!solo&&opt.get("赛制")==1;
			rounds=knockout?ids.size()-1:new int[]{5,1,3,7}[opt.get("轮数")];
			pool=pool(ids.size(),opt);
			w.setTime(2000);
			for(int i=0;i<ids.size();i++){
				double t=Math.PI*2*i/ids.size();
				Pad pad=new Pad((int)Math.round(36*Math.sin(t)),(int)Math.round(36*Math.cos(t)),COLORS[i]);
				people.put(ids.get(i),new Entry(pad));
				platform(pad);
				clocks.add(sign(pad.x,104,pad.z-8,"天空工坊"));
			}
			platform(CENTER);
			for(int i=-1;i<=1;i++) {
				int h=i==0?3:i<0?2:1;
				box(3*i-1,98,11,3,h,3,i==0?GOLD_BLOCK:i<0?IRON_BLOCK:CUT_COPPER);
			}
			box(-7,97,9,15,1,6,SMOOTH_QUARTZ);
			for(int x:new int[]{-10,10}) for(int z:new int[]{-10,10}) {
				box(x-1,93,z-1,3,19,3,CUT_COPPER);
				for(int y:new int[]{96,101,111}) box(x-2,y,z-2,5,1,5,DARK_PRISMARINE);
				box(x,112,z,1,4,1,SEA_LANTERN);
				set(x,116,z,LIGHTNING_ROD);
			}
			// Copper clock arch, glass observation ring and hanging engine.
			for(int i=0;i<144;i++) {
				double t=i*Math.PI/72;
				int x=(int)Math.round(14*Math.sin(t)),z=(int)Math.round(14*Math.cos(t));
				box(x-1,110,z-1,3,1,3,LIGHT_BLUE_STAINED_GLASS);
				set(x,109,z,i%6==0?SEA_LANTERN:CUT_COPPER);
				set((int)Math.round(7*Math.sin(t)),109+(int)Math.round(7*Math.cos(t)),-10,i%12==0?GOLD_BLOCK:WAXED_COPPER_BLOCK);
			}
			box(0,109,-10,1,5,1,SEA_LANTERN);
			box(0,109,-10,4,1,1,SEA_LANTERN);
			sign(0,103,11,"天空工坊 · 荣誉阶梯");
		}
		void platform(Pad p) {
			for(int i=-9;i<=9;i++) for(int j=-9;j<=9;j++){
				int r=Math.max(Math.abs(i),Math.abs(j));
				if(Math.abs(i)+Math.abs(j)>15) continue;
				set(p.x+i,97,p.z+j,r==9?p.color:r==8?DARK_PRISMARINE:
					i==0&&j==0?SEA_LANTERN:(i+j)%2==0?SMOOTH_QUARTZ:WHITE_CONCRETE);
				if(r==8||r==5||r==2) set(p.x+i,94+r/3,p.z+j,r==2?SEA_LANTERN:CUT_COPPER);
			}
			for(int s:new int[]{-1,1}) for(int d:new int[]{-1,1}) {
				box(p.x+s*7,93,p.z+d*7,1,5,1,CHISELED_COPPER);
				set(p.x+s*7,98,p.z+d*7,SEA_LANTERN);
			}
			for(int i:new int[]{-1,1}){
				box(p.x+8*i,92,p.z,1,5,1,CUT_COPPER);
				box(p.x+8*i,90,p.z,1,2,1,SEA_LANTERN);
				set(p.x+8*i,89,p.z,LIGHTNING_ROD);
				box(p.x+6*i,98,p.z-7,1,5,1,DARK_PRISMARINE);
				box(p.x+6*i-(i<0?2:0),102,p.z-7,3,1,1,p.color);
				set(p.x+8*i,101,p.z-7,SEA_LANTERN);
			}
			box(p.x,97,p.z+6,1,1,3,GOLD_BLOCK);
			for(int i:new int[]{-1,1}) set(p.x+i,97,p.z+7,GOLD_BLOCK);
		}
		public Location spawn(UUID id){Pad p=people.get(id).pad;return at(p.x,98,p.z+8);}
		Block block(Pad p,Cell c){return w.getBlockAt(p.x+c.x(),98+c.y(),p.z+c.z());}
		void paint(Pad p,boolean answer) {
			for(int x=-5;x<=5;x++) for(int z=-5;z<=5;z++){
				int r=Math.max(Math.abs(x),Math.abs(z));
				set(p.x+x,97,p.z+z,r>q.radius()?LIGHT_GRAY_CONCRETE:r==q.radius()?p.color:
					r==0?SEA_LANTERN:(x+z)%2==0?WHITE_CONCRETE:SMOOTH_QUARTZ);
				box(p.x+x,98,p.z+z,1,11,1,AIR);
			}
			if(answer) q.cells().forEach((c,data)->block(p,c).setBlockData(data,false));
		}
		public boolean practice(){return solo;}
		public boolean won(UUID id){return !solo && !people.get(id).gone && people.get(id).sum>0 && ranks.getOrDefault(id,0)==1;}
		public boolean takesDamage(){return false;}
		public boolean fixedKit(){return true;}
		public boolean down(Player p){a.sessions.relocate(p,spawn(p.getUniqueId()));return true;}
		public boolean inside(Player p,Location l){
			var e=people.get(p.getUniqueId());
			if(l.getY()<97||l.getY()>118) return false;
			if(stage==Stage.PODIUM||e.watching) return Math.abs(l.getX())<=52&&Math.abs(l.getZ())<=52;
			return Math.abs(l.getX()-e.pad.x-.5)<8.9&&Math.abs(l.getZ()-e.pad.z-.5)<8.9;
		}
		boolean active(Entry e){return !e.gone&&!e.watching;}
		List<UUID> alive(){return people.keySet().stream().filter(id->active(people.get(id))).toList();}
		public boolean editable(Player p,Location l){
			var e=people.get(p.getUniqueId());
			return stage==Stage.BUILD&&active(e)&&e.time<0&&l.getWorld()==w&&l.getBlockY()>=98
				&&l.getBlockY()<=98+2*q.radius()&&Math.abs(l.getBlockX()-e.pad.x)<=q.radius()
				&&Math.abs(l.getBlockZ()-e.pad.z)<=q.radius();
		}
		public boolean usable(Player p,Material m){
			return stage==Stage.BUILD&&(m==GLASS||q.kit().containsKey(m));
		}
		public boolean quickBreak(Player p,Block b){
			if (!editable(p,b.getLocation())||b.isEmpty()) return false;
			Material m=b.getType();
			int count=b.getBlockData() instanceof org.bukkit.block.data.type.Slab s&&s.getType()==org.bukkit.block.data.type.Slab.Type.DOUBLE?2:1;
			var sounds = b.getBlockData().getSoundGroup();
			b.setType(AIR,false);
			p.playSound(b.getLocation(),sounds.getBreakSound(),SoundCategory.BLOCKS,.48f,sounds.getPitch());
			p.getInventory().addItem(item(m,count));
			return true;
		}
		ItemStack item(Material m,int count){
			var stack=new ItemStack(m,count);
			stack.editMeta(meta->meta.getPersistentDataContainer().set(new NamespacedKey(a,"temporary"),org.bukkit.persistence.PersistentDataType.BYTE,(byte)1));
			return stack;
		}
		void kit(Player p){
			p.getInventory().clear();
			q.kit().forEach((m,n)->p.getInventory().addItem(item(m,n)));
			p.getInventory().setItem(7,item(GLASS,64));
			p.getInventory().setItem(8,tool(NETHER_STAR,"提交 / 撤回 / 重建",1));
		}
		public boolean interact(Player p,Block b,Material m){
			if(m!=NETHER_STAR) return false;
			controls(p,p::closeInventory);
			return true;
		}
		public void controls(Player p,Runnable back) {
			Entry e=people.get(p.getUniqueId());
			if(stage!=Stage.BUILD||!active(e)){p.sendMessage("仅建造阶段可提交");return;}
			int round=number;
			java.util.function.BooleanSupplier ok=()->stage==Stage.BUILD&&round==number&&active(e)&&p.getWorld()==w;
			var page=new Page("天空工坊 · "+q.name());
			page.button(20,EMERALD,GREEN,e.time<0?"完成并锁定":"撤回继续修改",()->{
				if(ok.getAsBoolean()){
					e.time=e.time<0?now-start:-1;
					p.playSound(p,Sound.BLOCK_WOODEN_BUTTON_CLICK_ON,.7f,e.time<0?.7f:1.5f);
				}
				p.closeInventory();
			},"全员提交后立刻评分");
			if(e.time<0) page.button(24,TNT,RED,"清空重建",()->a.ui.confirm(p,"清空本轮作品",()->{
				if(ok.getAsBoolean()&&e.time<0){a.sessions.relocate(p,spawn(p.getUniqueId()));paint(e.pad,false);kit(p);p.playSound(p,Sound.ENTITY_BREEZE_SHOOT,.5f,1.6f);}
			},()->controls(p,back)));
			if(opt.get("提示")==0) page.button(31,GLOWSTONE_DUST,YELLOW,"提示缺失位置",()->{
				if(ok.getAsBoolean()){
					p.playSound(p,Sound.BLOCK_AMETHYST_BLOCK_CHIME,.6f,1.5f);
					q.cells().keySet().stream().filter(c->block(e.pad,c).isEmpty()).limit(5).forEach(c->dot(p,e,c,2));
				}
				p.closeInventory();
			});
			page.show(p,back);
		}
		public void start(){next();}
		void next() {
			number++;
			if(deck.isEmpty()){deck.addAll(pool);Collections.shuffle(deck);}
			q=deck.removeLast();
			stage=Stage.WATCH;
			until=now+20*new int[]{q.watch(),10,15,20}[opt.get("观察")];
			paint(CENTER,true);
			for(UUID id:alive()){
				Entry e=people.get(id);
				e.time=-1;
				Player p=Bukkit.getPlayer(id);
				p.closeInventory();
				p.setAllowFlight(flight);
				p.getInventory().clear();
				a.sessions.relocate(p,spawn(id));
				paint(e.pad,true);
				p.sendMessage("观察 "+q.name()+" · 金色箭头朝北，中心灯为原点。彩色边线可以放方块。");
				p.playSound(p,Sound.BLOCK_NOTE_BLOCK_CHIME,1,1);
			}
		}
		void build(){
			stage=Stage.BUILD;
			start=now;
			until=now+20*new int[]{q.build(),45,60,90,120}[opt.get("建造")];
			paint(CENTER,false);
			for(UUID id:alive()){
				Player p=Bukkit.getPlayer(id);
				paint(people.get(id).pad,false);
				kit(p);
				p.sendMessage("开始复原 · 左键拆除，玻璃垫脚，右键星星提交。");
				p.playSound(p,Sound.BLOCK_NOTE_BLOCK_PLING,1,2);
			}
		}
		String value(BlockData b){return b==null?null:opt.get("状态")==0?b.getAsString():b.getMaterial().name();}
		void dot(Player p,Entry e,Cell c,int kind){
			p.spawnParticle(Particle.DUST,block(e.pad,c).getLocation().add(.5,.95,.5),4,.33,.18,.33,
				new Particle.DustOptions(MARK[kind],1.2f));
		}
		void score(){
			stage=Stage.REVIEW;
			until=now+160;
			paint(CENTER,true);
			var order=new ArrayList<>(alive());
			for(UUID id:order){
				var e=people.get(id);
				var counter=new BuildScore.Count();
				e.marks.clear();
				int r=q.radius();
				for(int x=-r;x<=r;x++) for(int z=-r;z<=r;z++) for(int y=0;y<=2*r;y++){
					var c=new Cell(x,y,z);
					Block b=block(e.pad,c);
					int mark=counter.mark(value(q.cells().get(c)),b.isEmpty()?null:value(b.getBlockData()));
					if(mark>=0)e.marks.put(c,mark);
				}
				var s=counter.score(e.time<0?now-start:e.time);
				e.last=s;
				e.points+=s.points();
				e.number++;
				e.sum+=s.basis();
				e.best=Math.max(e.best,s.basis());
				if(s.basis()==10000){e.perfect++;e.fastest=Math.min(e.fastest,s.ticks());}
			}
			order.sort(Comparator.comparing(id->people.get(id).last));
			for(UUID id:order){
				var e=people.get(id);
				Player p=Bukkit.getPlayer(id);
				p.closeInventory();
				p.getInventory().clear();
				var s=e.last;
				p.playSound(p,s.basis()==10000?Sound.ENTITY_PLAYER_LEVELUP:Sound.BLOCK_NOTE_BLOCK_BELL,.72f,1.22f);
				p.sendMessage("第 "+number+" 轮 · "+q.name()+" · 第 "+(order.indexOf(id)+1)+" 名\n绿 正确 "+s.correct()
					+"  红 错误 "+s.wrong()+"  黄 缺少 "+s.missing()+"  蓝 多余 "+s.extra()
					+"\n完成度 "+s.basis()/100.0+"% · "+s.ticks()/20.0+" 秒 · 稍后原位展示答案");
				a.getLogger().info("天空工坊 "+q.id()+" "+s);
			}
			if(knockout && order.size()>1) {
				UUID id=order.getLast();
				ranks.put(id,order.size());
				people.get(id).watching=true;
				Player p=Bukkit.getPlayer(id);
				p.playSound(p,Sound.BLOCK_NOTE_BLOCK_BASS,.7f,.64f);
				p.setGameMode(GameMode.SPECTATOR);
				p.sendMessage(Component.text("本轮淘汰 · 可自由旁观 ").append(Arcade.link("离场","leave")));
			}
		}
		void podium(){
			stage=Stage.PODIUM;
			until=now+80;
			var order=new ArrayList<>(alive());
			order.sort(Comparator.comparingInt(id->-people.get(id).points));
			int pos=0,previous=-1;
			for(int i=0;i<order.size();i++){
				var id=order.get(i);
				Entry e=people.get(id);
				if(previous!=e.points) pos=i+1;
				if(e.sum==0)pos=0;
				ranks.put(id,pos);
				previous=e.points;
				Player p=Bukkit.getPlayer(id);
				a.sessions.relocate(p,i<3?at(new int[]{0,-3,3}[i],new int[]{101,100,99}[i],12):at(i-5,98,14));
				p.playSound(p,won(id)?Sound.ENTITY_PLAYER_LEVELUP:Sound.BLOCK_NOTE_BLOCK_CHIME,.78f,1);
				p.sendMessage(summary(id));
			}
		}
		public void tick(int ticks){
			if(alive().isEmpty()){a.rooms.finish("参赛者已全部离场",false);return;}
			now=ticks;
			if(stage==Stage.WATCH&&now>=until) build();
			else if(stage==Stage.BUILD&&(now>=until||alive().stream().allMatch(id->people.get(id).time>=0))) score();
			else if(stage==Stage.REVIEW){
				if(now==until-80) for(var e:people.values())paint(e.pad,true);
				if(now>=until){if(number>=rounds||knockout&&alive().size()<=1)podium();else next();}
			}else if(stage==Stage.PODIUM&&now>=until) done=true;
			if(now%10!=0) return;
			String line="第 "+number+"/"+rounds+" 轮 · "+q.name()+" · "+switch(stage){
				case WATCH->"观察";case BUILD->"复原";case REVIEW->"对照";case PODIUM->"领奖";
			}+" "+((until-now+19)/20)+" 秒";
			for(var d:clocks)d.text(Component.text(line,GOLD));
			for(var id:alive()){
				var e=people.get(id);
				Player p=Bukkit.getPlayer(id);
				p.setFoodLevel(20);
				int left=until-now;
				if((stage==Stage.WATCH || stage==Stage.BUILD && e.time<0) && left>0 && left<=60 && left%20==0)
					Rooms.countdown(p,left/20);
				if(stage==Stage.REVIEW && left==80)p.playSound(p,Sound.BLOCK_NOTE_BLOCK_PLING,.5f,1.4f);
				p.sendActionBar(Component.text(line+(stage==Stage.BUILD&&e.time>=0?" · 已锁定":""),GOLD));
				if(stage==Stage.REVIEW&&now<until-80)e.marks.entrySet().stream().limit(120).forEach(m->dot(p,e,m.getKey(),m.getValue()));
			}
		}
		public void out(UUID id){
			var e=people.get(id);
			e.gone=true;
			if(stage!=Stage.PODIUM) ranks.putIfAbsent(id,alive().size()+1);
			if(alive().isEmpty()) { done=false; return; }
			if(!solo&&alive().size()==1&&stage!=Stage.PODIUM) podium();
		}
		public Map<UUID,Integer> result(){return done?ranks:Map.of();}
		public String summary(UUID id){
			var e=people.get(id);
			return (solo?"练习结束":ranks.get(id)==0?"未得分，不计胜场":"第 "+ranks.get(id)+" 名")+" · 总积分 "+e.points/1000000.0+" · 最佳 "+e.best/100.0+"%";
		}
		public Map<String,Long> metrics(UUID id){
			var e=people.get(id);
			Map<String,Long> m=new HashMap<>();
			m.put("轮数",(long)e.number);m.put("完成度总和",(long)e.sum);
			m.put("max.最佳完成度",(long)e.best);m.put("完美复原",(long)e.perfect);
			if(e.perfect>0)m.put("min.最快完美",(long)e.fastest);
			return m;
		}
	}
}
