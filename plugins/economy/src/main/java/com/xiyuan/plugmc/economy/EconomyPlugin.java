package com.xiyuan.plugmc.economy;

import com.xiyuan.plugmc.economy.api.EconomyAuditService;
import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.economy.api.MerchantAccountService;
import com.xiyuan.plugmc.economy.api.EconomyTransactionEvent;
import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import com.xiyuan.plugmc.economy.api.TradeBoard;
import com.xiyuan.plugmc.economy.api.TradeMenus;
import com.xiyuan.plugmc.economy.auction.AuctionCommand;
import com.xiyuan.plugmc.economy.auction.AuctionConfig;
import com.xiyuan.plugmc.economy.auction.AuctionService;
import com.xiyuan.plugmc.economy.bank.BankCommand;
import com.xiyuan.plugmc.economy.bank.BankConfig;
import com.xiyuan.plugmc.economy.bank.BankService;
import com.xiyuan.plugmc.economy.gui.AuctionGui;
import com.xiyuan.plugmc.economy.gui.BankGui;
import com.xiyuan.plugmc.economy.gui.ChatPrompt;
import com.xiyuan.plugmc.economy.gui.EconomyMenuHolder;
import com.xiyuan.plugmc.economy.gui.MailGui;
import com.xiyuan.plugmc.economy.gui.MarketGui;
import com.xiyuan.plugmc.economy.gui.MenuListener;
import com.xiyuan.plugmc.economy.gui.OrderGui;
import com.xiyuan.plugmc.economy.gui.ShopGui;
import com.xiyuan.plugmc.economy.gui.TradeGui;
import com.xiyuan.plugmc.economy.internal.EconomyConfig;
import com.xiyuan.plugmc.economy.internal.EconomyAuditServiceImpl;
import com.xiyuan.plugmc.economy.internal.EconomyServiceImpl;
import com.xiyuan.plugmc.economy.internal.EconomyStore;
import com.xiyuan.plugmc.economy.internal.MerchantAccountServiceImpl;
import com.xiyuan.plugmc.economy.internal.LedgerService;
import com.xiyuan.plugmc.economy.internal.ShopCatalogServiceImpl;
import com.xiyuan.plugmc.economy.internal.TradeBoardImpl;
import com.xiyuan.plugmc.economy.internal.TradeMenusImpl;
import com.xiyuan.plugmc.economy.mail.MailCommand;
import com.xiyuan.plugmc.economy.mail.MailConfig;
import com.xiyuan.plugmc.economy.mail.MailService;
import com.xiyuan.plugmc.economy.market.MarketCommand;
import com.xiyuan.plugmc.economy.market.MarketConfig;
import com.xiyuan.plugmc.economy.market.MarketService;
import com.xiyuan.plugmc.economy.order.OrderCommand;
import com.xiyuan.plugmc.economy.order.OrderConfig;
import com.xiyuan.plugmc.economy.order.OrderService;
import com.xiyuan.plugmc.economy.reward.RewardCommand;
import com.xiyuan.plugmc.economy.reward.RewardConfig;
import com.xiyuan.plugmc.economy.reward.RewardService;
import com.xiyuan.plugmc.economy.shop.GoodsConfig;
import com.xiyuan.plugmc.economy.shop.ShopCommand;
import com.xiyuan.plugmc.economy.shop.ShopConfig;
import com.xiyuan.plugmc.economy.shop.ShopService;
import com.xiyuan.plugmc.economy.trade.TradeCommand;
import com.xiyuan.plugmc.economy.trade.TradeManager;
import com.xiyuan.plugmc.economy.vault.VaultCommand;
import com.xiyuan.plugmc.economy.vault.VaultListener;
import com.xiyuan.plugmc.economy.vault.VaultService;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.logging.Level;

public final class EconomyPlugin extends JavaPlugin implements Listener {
	private EconomyConfig config;
	private EconomyStore store;
	private LedgerService ledger;
	private EconomyServiceImpl economyService;
	private EconomyAuditServiceImpl auditService;
	private MarketService marketService;
	private MailService mailService;
	private OrderService orderService;
	private AuctionService auctionService;
	private TradeBoardImpl tradeBoard;
	private TradeMenusImpl tradeMenus;
	private TradeManager tradeManager;
	private BankService bankService;
	private ShopCatalogServiceImpl shopCatalogService;
	private MerchantAccountServiceImpl merchantAccountService;
	private VaultService vaultService;
	private BukkitTask snapshotTask;
	private BukkitTask marketTask;
	private BukkitTask mailTask;
	private BukkitTask orderTask;
	private BukkitTask auctionTask;
	private BukkitTask auctionReminderTask;
	private BukkitTask orderReminderTask;
	private BukkitTask rewardTask;

