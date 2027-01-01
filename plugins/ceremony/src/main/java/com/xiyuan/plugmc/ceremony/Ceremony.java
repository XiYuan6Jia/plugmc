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

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.command.*;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.meta.BookMeta;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import io.papermc.paper.event.player.AsyncChatEvent;
import com.xiyuan.plugmc.arcade.ArcadeService;
import com.xiyuan.plugmc.newyear.NewYearPlugin;

public final class Ceremony extends JavaPlugin implements Listener {
	Registry db;
	Path file;
	Stage stage;
	SoundDesk sound;
	NewYearPlugin festival;
	ArcadeService games;
	final Map<UUID,Show> drills=new HashMap<>();
	final Map<UUID,Set<String>> selected=new HashMap<>();
	final HostCues cues=new HostCues();
	final Map<UUID,Consumer<String>> edits=new ConcurrentHashMap<>();
	final Map<String,Invitation> invites=new HashMap<>();
	record Invitation(Show show, Spot spot, String guest, long expires) {}
	static final NamespacedKey BOOK_KEY=new NamespacedKey("ceremony","reader");
	static final NamespacedKey RECEIPT=new NamespacedKey("ceremony","receipts");
	boolean frozen;
	static String id(Player p){return p.getUniqueId().toString();}
	static boolean admin(Player p){return p.hasPermission("ceremony.admin");}
	static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
	static Component link(String name,String arg){
		return Component.text(" ["+name+"]",AQUA).clickEvent(ClickEvent.runCommand(HostCues.command(arg)));
	}
	static String token(){return UUID.randomUUID().toString().replace("-","");}
	String name(String key){if(key.equals("demo1"))return "示例甲";if(key.equals("demo2"))return "示例乙";return key.isBlank()?"待填写":db.names.getOrDefault(key,key);}
	List<String> people(){
		List<String> ids=new ArrayList<>();
		for(var p:Bukkit.getOfflinePlayers())if(p.getName()!=null && p.hasPlayedBefore()){
			db.names.put(idOf(p),p.getName()); ids.add(idOf(p));
		}
		for(var p:Bukkit.getOnlinePlayers())if(!ids.contains(id(p)))ids.add(id(p));
		ids.sort(Comparator.comparing(this::name));
		return ids;
	}
	static String idOf(OfflinePlayer player){return player.getUniqueId().toString();}
	Show create(String key,int year){
		var s=Registry.create(key,year,getConfig().getStringList("steps"),getConfig().getStringList("prizes"));
		s.cutoff=year==2026?parse(getConfig().getString("cutoff")):parse(year+"-12-31 22:40");
		return s;
	}
	@Override public void onEnable(){
		saveDefaultConfig();
		file=getDataFolder().toPath().resolve("registry.json");
		try{
			db=Files.exists(file)?JSON.fromJson(Files.readString(file),Registry.class):new Registry();
			if(!Files.exists(file))db.shows.put(db.current,create(db.current,2026));
			Objects.requireNonNull(db.live().step());
			if(db.gathering==null){
				db.gathering=create("general",java.time.LocalDate.now(ZONE).getYear());
				db.gathering.poll.topic="队伍投票";db.gathering.poll.building=false;
			}
			var template=org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(getTextResource("config.yml"));
			if(Finale.upgrade(db.shows.get(Finale.EVENT),Registry.create(Finale.EVENT,2026,template.getStringList("steps"),template.getStringList("prizes")))){
				db.shows.get(Finale.EVENT).revision++;
				db.audit.add(time(System.currentTimeMillis())+" 更新 2026 典礼流程与稿件");
			}
			people();save();
		}catch(Exception ex){throw new IllegalStateException("典礼存档读取失败，未覆盖原件",ex);}
		games=Objects.requireNonNull(Bukkit.getServicesManager().load(ArcadeService.class));
		festival=(NewYearPlugin)Bukkit.getPluginManager().getPlugin("newyear");
		stage=new Stage(this);
		sound=new SoundDesk(this);
		Bukkit.getPluginManager().registerEvents(this,this);
		Bukkit.getScheduler().runTaskTimer(this,()->{
			try{
				sound.tick();
				var s=db.live();
				if(frozen)return;
				Finale.scan(this);
				if(db.gathering.poll.open&&!db.gathering.poll.active())finishPoll(db.gathering);
				if(s.closed())return;
				long now=System.currentTimeMillis();
				if(s.snapshot==0&&now>=s.cutoff&&now<parse(s.year+"-12-31 23:50")){
					Honors.capture(this,s,false);log(s,"系统","按时生成候选快照");
				}
				if(s.poll.open&&!s.poll.active())finishPoll(s);
				for(var t:drills.values())if(t.poll.open&&!t.poll.active())finishPoll(t);
				invites.values().removeIf(i->i.expires<now);
			}catch(RuntimeException e){getLogger().log(Level.SEVERE,"典礼定时检查异常",e);}
		},40,20);
		getLogger().info("活动与典礼管理 已启用 · "+check());
	}
	@Override public void onDisable(){
		if(sound!=null)sound.stop();
		if(stage!=null)stage.close();
		for(var p:Bukkit.getOnlinePlayers())if(p.getOpenInventory().getTopInventory().getHolder() instanceof Panel.Page)p.closeInventory();
	}
	void save(){
		require(!frozen,"存档已锁定，请检查磁盘并重启");
		try{
			Path tmp=file.resolveSibling("registry.tmp");
			try(var out=new FileOutputStream(tmp.toFile())){
				out.write(JSON.toJson(db).getBytes(java.nio.charset.StandardCharsets.UTF_8));out.getFD().sync();
			}
			Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
		}catch(IOException ex){
			frozen=true;getLogger().log(Level.SEVERE,"写入失败，暂停典礼",ex);
			throw new IllegalStateException("存档写入失败，已锁定");
		}
	}
	void log(Show s,String who,String action){
		s.revision++;
		if(s==db.gathering||db.shows.get(s.id)==s){
			db.audit.add(time(System.currentTimeMillis())+" "+s.id+" "+who+" "+action);
			save();
		}
	}
	void finishPoll(Show s){
		s.poll.open=false;s.poll.ended=true;
		log(s,"系统","投票截止");
		for(String key:s.team){
			var p=player(key);
			if(p!=null&&eligible(p)==null){
				p.sendMessage(Component.text("投票已截止 · "+s.poll.topic,GOLD));
				sound.effect(p,5,s.host.isEmpty()?7:sound.settings.getOrDefault(UUID.fromString(s.host),new SoundDesk.Options()).fx);
			}
		}
	}
	String check(){
		var s=db.live();
		return "典礼自检 · "+s.id+" · "+s.state+" · "+(s.index+1)+"/"+s.steps.size()+" "+s.step().name+" · 奖项 "+s.prizes.size()
			+" · "+stage.status()+" · "+(frozen?"存档锁定":"存档可写")+" · 待领 "+db.shows.values().stream()
			.flatMap(a->a.prizes.values().stream()).flatMap(a->a.grants.values().stream()).filter(g->!g.delivered).count();
	}
	static Player player(String key){return key.startsWith("demo")?null:Bukkit.getPlayer(UUID.fromString(key));}
	String eligible(Player p){
		if(p==null||!p.isOnline())return "离线";
		String w=p.getWorld().getName();
		if(games.playing(p.getUniqueId())||games.isInstance(p.getWorld()))return "先从小游戏安全退出";
		if(w.startsWith("cloudmachine_")||p.getPersistentDataContainer().has(new NamespacedKey("cloudmachine","pending_role")))return "云工坊角色未恢复";
		if(p.isDead()||p.isInsideVehicle()||!p.getPassengers().isEmpty()||p.isGliding()||p.isSleeping()||p.getGameMode()==GameMode.SPECTATOR
				||!p.getItemOnCursor().isEmpty())return "请先复活、下车、退出飞行或清空光标";
		return null;
	}
	Desk currentDesk(Player p){return new Desk(this,p,drills.getOrDefault(p.getUniqueId(),db.live()));}
	void attempt(Player p,Runnable r){
		try{if(p.isOnline()){require(!frozen,"典礼存档锁定");r.run();}}
		catch(IllegalArgumentException|IllegalStateException|java.time.DateTimeException e){
			p.sendMessage(Component.text("✗ 未执行 · "+e.getMessage(),RED).append(link("重新打开","")));
			if(admin(p))currentDesk(p).bar();
		}
	}
	@Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
		if(!(sender instanceof Player p)){
			if(sender instanceof ConsoleCommandSender&&args.length>0&&args[0].equals("close")){
				var s=db.live();
				if(args.length!=3||!args[1].equals(s.id)||!args[2].equals(Long.toString(s.revision))){
					sender.sendMessage("确认当前场次已完整发奖后执行 ceremony close "+s.id+" "+s.revision);
				}else if(frozen||!s.settled()){
					sender.sendMessage("未结束。请检查场次、未结投票和未送达的奖项。");
				}else{
					s.prizes.values().forEach(q->q.confirmed=true);
					sound.stop();stage.reset();s.state="已结束";cues.invalidate(s);log(s,"控制台","核对全部送达记录并结束");
					sender.sendMessage("典礼已结束，未改动发放记录。");
				}
				return true;
			}
			if(sender instanceof ConsoleCommandSender&&args.length>0&&Set.of("snapshot","seal").contains(args[0])){
				try{sender.sendMessage(Finalists.execute(this,args));}
				catch(IllegalStateException|IllegalArgumentException e){sender.sendMessage("典礼未执行 · "+e.getMessage());}
				return true;
			}
			sender.sendMessage(check());
			if(args.length==1&&args[0].equals("stats")){
				Show preview=create("preview",db.live().year);
				Honors.capture(this,preview,false);
				for(var q:preview.prizes.values())if(Honors.METRICS.containsKey(q.key))
					sender.sendMessage(q.title+" · 有记录 "+q.scores.size()+" · 非零 "+q.scores.values().stream()
						.filter(v->new java.math.BigDecimal(v).signum()>0).count()+" · "+q.metric);
			}
			return true;
		}
		attempt(p,()->{
			var a=p.getUniqueId();
			String op=args.length==0?"":args[0];
			if(op.equals("accept")&&args.length==2){Travel.accept(this,p,args[1]);return;}
			if(op.equals("groupvote")){new Travel(new Panel(this,p,db.gathering)).vote();return;}
			if(op.equals("gather")&&admin(p)){new Travel(new Panel(this,p,db.gathering)).team();return;}
			var desk=currentDesk(p);
			if(op.equals("claim")){Honors.claim(this,p);return;}
			if(op.equals("hall")){new Honors(desk).history();return;}
			if(op.equals("vote")){new Travel(desk).vote();return;}
			if(op.equals("join")){new Travel(desk).join();return;}
			if(op.equals("return")){Travel.back(this,p);return;}
			if(op.equals("guest")||!admin(p)){desk.guest();return;}
			switch(op){
				case "cue" -> {
					if(args.length!=3||!cues.valid(a,desk.s,args[1])){
						desk.stale();
						return;
					}
					desk.cueAction(args[2]);
				}
				case "team" -> new Travel(desk).team();
				case "book" -> desk.readCurrent();
				case "bookmark" -> desk.read(desk.bookmark(),desk.lastPage());
				case "control" -> desk.openControl();
				case "prompt" -> desk.prompt();
				case "review" -> desk.review(0);
				case "check" -> p.sendMessage(check());
				default -> desk.home();
			}
		});
		return true;
	}
	@EventHandler public void click(InventoryClickEvent e){
		if(!(e.getView().getTopInventory().getHolder() instanceof Panel.Page page))return;
		e.setCancelled(true);
		if(e.getWhoClicked() instanceof Player p && (e.getClick()==ClickType.LEFT||e.getClick()==ClickType.RIGHT))
			page.click(p,e.getRawSlot());
	}
	@EventHandler public void close(InventoryCloseEvent e){
		if(e.getReason()==InventoryCloseEvent.Reason.PLAYER && e.getInventory().getHolder() instanceof Panel.Page page)
			page.dismiss();
	}
	@EventHandler public void drag(InventoryDragEvent e){
		if(e.getView().getTopInventory().getHolder() instanceof Panel.Page)e.setCancelled(true);
	}
	@EventHandler(priority=EventPriority.LOWEST) public void edit(AsyncChatEvent e){
		var p=e.getPlayer();var input=edits.remove(p.getUniqueId());if(input==null)return;
		e.setCancelled(true);
		String value=PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
		Bukkit.getScheduler().runTask(this,()->attempt(p,()->{
			if(value.equals("取消")){p.sendMessage("↩ 已取消本次编辑");p.performCommand("ceremony");}
			else {require(!value.isEmpty()&&value.length()<=240,"请输入 1 至 240 个字");input.accept(value);}
		}));
	}
	@EventHandler public void join(PlayerJoinEvent e){
		var p=e.getPlayer();db.names.put(id(p),p.getName());
		Finale.attend(this,p,true,System.currentTimeMillis());
		if(Honors.pending(this,id(p))) p.sendMessage(Component.text("荣誉殿堂有待领取的奖品",GOLD).append(link("补领","claim")));
		if(db.returns.containsKey(id(p)))p.sendMessage(link("返回出发前位置","return"));
	}
	@EventHandler public void change(PlayerChangedWorldEvent e){
		if(eligible(e.getPlayer())!=null)sound.end(e.getPlayer());
	}
	@EventHandler public void quit(PlayerQuitEvent e){
		sound.end(e.getPlayer());
		var k=e.getPlayer().getUniqueId();edits.remove(k);cues.leave(k);selected.remove(k);
	}
	@EventHandler public void book(PlayerInteractEvent e){
		if(!e.getAction().isRightClick()||e.getItem()==null)return;
		String owner=e.getItem().getPersistentDataContainer().get(BOOK_KEY,PersistentDataType.STRING);
		if(owner==null)return;
		e.setCancelled(true);
		Player p=e.getPlayer();
		if(!admin(p)||!owner.equals(id(p))){p.sendMessage("这是绑定主持人的手册。");return;}
		p.performCommand(p.isSneaking()?"ceremony control":"ceremony book");
	}
	@EventHandler public void bind(PlayerEditBookEvent e){
		if(e.getPreviousBookMeta().getPersistentDataContainer().has(BOOK_KEY))e.setCancelled(true);
	}
}
