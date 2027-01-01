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

import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.news.api.NewsService;
import com.xiyuan.plugmc.newyear.EventCurrency;
import java.math.BigDecimal;
import java.nio.file.*;
import java.io.*;
import static org.bukkit.persistence.PersistentDataType.*;
import static org.bukkit.persistence.PersistentDataType.STRING;

final class Honors extends Panel {
	Honors(Panel d){super(d);}
	static final Map<String,String> METRICS=Map.of("wealth","快照时经济账户金币余额","time","本存档累计在线分钟（含挂机）","fish","原版钓鱼条数，不含自定义锦鲤",
		"ore","挖掘矿石块（含深层、下界、远古残骸，不去重）","farm","小麦、胡萝卜、马铃薯、甜菜破坏株数（含未成熟）","trade","当年系统出售、市场、收购及拍卖卖方净收入");
	static final Set<String> SALES=Set.of("ORDER_FILL","MARKET_BUY","AUCTION_SETTLE","AUCTION_BUYOUT","SHOP_SELL");
	record Entry(String account,BigDecimal delta){}
	record Row(long timestamp,String reason,List<Entry> entries){}
	static Map<String,BigDecimal> turnover(Path ledger,int year,long until)throws IOException{
		Map<String,BigDecimal> sums=new HashMap<>();
		if(!Files.isDirectory(ledger))return sums;
		try(var files=Files.newDirectoryStream(ledger,year+"-??.jsonl")){
			for(var file:files)try(var lines=Files.newBufferedReader(file)){
				for(String line;(line=lines.readLine())!=null;){
					if(line.isBlank())continue;
					Row row=JSON.fromJson(line,Row.class);
					if(row.timestamp>until||!SALES.contains(row.reason))continue;
					for(var e:row.entries)if(e.account.startsWith("player:")&&e.delta.signum()>0)
						sums.merge(e.account.substring(7),e.delta,BigDecimal::add);
				}
			}
		}
		return sums;
	}
	static long blocks(OfflinePlayer p,List<Material> blocks){
		return blocks.stream().mapToLong(t->p.getStatistic(Statistic.MINE_BLOCK,t)).sum();
	}
	static void score(Show s,String type,String k,Object n){
		var q=s.prizes.get(type);
		if(q!=null&&!q.locked)q.scores.put(k,n.toString());
	}
	static void capture(Ceremony a,Show s,boolean demo){
		long at=System.currentTimeMillis();
		var eco=Bukkit.getServicesManager().load(EconomyService.class);
		Map<String,BigDecimal> sales=Map.of();
		if(!demo)try{
			sales=turnover(Bukkit.getPluginManager().getPlugin("economy").getDataFolder().toPath().resolve("ledger"),s.year,at);
		}catch(Exception ex){a.getLogger().warning("销售账本不可用，商业奖需人工确认 "+ex.getMessage());}
		for(var q:s.prizes.values())if(!q.locked){
			q.recordedAt=!demo&&METRICS.containsKey(q.key)?at:0;
			q.metric=METRICS.getOrDefault(q.key,"现场确认");q.scores.clear();
		}
		if(demo){
			int i=1;
			for(var q:s.prizes.values()){
				q.scores.put("demo1",""+(10*i++));q.scores.put("demo2","5");q.winners.add("demo1");q.reason="TEST · 模拟评选";
			}
		}else{
			var speed=s.prizes.get("speed");
			if(speed!=null&&!speed.locked){
				Path file=Bukkit.getPluginManager().getPlugin("hub").getDataFolder().toPath().resolve("parkour.yml");
				if(Files.isRegularFile(file))try{
					readParkour(speed,Files.readString(file),at);
				}catch(IOException|RuntimeException ex){a.getLogger().warning("主城跑酷记录无法核验 "+ex.getMessage());}
			}
			var ores=List.of(COAL_ORE,DEEPSLATE_COAL_ORE,IRON_ORE,DEEPSLATE_IRON_ORE,COPPER_ORE,DEEPSLATE_COPPER_ORE,
				GOLD_ORE,DEEPSLATE_GOLD_ORE,REDSTONE_ORE,DEEPSLATE_REDSTONE_ORE,LAPIS_ORE,DEEPSLATE_LAPIS_ORE,
				DIAMOND_ORE,DEEPSLATE_DIAMOND_ORE,EMERALD_ORE,DEEPSLATE_EMERALD_ORE,NETHER_QUARTZ_ORE,NETHER_GOLD_ORE,ANCIENT_DEBRIS);
			var balances=new HashMap<UUID,BigDecimal>();
			if(eco!=null)for(var entry:eco.topBalances(Integer.MAX_VALUE))balances.put(entry.playerId(),entry.balance());
			for(String k:a.people()){
				var uuid=UUID.fromString(k);var player=Bukkit.getOfflinePlayer(uuid);
				try{
					if(balances.containsKey(uuid))score(s,"wealth",k,balances.get(uuid));
					if(!sales.isEmpty())score(s,"trade",k,sales.getOrDefault(k,BigDecimal.ZERO));
					score(s,"time",k,player.getStatistic(Statistic.PLAY_ONE_MINUTE)/1200);
					score(s,"fish",k,player.getStatistic(Statistic.FISH_CAUGHT));
					score(s,"ore",k,blocks(player,ores));score(s,"farm",k,blocks(player,List.of(WHEAT,CARROTS,POTATOES,BEETROOTS)));
				}catch(RuntimeException ex){a.getLogger().warning("跳过不可用统计 "+k+" "+ex.getMessage());}
			}
		}
		s.snapshot=at;
	}
	// Hub's parkour.yml stores a JSON map of UUID to personal best in milliseconds.
	static void readParkour(Prize q,String json,long at){
		Map<String,String> scores=new LinkedHashMap<>();
		com.google.gson.JsonParser.parseString(json).getAsJsonObject().entrySet().forEach(e->{
			long millis=e.getValue().getAsJsonObject().get("millis").getAsLong();
			if(millis<=0)throw new IllegalArgumentException("无效的跑酷用时");
			scores.put(UUID.fromString(e.getKey()).toString(),Long.toString(millis));
		});
		q.scores=scores;q.recordedAt=at;q.metric="主城跑酷榜个人最佳（用时越短越好）";
	}
	static List<String> sorted(Prize q){
		var order=Comparator.comparing((String k)->new BigDecimal(q.scores.get(k)));
		return q.scores.keySet().stream().sorted("speed".equals(q.key)?order:order.reversed()).toList();
	}
	static List<String> leaders(Prize q){
		var ids=sorted(q);if(ids.isEmpty())return List.of();
		var top=new BigDecimal(q.scores.get(ids.getFirst()));
		return ids.stream().filter(k->top.signum()>0&&top.compareTo(new BigDecimal(q.scores.get(k)))==0).toList();
	}
	static String cutoff(long at){
		return "统计截至北京时间 "+java.time.Instant.ofEpochMilli(at).atZone(ZONE)
			.format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"));
	}
	static String result(Prize q,String id){
		String raw=q.scores.get(id);
		if(raw==null)return "主持确认";
		return switch(q.key){
			case "speed" -> new BigDecimal(raw).movePointLeft(3).toPlainString()+" 秒（第 "+(1+q.scores.values().stream()
				.filter(n->Long.parseLong(n)<Long.parseLong(raw)).count())+" 名）";
			case "wealth","trade" -> raw+" 金币";
			case "time" -> Long.parseLong(raw)/60+" 小时 "+Long.parseLong(raw)%60+" 分钟";
			case "fish" -> raw+" 条";
			case "ore" -> raw+" 块";
			case "farm" -> raw+" 株";
			default -> raw;
		};
	}
	static String spoken(Prize q){
		if(record(q).isEmpty())return basis(q);
		String value=String.join("、",q.winners.stream().map(k->result(q,k)).distinct().toList());
		return switch(q.key){
			case "wealth" -> value;
			case "time" -> "算上挂机，本存档累计在线 "+value;
			case "fish" -> "原版钓鱼 "+value+"（不含活动锦鲤）";
			case "ore" -> "累计挖了 "+value+"矿石，含下界矿石和远古残骸，重复挖掘也计数";
			case "farm" -> "小麦、胡萝卜、马铃薯和甜菜一共挖了 "+value+"，含未成熟的植株";
			case "trade" -> "今年在系统商店、市场、收购和拍卖中卖货共到手 "+value;
			case "speed" -> "主城跑酷个人最佳 "+value;
			default -> basis(q);
		};
	}
	static String record(Prize q){
		if(q.recordedAt==0||q.winners.isEmpty()||!q.scores.keySet().containsAll(q.winners))return "";
		return cutoff(q.recordedAt)+"，"+q.metric+" "+String.join("、",q.winners.stream().map(k->result(q,k)).distinct().toList());
	}
	static String basis(Prize q){
		String record=record(q);
		if(!record.isEmpty())return q.reason.isBlank()?record:q.reason+" · "+record;
		if(!q.reason.isBlank())return q.reason;
		if(q.winners.isEmpty())return "待填写";
		if(q.key.equals("tonight"))return "跨年夜实际到场 · 含提前离场及晚到补领";
		return q.metric+" · "+String.join("、",q.winners.stream().map(k->q.scores.getOrDefault(k,"主持确认")).toList());
	}
	void all(boolean preview){
		var v=new Page(preview?"获奖名单预览":"奖项与纪念物");
		var news=Bukkit.getServicesManager().load(NewsService.class);
		v.b(4,CLOCK,s.snapshot==0?"未生成快照":cutoff(s.snapshot),null,
			"计划 "+time(s.cutoff)+" · 实际取样为运行时刻","年报与原版统计同源，无逐日回溯",
			news==null?"新闻暂不可用":"新闻从 "+time(news.trackedSince())+" 汇总全服数据，不用于个人排名");
		int i=0;
		for(var q:s.prizes.values()){
			v.b(11+i%5+9*(i/5),Material.valueOf(q.model.toUpperCase(Locale.ROOT)),q.title,()->one(q),
				names(q.winners),basis(q),q.locked?"名单锁定":"待核对",q.revealed?"已揭晓":"未揭晓",q.badge);
			i++;
		}
		if(!s.closed()&&!s.running()&&!test&&s.prizes.values().stream().anyMatch(q->!q.locked&&(METRICS.containsKey(q.key)||q.key.equals("speed")))){
			v.b(38,SPYGLASS,"生成或重采未锁定数据",()->confirm("现在取样","不会自动锁定或改写人工名单。旧统计无法回溯。",()->{
				Honors.capture(app,s,false);log("生成候选快照");all(false);
			},()->all(false)));
			v.b(42,CLOCK,"设置统计截止时间",()->ask("北京时间 yyyy-MM-dd HH:mm",raw->{
				long when=parse(raw);require(when>System.currentTimeMillis()&&when<parse(s.year+"-12-31 23:50"),"请选择未来且早于倒计时的时刻");
				require(s.prizes.values().stream().noneMatch(q->q.locked),"已有奖项锁定，不能改截止时间");
				s.cutoff=when;s.snapshot=0;for(var q:s.prizes.values()){q.scores.clear();q.recordedAt=0;}log("设置截止 "+raw);all(false);
			}));
		}
		if(!preview&&!s.closed())v.b(36,WRITABLE_BOOK,"增加自定义奖项",()->ask("输入奖项名称（限 16 字），请再到流程编辑中关联环节",value->{
			require(value.length()<=16&&s.prizes.size()<15,"最多 15 项，每个名称最多 16 字");
			Prize q=new Prize();q.title=value;q.key="extra_"+s.prizes.size();q.model="gold_nugget";q.badge=value;q.words="感谢你一路同行。";q.metric="主持确认";
			s.prizes.put(q.key,q);log("新增奖项 "+value);one(q);
		}));
		v.b(40,BOOK,"主持台",()->desk().controlPage());v.show(this::home);
	}
	void modifiable(Prize q){editable();require(!q.locked,"名单已锁定");}
	void one(Prize q){
		var v=new Page(q.title);
		Runnable back=()->one(q);
		v.b(4,NAME_TAG,names(q.winners),null,q.words,basis(q),"永久称号 · "+q.badge,"入账 "+q.grants.size()+" · 实领 "+q.grants.values().stream().filter(g->g.delivered).count());
		if(test||!Finale.special(s,q))v.b(10,SPYGLASS,"候选人及依据",()->{
			List<String> ids=new ArrayList<>(sorted(q));for(String k:app.people())if(!ids.contains(k))ids.add(k);
			list("候选人 · 点击切换获奖",ids,k->(q.winners.contains(k)?"✔ ":"")+app.name(k)+" · "+(q.scores.containsKey(k)?result(q,k):"指定")+"\n"+q.metric,k->{
				modifiable(q);
				if(q.key.equals("tonight"))require(s.arrived.contains(k)||test,"仅可选择已到场玩家");
				if(!q.winners.add(k))q.winners.remove(k);
				log("调整 "+q.title+" "+app.name(k));one(q);
			},0,back);
		},q.metric,"点选添加、取消或并列");
		boolean finale=!test&&Finale.special(s,q);
		if(finale&&!q.revealed){
			v.b(11,LANTERN,"到场名单 · "+s.arrived.size()+" 人",null,names(s.arrived),"离队和下线保留资格。确认揭晓时包含所有到场者。");
			v.b(24,BELL,"确认全员名单并揭晓",()->reveal(q),"请先切到最后一封信，揭晓不会直接发奖。");
		}
		if(!q.locked&&!finale){
			if(METRICS.containsKey(q.key)||q.key.equals("speed")||q.key.equals("tonight"))v.b(11,LIME_DYE,q.key.equals("tonight")?"导入已到场名单":q.key.equals("speed")?"采用最短用时（含并列）":"采用最高值（含并列）",()->{
				modifiable(q);var keys=q.key.equals("tonight")?List.copyOf(s.arrived):leaders(q);
				require(!keys.isEmpty(),"尚无有效记录");
				q.winners=new LinkedHashSet<>(keys);q.reason="";log("采用候选 "+q.title);one(q);
			});
			v.b(12,BOOK,"编辑颁奖词",()->ask("输入颁奖词",r->{modifiable(q);q.words=r;log("颁奖词");one(q);}));
			v.b(13,PAPER,"填写指定理由",()->ask("输入评选理由或比赛成绩",r->{modifiable(q);q.reason=r;log("指定理由");one(q);}));
			v.b(14,NAME_TAG,"设置称号",()->ask("永久称号，最多 12 字",r->{modifiable(q);require(r.length()<=12,"过长");q.badge=r;log("设置称号");one(q);}));
			v.b(15,GOLD_INGOT,"采用主手物品外观",()->{
				modifiable(q);var type=p.getInventory().getItemInMainHand().getType();require(type.isItem()&&!type.isAir(),"先手持原版物品");
				q.model=type.getKey().getKey();log("设置奖杯 "+q.model);one(q);
			},"只取外观，不消耗手中物品");
			v.b(16,TRIPWIRE_HOOK,"锁定名单与奖品",()->{
				modifiable(q);require(!q.winners.isEmpty(),"请先指定获奖者");
				require(s.snapshot>0,"请先生成数据快照");
				confirm("锁定后不可修改",q.title+" · "+names(q.winners)+"\n"+basis(q),()->{
					q.locked=true;log("锁定 "+q.title+" "+names(q.winners));one(q);
				},back);
			});
		}
		v.b(20,FIREWORK_STAR,"仅自己预览揭晓",()->app.stage.title(p,q.title,names(q.winners),true));
		v.item(22,trophy(s,q,grant(q,q.winners.stream().findFirst().orElse(id(p)),"TEST"),true),()->{
			if(test){p.sendMessage("TEST 仅供菜单预览，不产生正式物品。");}one(q);
		});
		if(!finale&&q.locked&&!q.revealed)v.b(24,BELL,"主持揭晓",()->reveal(q));
		if(q.revealed){
			v.b(29,ENDER_PEARL,"邀请获奖者上台",()->new Travel(this).invite(q.winners,app.stage.podium(),"上台领奖"));
			v.b(31,CHEST,q.grants.isEmpty()?(finale?"全员发放 · 星、称号与 10 枚通宝":"登记并发奖"):"重查并补发",()->issue(q));
			v.b(33,WRITTEN_BOOK,q.confirmed?"发放已确认":"核对发放结果",()->{
				require(q.grants.size()==q.winners.size(),"请先发奖");
				confirm("确认结果",String.join("\n",q.grants.values().stream().map(g->g.name+" · "+g.code+" "+(test?"模拟":g.delivered?"已领":"已入账待领")).toList()),()->{
					q.confirmed=true;log("确认 "+q.title);one(q);success("已确认发放结果 · "+q.title);
				},back);
			});
		}
		v.b(40,CLOCK,"控制台",()->desk().controlPage());v.show(()->all(false));
	}
	void rightStep(Prize q){
		control();require(q!=null&&s.step().award.equals(q.key)&&q.locked,"请切换到对应颁奖环节并锁定名单");
	}
	void reveal(Prize q){
		if(!test&&Finale.special(s,q)){
			control();require(s.step().award.equals(q.key)&&!q.revealed,"请在最后一封信环节揭晓一次");
			Finale.scan(app);
			require(!s.arrived.isEmpty(),"尚未记录到场者");
			var invited=Set.copyOf(s.arrived);
			confirm("揭晓今夜有你",names(invited)+"\n含提前离场的朋友。揭晓后再点击全员发放。",()->{
				control();require(Finale.window(System.currentTimeMillis())&&(app.festival.ceremonyWindow()||app.festival.closingCue()),"不在今晚颁奖时段");
				require(s.step().award.equals(q.key)&&!q.revealed&&invited.equals(s.arrived),"到场者已变化，请重新核对");
				q.winners=new LinkedHashSet<>(s.arrived);q.locked=true;q.revealed=true;
				log("揭晓全员特别纪念奖");app.stage.reveal(this,q);one(q);success("已揭晓 · "+q.title);
			},()->one(q));return;
		}
		rightStep(q);require(!q.revealed,"已揭晓");
		confirm("揭晓 "+q.title,names(q.winners)+"\n"+q.words,()->{
			rightStep(q);require(!q.revealed,"已揭晓");q.revealed=true;log("揭晓 "+q.title);
			app.stage.reveal(this,q);one(q);success("已揭晓 · "+q.title);
		},()->one(q));
	}
	Grant grant(Prize q,String k,String code){
		Grant g=new Grant();g.code=code;g.name=app.name(k);g.giver=q.key.equals("tonight")?"horn":p.getName();
		g.badge=q.badge;g.title=q.title;g.model=q.model;g.stat=basis(q);g.reason=q.words;g.date=System.currentTimeMillis();return g;
	}
	void issue(Prize q){
		rightStep(q);require(q.revealed,"未揭晓");
		boolean finale=!test&&Finale.special(s,q);
		if(finale)Finale.scan(app);
		var recipients=new LinkedHashSet<>(finale?s.arrived:q.winners);
		require(!recipients.isEmpty(),"本奖项还没有获奖人");
		if(recipients.stream().allMatch(k->q.grants.containsKey(k)&&(test||q.grants.get(k).delivered))){
			one(q);success("已有完整发放记录，未重复发奖 · "+q.title);return;
		}
		confirm(test?"模拟发放 TEST":finale?"全员发放 · 每人一份":"正式发放",q.title+" · "+names(recipients)+" · 离线或背包满时保留领取权",()->{
			rightStep(q);
			require(q.revealed&&recipients.equals(finale?s.arrived:q.winners),"揭晓状态或名单已变化，请再次确认");
			int before=q.grants.size();
			boolean first=before==0;
			if(finale){
				for(String k:recipients)Finale.register(app.db,s,q,k,System.currentTimeMillis());
			}
			else for(String k:q.winners)q.grants.computeIfAbsent(k,who->grant(q,k,test?"TEST-"+k:"H"+s.year+"-"+String.format(Locale.ROOT,"%06d",++app.db.serial)));
			log("登记 "+q.title+" "+names(q.winners));
			if(first&&finale&&app.stage.ready&&app.festival.ceremonyWindow())app.stage.fx(this,1,q);
			if(!test)for(String k:q.winners){Player who=player(k);if(who!=null)deliver(app,who,s,q);}
			one(q);
			success((test?"模拟登记":"发放核对")+" · "+q.title+" · 新增 "+(q.grants.size()-before)+" 份"+(test?"":" · 待领 "+q.grants.values().stream().filter(g->!g.delivered).count()));
		},()->one(q));
	}