	@Override
	public void onEnable() {
		saveDefaultConfig();
		try {
			config = EconomyConfig.load(getConfig());
			store = new EconomyStore(this, config);
			ledger = new LedgerService(store, config);
			ledger.setTransactionListener((reason, ref, sequence, entries) ->
				Bukkit.getPluginManager().callEvent(new EconomyTransactionEvent(
					reason,
					ref,
					sequence,
					entries.stream()
						.map(entry -> new EconomyTransactionEvent.Entry(entry.account(), entry.delta()))
						.toList()
				))
			);
			economyService = new EconomyServiceImpl(ledger, config, store);
			Bukkit.getServicesManager().register(
				EconomyService.class,
				economyService,
				this,
				ServicePriority.Normal
			);
			auditService = new EconomyAuditServiceImpl(ledger, store, config);
			Bukkit.getServicesManager().register(
				EconomyAuditService.class,
				auditService,
				this,
				ServicePriority.Normal
			);
			getServer().getPluginManager().registerEvents(this, this);

			RewardService rewardService = new RewardService(
				this,
				ledger,
				store,
				RewardConfig.load(getConfig(), config.decimalPlaces())
			);
			rewardTask = rewardService.startTask();

			EconomyCommand command = new EconomyCommand(
				this,
				economyService,
				ledger,
				store,
				config,
				auditService,
				rewardService
			);
			registerCommand("money", command);
			registerCommand("pay", command);
			registerCommand("eco", command);
			registerCommand("baltop", command);
			registerCommand("daily", new RewardCommand(rewardService, ledger));

			ShopConfig shopConfig = ShopConfig.load(getConfig());
			GoodsConfig goodsConfig = GoodsConfig.load(this, shopConfig, config.decimalPlaces());
			ShopService shopService = new ShopService(this, ledger, store, shopConfig, goodsConfig);
			bankService = new BankService(this, shopService, BankConfig.load(getConfig()), config.decimalPlaces());
			shopService.setBank(bankService);
			bankService.load();
			shopCatalogService = new ShopCatalogServiceImpl(shopService);
			Bukkit.getServicesManager().register(
				ShopCatalogService.class,
				shopCatalogService,
				this,
				ServicePriority.Normal
			);
			merchantAccountService = new MerchantAccountServiceImpl(ledger, config.decimalPlaces(), shopConfig.taxPercent() / 100.0);
			Bukkit.getServicesManager().register(
				MerchantAccountService.class,
				merchantAccountService,
				this,
				ServicePriority.Normal
			);
			ChatPrompt chatPrompt = new ChatPrompt(this);
			ShopGui shopGui = new ShopGui(shopService, bankService, chatPrompt);
			BankGui bankGui = new BankGui(bankService);
			getServer().getPluginManager().registerEvents(new MenuListener(this), this);
			registerCommand("shop", new ShopCommand(shopService, shopGui));
			registerCommand("bank", new BankCommand(bankService, bankGui));

			// 回收箱：箱子/木桶绑定玩家后，往里放的物品自动进建材银行或卖到官方商店
			vaultService = new VaultService(this, shopService, bankService, economyService);
			getServer().getPluginManager().registerEvents(new VaultListener(vaultService), this);
			registerCommand("vault", new VaultCommand(vaultService, bankService, economyService));
			// 结算信息不逐条发：漏斗灌料会连着触发很多次，攒起来定时合并成一条
			vaultService.startReportTask(getConfig().getInt("vault.report-interval-seconds", 15));

			getServer().getPluginManager().registerEvents(chatPrompt, this);

			MailConfig mailConfig = MailConfig.load(getConfig());
			mailService = new MailService(this, store, ledger, mailConfig);
			MarketConfig marketConfig = MarketConfig.load(getConfig(), config.decimalPlaces());
			marketService = new MarketService(this, ledger, store, mailService, marketConfig);
			// 三个界面留引用：商业街要能按摊主直接打开它们（见 TradeMenus）
			MarketGui marketGui = new MarketGui(marketService, chatPrompt);
			registerCommand("market", new MarketCommand(marketService, marketGui));
			registerCommand("mail", new MailCommand(mailService, new MailGui(mailService)));
			orderService = new OrderService(
				this,
				ledger,
				store,
				mailService,
				OrderConfig.load(getConfig(), config.decimalPlaces())
			);
			OrderGui orderGui = new OrderGui(orderService, chatPrompt);
			registerCommand("order", new OrderCommand(orderService, orderGui));
			auctionService = new AuctionService(
				this,
				ledger,
				store,
				mailService,
				AuctionConfig.load(getConfig(), config.decimalPlaces())
			);
			AuctionGui auctionGui = new AuctionGui(auctionService, chatPrompt);
			registerCommand("auction", new AuctionCommand(auctionService, auctionGui));
			tradeManager = new TradeManager(this);
			getServer().getPluginManager().registerEvents(tradeManager, this);
			registerCommand("trade", new TradeCommand(tradeManager, new TradeGui(tradeManager)));

			// 三类交易的只读聚合视图，供主城商业街等外部插件实时展示
			tradeBoard = new TradeBoardImpl(marketService, orderService, auctionService);
			Bukkit.getServicesManager().register(
				TradeBoard.class,
				tradeBoard,
				this,
				ServicePriority.Normal
			);
			// 按摊主打开交易界面：商业街点人偶时用，界面仍是上面那三个
			tradeMenus = new TradeMenusImpl(marketGui, auctionGui, orderGui);
			Bukkit.getServicesManager().register(
				TradeMenus.class,
				tradeMenus,
				this,
				ServicePriority.Normal
			);
			marketTask = marketService.startExpiryTask();
			mailTask = mailService.startExpiryTask();
			orderTask = orderService.startExpiryTask();
			orderReminderTask = orderService.startReminderTask();
			auctionTask = auctionService.startSettlementTask();
			auctionReminderTask = auctionService.startReminderTask();

			long interval = config.snapshotIntervalSeconds() * 20L;
			snapshotTask = getServer().getScheduler().runTaskTimer(this, () -> {
				try {
					store.snapshot();
				} catch (RuntimeException exception) {
					getLogger().log(Level.SEVERE, "定时保存经济数据失败", exception);
				}
			}, interval, interval);

			getLogger().info("经济系统 已启用（账本 + 快照模式，数据目录：" + getDataFolder() + "）");
		} catch (RuntimeException exception) {
			getLogger().log(Level.SEVERE, "经济系统启动失败，插件将被禁用", exception);
			getServer().getPluginManager().disablePlugin(this);
		}
	}

