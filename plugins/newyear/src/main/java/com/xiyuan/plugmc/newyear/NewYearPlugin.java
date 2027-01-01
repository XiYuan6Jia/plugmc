package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import static net.kyori.adventure.text.format.NamedTextColor.*;

public final class NewYearPlugin extends JavaPlugin implements Listener {
	private static final long LETTER_TIME = FestivalClock.MIDNIGHT + 61_000;
	private static final long WEEK_END = FestivalClock.MIDNIGHT + 7 * 86_400_000L;
	private MarketInstallation market;
	private Gala gala;
	private Midnight midnight;
	private FestivalTitles titles;

	/** 由典礼发奖事务与玩家背包一起落盘。 */
	public void grantHonor(Player p,String serial,String title){
		if(titles==null)throw new IllegalStateException("称号服务暂不可用");
		p.getPersistentDataContainer().set(EventCurrency.key("honor_badge_"+serial.toLowerCase(java.util.Locale.ROOT)),
			org.bukkit.persistence.PersistentDataType.STRING,title);
	}

	/** Only settle rights already recorded by the 2026 ceremony, including offline claims after closing. */
	public boolean collectMemorial(Player p,String code,org.bukkit.inventory.ItemStack star){
		if(tokens==null||titles==null||!code.matches("NY2027-(?:[0-9]{3}|H[0-9]{4,})"))return false;
		return tokens.memorial(p,code,star,()->grantHonor(p,code,"今夜有你"));
	}

	boolean marketOpen(long now){ return tokens!=null && tokens.settings.open(now); }

	public boolean ceremonyWindow(){
		long now=FestivalClock.now();
		return now<FestivalClock.MIDNIGHT-FestivalClock.COUNTDOWN-5000 || now>=FestivalClock.MIDNIGHT+FestivalClock.END;
	}
	public boolean closingCue(){
		return FestivalClock.closingCue(FestivalClock.now());
	}
	public boolean closingClip(Player p,String id,float volume){
		return closingCue() && music!=null && !music.muted(p)
			&& java.util.Set.of("intro","quiet").contains(id) && music.ceremony(p,id,Math.min(.38f,volume),false);
	}
	public boolean ceremonyAudible(Player p){
		return music!=null && ceremonyWindow() && !music.muted(p);
	}
	public boolean ceremonyAudio(Player p,String id,float volume,boolean effect){
		return ceremonyAudible(p)&&music.ceremony(p,id,volume,effect);
	}
	public void releaseCeremony(Player p){
		if(music!=null)music.release(p);
	}