	static ItemStack trophy(Show s,Prize q,Grant g,boolean sample){
		var item=new ItemStack(ECHO_SHARD);boolean special=q.key.equals("tonight");
		item.editMeta(m->{
			m.itemName(Component.text((sample?"TEST · ":"")+"✦ "+(special?"今夜有你":g.title)+" ✦",GOLD));
			m.setItemModel(NamespacedKey.minecraft(g.model));m.setEnchantmentGlintOverride(true);
			var data=m.getPersistentDataContainer();
			new EventCurrency(s.id,s.year,"honor",s.year+" 年度荣誉盛典","荣誉","gold_ingot")
				.tag(data,EventCurrency.Kind.COLLECTIBLE,q.key,Finale.special(s,q)?"典藏":"特殊限定",g.title,"collect","permanent");
			String uuid=q.grants.entrySet().stream().filter(e->e.getValue()==g).map(Map.Entry::getKey).findFirst().orElse("TEST");
			var fields=Map.of("award_id",q.key,"owner_uuid",uuid,"owner",g.name,"giver",g.giver,"reason",g.reason,"basis",g.stat,
				"serial",g.code,"title",g.badge,"event_id",s.id);
			fields.forEach((k,v)->data.set(new NamespacedKey("ceremony",k),STRING,v));
			data.set(new NamespacedKey("ceremony","timestamp"),LONG,g.date);
			data.set(new NamespacedKey("ceremony","version"),INTEGER,1);
			data.set(new NamespacedKey("ceremony","test"),BOOLEAN,sample);
			data.set(new NamespacedKey("newyear","tradable"),BOOLEAN,false);
			data.set(new NamespacedKey("newyear","serial"),STRING,g.code);
			data.set(new NamespacedKey("newyear","first_uuid"),STRING,uuid);
			data.set(new NamespacedKey("newyear","first_name"),STRING,g.name);
			data.set(new NamespacedKey("newyear","issued_at"),LONG,g.date);
			data.set(new NamespacedKey("newyear","sample"),BOOLEAN,sample);
			if(Finale.special(s,q)){
				m.setItemModel(NamespacedKey.minecraft("nether_star"));
				String copy="2026—2027 跨年特别纪念奖\n品质：典藏\n\n获赠者："+g.name+"\n赠予者：horn\n\n「曾经空荡荡的广场，\n 今夜有了你们的身影。」\n\n感谢你在这一年的最后一天，\n成为这个世界里的一束光。\n\n2026 年 12 月 31 日\n岁华城 · 首届年度荣誉盛典\n\n纪念编号："+g.code+"\n永久纪念 · 限定发行";
				m.lore(copy.lines().map(line->Component.text(line,line.startsWith("纪念编号")||line.startsWith("品质")?GOLD:
					line.contains("光")||line.startsWith("永久")?net.kyori.adventure.text.format.TextColor.color(0xff855f):YELLOW)
					.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC,false)).toList());
				return;
			}
			String copy=s.year+" · 年度荣誉盛典\n获奖者 "+g.name+" · 颁发 "+g.giver+"\n「"+g.reason+"」\n"+g.stat+"\n"+time(g.date)+" · 永久纪念";
			m.lore(wrap(copy+"\n"+g.code+" · "+g.badge,236).stream().map(l->Component.text(l,YELLOW)).toList());
		});return item;
	}
	static boolean pending(Ceremony app,String key){
		return app.db.shows.values().stream().flatMap(s->s.prizes.values().stream()).anyMatch(q->q.grants.containsKey(key)&&!q.grants.get(key).delivered);
	}
	static void claim(Ceremony a,Player p){
		require(!a.drills.containsKey(p.getUniqueId()),"请退出彩排后再领取");
		String reason=a.eligible(p);require(reason==null,reason);
		Finale.attend(a,p,true,System.currentTimeMillis());
		if(!pending(a,id(p))){p.sendMessage("没有待领取的奖品。");return;}
		for(var s:a.db.shows.values())for(var q:s.prizes.values())deliver(a,p,s,q);
	}
	// Player receipt, badge and trophy share the same playerdata save. Reconcile it before retrying a pending grant.
	static void deliver(Ceremony a,Player who,Show show,Prize q){
		Grant g=q.grants.get(id(who));
		if(g==null||g.delivered||a.eligible(who)!=null||a.drills.containsKey(who.getUniqueId()))return;
		if(Finale.special(show,q)){
			if(!a.festival.collectMemorial(who,g.code,trophy(show,q,g,false))){
				who.sendMessage(Component.text("纪念礼已保留，请腾出两格补领。若仍失败请联系主持。",GOLD).append(link("补领","claim")));return;
			}
			g.delivered=true;a.log(show,who.getName(),"领取 "+g.code);
			who.sendMessage(Component.text("✦ 今夜有你 ✦ 纪念星、永久称号和 10 枚岁华通宝已领取。",GOLD)
				.append(Component.text(" [佩戴称号]",AQUA).clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/newyear titles"))));
			return;
		}
		var data=who.getPersistentDataContainer();
		String receipts=data.getOrDefault(RECEIPT,STRING,"|");
		if(!receipts.contains("|"+g.code+"|")){
			int slot=who.getInventory().firstEmpty();
			if(slot<0){
				who.sendMessage(Component.text("请腾出一格领取 "+g.title,GOLD).append(link("补领","claim")));return;
			}
			var item=trophy(show,q,g,false);
			a.festival.grantHonor(who,g.code,g.badge);
			who.getInventory().setItem(slot,item);
			data.set(RECEIPT,STRING,receipts+g.code+"|");
		}
		who.saveData();
		g.delivered=true;a.log(show,who.getName(),"领取 "+g.code);
		who.sendMessage(Component.text("已领取 "+g.title+" · "+g.code,GOLD).append(link("荣誉殿堂","hall")));
	}
	void history(){history(0);}
	void history(int start){
		var v=new Page("荣誉殿堂 · 历届记录",false);
		List<ItemStack> items=new ArrayList<>();
		for(var event:app.db.shows.values())for(var q:event.prizes.values())for(var g:q.grants.values())items.add(trophy(event,q,g,false));
		Collections.reverse(items);
		if(items.isEmpty())v.b(22,BOOK,"等待第一份正式荣誉",null);
		for(int i=start;i<Math.min(items.size(),start+45);i++)v.item(i-start,items.get(i),null);
		if(start>0)v.b(47,PAPER,"上一页",()->history(start-45));
		if(start+45<items.size())v.b(51,PAPER,"下一页",()->history(start+45));
		v.b(49,CHEST,"补领",()->claim(app,p));v.show(this::home);
	}
}