	@Override
	public void onDisable() {
		if (snapshotTask != null) {
			snapshotTask.cancel();
			snapshotTask = null;
		}
		if (marketTask != null) {
			marketTask.cancel();
			marketTask = null;
		}
		if (mailTask != null) {
			mailTask.cancel();
			mailTask = null;
		}
		if (orderTask != null) {
			orderTask.cancel();
			orderTask = null;
		}
		if (auctionTask != null) {
			auctionTask.cancel();
			auctionTask = null;
		}
		if (auctionReminderTask != null) {
			auctionReminderTask.cancel();
			auctionReminderTask = null;
		}
		if (orderReminderTask != null) {
			orderReminderTask.cancel();
			orderReminderTask = null;
		}
		if (rewardTask != null) {
			rewardTask.cancel();
			rewardTask = null;
		}
		if (tradeManager != null) {
			tradeManager.closeAll();
			tradeManager = null;
		}
		if (shopCatalogService != null) {
			Bukkit.getServicesManager().unregister(ShopCatalogService.class, shopCatalogService);
			shopCatalogService.shutdown();
			shopCatalogService = null;
		}
		if (merchantAccountService != null) {
			Bukkit.getServicesManager().unregister(MerchantAccountService.class, merchantAccountService);
			merchantAccountService = null;
		}
		if (bankService != null) {
			bankService.save();
			bankService = null;
		}
		if (vaultService != null) {
			// 停服前把没发出去的结算信息发掉，否则玩家白攒一轮
			vaultService.stopReportTask();
			vaultService = null;
		}
		for (Player player : Bukkit.getOnlinePlayers()) {
			if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof EconomyMenuHolder) {
				player.closeInventory();
			}
		}
		if (store != null) {
			try {
				store.close();
			} catch (RuntimeException exception) {
				getLogger().log(Level.SEVERE, "关闭经济数据存储失败", exception);
			}
			store = null;
		}
		if (tradeBoard != null) {
			Bukkit.getServicesManager().unregister(TradeBoard.class, tradeBoard);
			tradeBoard = null;
		}
		if (tradeMenus != null) {
			Bukkit.getServicesManager().unregister(TradeMenus.class, tradeMenus);
			tradeMenus = null;
		}
		if (economyService != null) {
			Bukkit.getServicesManager().unregister(EconomyService.class, economyService);
			economyService = null;
		}
		if (auditService != null) {
			Bukkit.getServicesManager().unregister(EconomyAuditService.class, auditService);
			auditService = null;
		}
		getLogger().info("经济系统 已停用");
	}

	@EventHandler
	public void onPlayerJoin(PlayerJoinEvent event) {
		if (economyService == null || store == null) {
			return;
		}
		economyService.createAccount(event.getPlayer().getUniqueId());
		store.touch(event.getPlayer().getUniqueId(), event.getPlayer().getName());
		if (marketService != null) {
			marketService.reconcile(event.getPlayer());
		}
		if (mailService != null) {
			mailService.notify(event.getPlayer());
		}
		if (vaultService != null) {
			// 离线期间攒下的回收箱结算信息，一上线就告诉他，别等下个周期
			vaultService.flushReports();
		}
	}

	@EventHandler
	public void onPlayerQuit(PlayerQuitEvent event) {
		if (store != null) {
			store.touch(event.getPlayer().getUniqueId(), event.getPlayer().getName());
		}
	}

	private void registerCommand(String name, CommandExecutor executor) {
		var pluginCommand = getCommand(name);
		if (pluginCommand == null) {
			getLogger().warning("plugin.yml 缺少命令定义：" + name);
			return;
		}
		pluginCommand.setExecutor(executor);
		if (executor instanceof TabCompleter completer) {
			pluginCommand.setTabCompleter(completer);
		}
	}
}