	private CityMusic music;
	private FestivalShop shop;
	private FestivalSpots spots;
	private FestivalTokens tokens;
	private YearArchive archive;
	private Book chronicle;
	private NamespacedKey delivered;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		market = new MarketInstallation(getDataFolder().toPath());
		var hub = Bukkit.getWorld("hub");
		if (market.active() && hub != null) hub.setTime(14000);
		midnight = new Midnight(this);
		gala = new Gala(this);
		Bukkit.getPluginManager().registerEvents(this, this);
		try {
			tokens = new FestivalTokens(this, FestivalGoods.COINS);
			shop = new FestivalShop(this, tokens);
			Bukkit.getServicesManager().register(FestivalInfo.class, new FestivalInfo(tokens, () -> music != null), this,
				org.bukkit.plugin.ServicePriority.Normal);
			Bukkit.getPluginManager().registerEvents(shop, this);
			Bukkit.getPluginManager().registerEvents(tokens, this);
			Bukkit.getServicesManager().register(EventTokenService.class, tokens, this, org.bukkit.plugin.ServicePriority.Normal);
			spots = new FestivalSpots(this, tokens);
			titles = new FestivalTitles(this, tokens, midnight);
			getLogger().info(shop.status());
			try {
				if (Bukkit.getPluginManager().isPluginEnabled("hub") && hub!=null
					&& hub.getPersistentDataContainer().has(new NamespacedKey("hub","grand_city"))) {
					tokens.koi = new KoiFestival(this,tokens);
					getLogger().info(tokens.koi.check());
				}
			} catch (Exception | LinkageError ex) {
				getLogger().log(Level.SEVERE,"锦鲤池停用，请检查 koi.yml 及主城版本",ex);
			}
		} catch (Exception ex) {
			getLogger().log(Level.SEVERE, "活动摊停用，请检查 festival.yml 和流水文件", ex);
		}
		Bukkit.getPluginManager().registerEvents(new FestivalItems(tokens), this);
		Bukkit.getPluginManager().registerEvents(gala, this);
		Bukkit.getScheduler().runTaskTimer(this, gala::tick, 1, 2);
		try {
			music = new CityMusic(this);
			Bukkit.getPluginManager().registerEvents(music, this);
			Bukkit.getScheduler().runTaskTimer(this, music::tick, 1, 2);
			getLogger().info(music.status());
		} catch (IOException | IllegalArgumentException ex) {
			getLogger().warning("主城音乐未启用，其他庆典照常运行 " + ex.getMessage());
		}
		delivered = new NamespacedKey(this, "afu-2027");
		chronicle = YearBooks.book("一盏灯到一条街", YearBooks.chronicle());
		archive = new YearArchive(this);
		Bukkit.getPluginManager().registerEvents(archive, this);
		Bukkit.getScheduler().runTaskTimer(this, this::tickArchive, 1, 20);
		getLogger().info("newyear 已启用 · 岁华灯市 " + market.active() + " · " + gala.status()
			+ " · " + archive.summary() + " · 特刊 " + chronicle.pages().size() + " 页");
	}

	@Override
	public void onDisable() {
		if (midnight != null) midnight.poll();
		if (tokens!=null && tokens.koi!=null) { tokens.koi.fishing.close(); tokens.koi.garden.close(); }
		if (spots != null) spots.close();
		if (music != null) music.close();
		if (gala != null) gala.stop();
		if (archive != null) archive.checkpoint();
	}

	void syncWatchTitles() {
		if (titles != null) Bukkit.getOnlinePlayers().forEach(titles::sync);
	}

	private void tickArchive() {
		long now = FestivalClock.now();
		archive.tick(now);
		if (now >= LETTER_TIME && now < WEEK_END) {
			for (Player player : Bukkit.getOnlinePlayers()) {
				var data = player.getPersistentDataContainer();
				if (data.has(delivered, PersistentDataType.BYTE)) continue;
				greet(player);
				data.set(delivered, PersistentDataType.BYTE, (byte) 1);
			}
		}
	}

	static Component link(String title, String command) {
		return Component.text(" [" + title + "]", YELLOW).clickEvent(ClickEvent.runCommand(command));
	}

	void invite(Player player) {
		player.sendMessage(Component.text("岁华灯市  ✦  北京时间元旦零点，朝北仰望", GOLD)
			.append(Component.newline()).append(link("主城灯市", "hub")).append(link("星际巨构", "mega"))
			.append(link("烟花预演／回放", "newyear preview"))
			.append(link("锦鲤迎春", "newyear koi")).append(link("锦鲤图鉴", "newyear koi book"))
			.append(link("新年抽签", "newyear fortune"))
			.append(link("零点红包安排", "newyear midnight"))
			.append(link("我的称号", "newyear titles"))
			.append(link("合影打卡", "newyear photo"))
			.append(link("新年许愿树", "newyear wish"))
			.append(link("猜灯谜", "newyear riddle"))
			.append(link("主城音乐", "newyear music"))
			.append(link("活动摊 · 纪念品", "newyear shop"))
			.append(Component.newline()).append(link("我的年报", "newyear report"))
			.append(link("年终特刊", "newyear special")).append(link("阿福致辞", "newyear greeting")));
		if (Bukkit.getPluginManager().isPluginEnabled("ceremony"))
			player.sendMessage(link("年度盛典 · 入场投票", "ceremony guest").append(link("荣誉殿堂", "ceremony hall")));
	}

	private void greet(Player player) {
		experience(player, "greeting");
		YearRecord record = archive.get(player);
		String line = record == null ? "初次见面，铺子门口的灯也给你留了一盏。"
			: record.bells() > 0 ? "账上没写的事，钟声倒记得。你这一年敲了 " + record.bells() + " 次钟。"
			: record.fish() > 0 ? "你这一年钓到 " + record.fish() + " 条鱼。下回收竿，来铺子里喝口热茶吧。"
			: record.diamonds() > 0 ? "你挖过 " + record.diamonds() + " 块钻石矿。今晚别往地下找亮光啦，抬头看。"
			: "这一年能在这里遇见你，就是我开张以来最好的生意。";
		player.sendMessage(Component.text("【阿福的新年致辞】", GOLD)
			.append(Component.text("  " + player.getName() + "，过年好！\n", YELLOW))
			.append(Component.text("刚来时我只会在聊天栏招呼人，后来有了铺子，学会了盘库存，也学会了还价。\n"
				+ line + "\n愿你新的一年，出门满载，回家有灯。来年见面，咱们接着聊。", WHITE))
			.append(Component.newline()).append(link("读年终特刊", "newyear special")));
	}

	private void report(Player player) {
		YearRecord record = archive.get(player);
		if (record == null) {
			player.sendMessage(Component.text("没有找到你的 2026 存档，欢迎从这里认识这座城。", GOLD)
				.append(link("读年终特刊", "newyear special")));
			return;
		}
		experience(player, "report");
		player.openBook(YearBooks.book("你的方块时光",
			record.pages(player.getName(), FestivalClock.now() < FestivalClock.MIDNIGHT)));
	}

	@EventHandler
	public void join(PlayerJoinEvent event) {
		Player player = event.getPlayer();
		if ("hub".equals(player.getWorld().getName())) experience(player, "city");
		if (!Bukkit.getPluginManager().isPluginEnabled("bulletin") && FestivalClock.now() < WEEK_END)
			Bukkit.getScheduler().runTaskLater(this, () -> {
				if (player.isOnline()) invite(player);
			}, 50);
	}

	void experience(Player p, String id) {
		if (tokens != null) tokens.milestone(p, EventTokenService.Action.EXPERIENCE, id);
	}

	@EventHandler
	public void enterCity(org.bukkit.event.player.PlayerChangedWorldEvent event) {
		if ("hub".equals(event.getPlayer().getWorld().getName())) experience(event.getPlayer(), "city");
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (args.length>0 && args[0].equalsIgnoreCase("koi")) {
			if (tokens==null || tokens.koi==null) sender.sendMessage("锦鲤迎春暂不可用。");
			else if (sender instanceof Player p) tokens.koi.menu.open(p,args.length>1 ? args[1] : "");
			else sender.sendMessage(tokens.koi.check());
			return true;
		}
		if (args.length > 0 && (args[0].equalsIgnoreCase("shop") || args[0].equalsIgnoreCase("admin"))) {
			if (sender instanceof org.bukkit.command.ConsoleCommandSender && args.length==2 && args[0].equals("admin") && args[1].equals("extend-january")){
				try{tokens.extendJanuary();sender.sendMessage("已核对灯市续期与独立红包期限");}
				catch(Exception ex){sender.sendMessage("续期失败 "+ex.getMessage());}
				return true;
			}
			if (shop == null) sender.sendMessage("活动摊结算暂不可用。");
			else {
				shop.command(sender, args);
				if (args.length > 1 && args[0].equalsIgnoreCase("admin") && args[1].equalsIgnoreCase("check")
					&& sender.hasPermission("newyear.admin") && spots != null) {
					sender.sendMessage(spots.status());
					sender.sendMessage("灯市截止 "+FestivalSettings.time(tokens.settings.end())+" · 红包截止 "+FestivalSettings.time(tokens.settings.midnightEnd()));
					if (tokens.koi!=null) sender.sendMessage(tokens.koi.check());
					sender.sendMessage(midnight.status());
				}
			}
			return true;
		}
		if (args.length > 0 && args[0].equalsIgnoreCase("music")) {
			if (music != null) music.command(sender, args);
			else sender.sendMessage("主城音乐暂不可用。");
			return true;
		}
		String action = args.length == 1 ? args[0].toLowerCase(Locale.ROOT) : "";
		if (action.equals("preview")) {
			sender.sendMessage(gala.preview(sender instanceof Player p ? p : null));
		} else if (action.equals("status")) {
			sender.sendMessage(gala.status());
		} else if (List.of("install", "check", "remove").contains(action) && sender.hasPermission("newyear.admin")) {
			try {
				var world = Bukkit.getWorld("hub");
				if (world != null && world.getPersistentDataContainer().has(new NamespacedKey("hub", "grand_city"))) {
					sender.sendMessage("岁华城已接管灯市，旧版装修快照已停用。请用 /hub check 查看。");
				} else {
					sender.sendMessage(market.run(world, action));
				}
				if (action.equals("check")) sender.sendMessage(archive.summary() + " · 年报试排 "
					+ archive.checkedPages() + " 页 · 特刊 " + chronicle.pages().size() + " 页");
			} catch (IOException ex) {
				getLogger().log(Level.SEVERE, "灯市快照操作失败", ex);
				sender.sendMessage("请检查灯市快照与日志");
			}
		} else if (sender instanceof Player p) {
			switch (action) {
				case "honors" -> {
					if (titles != null) titles.gallery(p, 0);
					else p.sendMessage("荣誉收藏暂不可用。");
				}
				case "titles" -> {
					if (titles != null) titles.open(p);
					else p.sendMessage("称号收藏暂不可用。");
				}
				case "midnight" -> {
					if (tokens != null) midnight.open(p, tokens);
					else p.sendMessage("红包结算暂不可用。");
				}
				case "wish", "photo", "fortune", "riddle" -> {
					if (spots != null) spots.travel(p, action);
					else p.sendMessage("灯市暂不可用。");
				}
				case "report" -> report(p);
				case "special" -> { p.openBook(chronicle); experience(p, "special"); }
				case "greeting" -> greet(p);
				default -> invite(p);
			}
		} else sender.sendMessage(gala.status());
		return true;
	}
}
