package com.xiyuan.plugmc.shopkeeper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** 阿福 GUI 商店：直接按默认价买卖，也提供议价入口。所有按钮只读展示，真实交易由阿福插件主线程校验并记账。 */
final class ShopkeeperShopGui implements Listener {
	private static final int PAGE_SIZE = 45;
	private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
	private final ShopkeeperPlugin plugin;

	ShopkeeperShopGui(ShopkeeperPlugin plugin) { this.plugin = plugin; }

	private static final class Holder implements InventoryHolder {
		final Inventory inventory;
		final Map<Integer, BiConsumer<Player, ClickType>> actions = new HashMap<>();
		int page; String filter = ""; String mode = "menu";
		Holder(String title, int rows) { this.inventory = Bukkit.createInventory(this, rows * 9, LEGACY.deserialize(title)); }
		@Override public Inventory getInventory() { return inventory; }
	}

	void openMenu(Player player) {
		Holder h = new Holder("&8阿福的铺子", 3);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		h.inventory.setItem(4, icon(Material.GOLD_INGOT, "&6阿福的铺子", List.of(
			"&7真实库存 & 真实账本",
			"&7店主现金：&e" + plugin.formatMoney(plugin.merchantBalance()),
			"&7店主库存：&f" + plugin.merchantStockKinds() + " 种 / " + plugin.merchantStockUnits() + " 件")));
		set(h, 10, Material.EMERALD, "&a我要买", List.of("&7按默认价直接购买", "&8点击浏览出售品"), (p,c) -> openBuy(p, 0));
		set(h, 12, Material.HOPPER, "&6我要卖", List.of("&7只展示阿福本周愿意收购的、有销路的货物", "&8按商定收购价直接卖，每周收购件数有限"), (p,c) -> openSell(p, 0));
		set(h, 14, Material.BOOK, "&e讨价还价", List.of("&7先浏览商品，或直接聊天：", "&f/sk 我要买 8 个火把，每件0.85金币", "&7店主会在库存和底线内还价", "&7确认前不会扣款"), (p,c) -> { p.closeInventory(); p.sendMessage(LEGACY.deserialize("&e直接输入 /sk 我想买 <数量> 个 <商品>，每件 <价格> 金币，行吗？")); });
		set(h, 16, Material.CHEST, "&b我的背包", List.of("&7查看余额和可卖物品"), (p,c) -> { p.closeInventory(); p.performCommand("sk sell"); });
		set(h, 22, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		player.openInventory(h.inventory);
	}

	void openBuy(Player player, int page) { openList(player, "buy", page); }
	void openSell(Player player, int page) { openList(player, "sell", page); }

	private void openList(Player player, String mode, int page) {
		List<MerchantBook.Entry> entries = mode.equals("buy") ? plugin.merchantShopEntries() : plugin.merchantBuybackEntries();
		int pageCount = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int current = Math.max(0, Math.min(page, pageCount - 1));
		Holder h = new Holder("&8" + (mode.equals("buy") ? "阿福卖场" : "阿福收购") + " &7" + (current + 1) + "/" + pageCount, 6);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		h.mode = mode; h.page = current;
		int start = current * PAGE_SIZE;
		for (int i = 0; i < PAGE_SIZE && start + i < entries.size(); i++) {
			MerchantBook.Entry e = entries.get(start + i);
			boolean buy = mode.equals("buy");
			BigDecimal per = plugin.merchantPrice(e, buy);
			if (per == null || per.signum() <= 0) continue;
			List<String> lore = new ArrayList<>();
			if (buy) {
				lore.add("&7售价：&e" + plugin.formatMoney(per) + " &7/ 个");
				lore.add("&7店主库存：&f" + e.stock + " &7个");
				lore.add("&8店主本周推荐上架 · 点击查看");
			} else {
				long remaining = Math.max(0, e.buyLimit - e.boughtQty);
				lore.add("&7商定收购价：&e" + plugin.formatMoney(per) + " &7/ 个");
				lore.add("&7本周还可收：&e" + remaining + " &7件 &8(上限 " + Math.max(0, e.buyLimit) + " / 已收 " + Math.max(0, e.boughtQty) + ")");
				lore.add("&7店主现金：&e" + plugin.formatMoney(plugin.merchantBalance()));
				lore.add("&7背包中：&f" + plugin.countPlayerItem(player, e.itemId) + " 个");
				lore.add("&8点击查看详情");
			}
			set(h, i, materialOf(e), "&f" + e.displayName + " &8(" + e.itemId + ")", lore, (p,c) -> openItem(p, e.itemId, mode, current));
		}
		if (current > 0) set(h, 45, Material.ARROW, "&e上一页", List.of(), (p,c) -> openList(p, mode, current - 1));
		else clear(h, 45);
		set(h, 49, Material.ARROW, "&e返回", List.of(), (p,c) -> openMenu(p));
		if (current + 1 < pageCount) set(h, 53, Material.ARROW, "&e下一页", List.of(), (p,c) -> openList(p, mode, current + 1));
		else clear(h, 53);
		set(h, 48, Material.GOLD_INGOT, "&6店主钱包：&e" + plugin.formatMoney(plugin.merchantBalance()), List.of("&7和店主交易会真实扣款/入账"), null);
		if (mode.equals("sell") && entries.isEmpty()) {
			set(h, 22, Material.BARRIER, "&c阿福本周不收购", List.of("&7他只收有把握转卖赚钱的货，不好卖的货不收"), null);
		}
		player.openInventory(h.inventory);
	}

	private void openItem(Player player, String itemId, String mode, int page) {
		MerchantBook.Entry e = plugin.merchantEntry(itemId);
		if (e == null) { openList(player, mode, page); return; }
		boolean buy = mode.equals("buy");
		BigDecimal per = plugin.merchantPrice(e, buy);
		Holder h = new Holder("&8" + e.displayName + (buy ? " · 购买" : " · 出售"), 5);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		h.mode = mode; h.page = page;
		h.inventory.setItem(4, icon(materialOf(e), "&f" + e.displayName, List.of(
			"&7默认" + (buy ? "售价" : "收购价") + "：&e" + plugin.formatMoney(per),
			buy ? "&7店主库存：&f" + e.stock : "&7店主现金：&e" + plugin.formatMoney(plugin.merchantBalance()),
			buy ? "&7你的余额：&e" + plugin.formatMoney(plugin.playerBalance(player)) : "&7你背包里有：&f" + plugin.countPlayerItem(player, itemId))));
		if (buy) {
			if (e.stock <= 0 || !e.listed) {
				set(h, 20, Material.BARRIER, "&c缺货 / 已下架", List.of("&7店主暂时没有上架这项"), null);
			} else {
				set(h, 20, Material.LIME_STAINED_GLASS_PANE, "&a买 1 个", buyLore(player, e, 1), (p,c) -> directBuy(p, itemId, 1));
				if (e.stock >= 16) set(h, 21, Material.LIME_STAINED_GLASS_PANE, "&a买 16 个", buyLore(player, e, 16), (p,c) -> directBuy(p, itemId, 16)); else clear(h, 21);
				if (e.stock >= 64) set(h, 22, Material.LIME_STAINED_GLASS_PANE, "&a买 64 个", buyLore(player, e, 64), (p,c) -> directBuy(p, itemId, 64)); else clear(h, 22);
			}
		} else {
			long remaining = Math.max(0, e.buyLimit - e.boughtQty);
			if (!e.buyback) {
				set(h, 20, Material.BARRIER, "&c阿福本周不收购", List.of("&7他只收有把握转卖赚钱的货", "&8不好卖、没有销路的货不收"), null);
			} else if (remaining <= 0) {
				set(h, 20, Material.BARRIER, "&c本周收购名额已用完", List.of("&7这项本周最多收 " + Math.max(0, e.buyLimit) + " 件，已收 " + Math.max(0, e.boughtQty) + " 件", "&8等下周复盘后额度会重置"), null);
			} else {
				set(h, 20, Material.RED_STAINED_GLASS_PANE, "&6卖 1 个", sellLore(player, e, 1), (p,c) -> directSell(p, itemId, 1));
				if (remaining >= 16) set(h, 21, Material.RED_STAINED_GLASS_PANE, "&6卖 16 个", sellLore(player, e, 16), (p,c) -> directSell(p, itemId, 16)); else clear(h, 21);
				if (remaining >= 64) set(h, 22, Material.RED_STAINED_GLASS_PANE, "&6卖 64 个", sellLore(player, e, 64), (p,c) -> directSell(p, itemId, 64)); else clear(h, 22);
			}
		}
		set(h, 30, Material.BOOK, "&e讨价还价", List.of("&7在聊天栏提出你的价格", "&7店主会在底线和库存内还价", "&7点击后输入数量/价"), (p,c) -> startBargain(p, e, buy));
		set(h, 36, Material.ARROW, "&e返回列表", List.of(), (p,c) -> openList(p, mode, page));
		set(h, 44, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		player.openInventory(h.inventory);
	}

	/** 点击聊天栏报价链接后的交易菜单：展示这张报价的详细金额，提供确认/取消按钮。 */
	void openOffer(Player player, String offerId) {
		OfferBook.Offer offer = plugin.offerSnapshot(offerId);
		if (offer == null || !offer.playerId.equals(player.getUniqueId().toString())) { player.sendMessage(LEGACY.deserialize("&c找不到你的这张报价单。")); return; }
		MerchantBook.Entry e = plugin.merchantEntry(offer.itemId);
		boolean buy = !"sell".equals(offer.side);
		Holder h = new Holder("&8阿福报价单 &7" + offer.id, 5);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		BigDecimal unit = new BigDecimal(offer.unitPrice), goods = new BigDecimal(offer.goodsTotal), tax = new BigDecimal(offer.tax), charge = new BigDecimal(offer.charge);
		String status = "OPEN".equals(offer.status) ? "&a等待你确认" : "DONE".equals(offer.status) ? "&2已成交" : "EXPIRED".equals(offer.status) ? "&c已过期" : "&7已取消/处理中";
		List<String> info = new ArrayList<>();
		info.add("&7商品：&f" + offer.displayName + " &8(" + offer.itemId + ")");
		info.add("&7数量：&f" + offer.quantity);
		info.add("&7商定单价：&e" + unit.toPlainString() + " &7金币");
		info.add("&7货款：&e" + goods.toPlainString() + " &7金币");
		info.add("&7交易税：&e" + tax.toPlainString() + " &7金币");
		info.add(buy ? "&7你需要支付：&6" + charge.toPlainString() + " &7金币" : "&7你到手：&6" + charge.toPlainString() + " &7金币（已扣税）");
		info.add("&7状态：" + status);
		info.add("&8报价有限期，过期需重新跟阿福讲价。");
		h.inventory.setItem(13, icon(materialOf(e), "&6" + (buy ? "购买报价单" : "出售报价单"), info));
		if ("OPEN".equals(offer.status)) {
			set(h, 29, Material.LIME_STAINED_GLASS_PANE, buy ? "&a&l确认购买" : "&a&l确认卖给店主", List.of("&7点击立即按以上价格成交", "&8只会成交一次"), (p,c) -> { p.closeInventory(); plugin.confirmOfferFromGui(p, offerId); });
			set(h, 33, Material.RED_STAINED_GLASS_PANE, "&c取消报价", List.of("&7放弃这张报价单"), (p,c) -> { p.closeInventory(); p.performCommand("sk cancel " + offerId); });
		}
		set(h, 40, Material.ARROW, "&e返回商店", List.of(), (p,c) -> openBuy(p, 0));
		set(h, 44, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		player.openInventory(h.inventory);
	}

	private void startBargain(Player p, MerchantBook.Entry e, boolean buy) {
		p.closeInventory();
		String verb = buy ? "买" : "卖";
		p.sendMessage(LEGACY.deserialize("&e请直接打字告诉我：我想" + verb + "多少" + e.displayName + "，每件多少金币。例如："));
		p.sendMessage(LEGACY.deserialize("&f/sk 我想" + verb + " 8 个" + e.displayName + "，每件 " + (buy ? plugin.merchantPrice(e, true) : plugin.merchantPrice(e, false)) + " 金币，便宜点行吗？"));
	}

	private void directBuy(Player p, String itemId, int qty) {
		ShopkeeperPlugin.TradeOutcome out;
		try { out = plugin.directBuy(p, itemId, qty); } catch (RuntimeException e) { out = new ShopkeeperPlugin.TradeOutcome(false, "交易过程出错，未成交", itemId, 0, null); }
		p.sendMessage(LEGACY.deserialize(out.success() ? "&a已买好。 &7" + out.message() : "&c没买成。 &7" + out.message()));
		openItem(p, itemId, "buy", 0);
	}
	private void directSell(Player p, String itemId, int qty) {
		ShopkeeperPlugin.TradeOutcome out;
		try { out = plugin.directSell(p, itemId, qty); } catch (RuntimeException e) { out = new ShopkeeperPlugin.TradeOutcome(false, "交易过程出错，未成交", itemId, 0, null); }
		p.sendMessage(LEGACY.deserialize(out.success() ? "&a已卖出。 &7" + out.message() : "&c没卖成。 &7" + out.message()));
		openItem(p, itemId, "sell", 0);
	}

	private List<String> buyLore(Player p, MerchantBook.Entry e, int qty) {
		BigDecimal goods = plugin.merchantPrice(e, true).multiply(BigDecimal.valueOf(qty));
		BigDecimal tax = plugin.taxFor(goods);
		return List.of("&7货款 &e" + plugin.formatMoney(goods) + " &7+ 税 " + plugin.formatMoney(tax),
			"&7共付 &e" + plugin.formatMoney(goods.add(tax)), "&7余额 &f" + plugin.formatMoney(plugin.playerBalance(p)), "&8默认价，点击直接成交");
	}
	private List<String> sellLore(Player p, MerchantBook.Entry e, int qty) {
		BigDecimal gross = plugin.merchantPrice(e, false).multiply(BigDecimal.valueOf(qty));
		BigDecimal tax = plugin.taxFor(gross);
		long remaining = Math.max(0, e.buyLimit - e.boughtQty);
		return List.of("&7商定收购价：&e" + plugin.formatMoney(plugin.merchantPrice(e, false)) + " &7/ 个",
			"&7货款 &e" + plugin.formatMoney(gross) + " &7- 税 " + plugin.formatMoney(tax),
			"&7到手 &e" + plugin.formatMoney(gross.subtract(tax)), "&7背包 &f" + plugin.countPlayerItem(p, e.itemId) + " 个",
			"&7本周还可收 &e" + remaining + " &7件", "&8按商定收购价，点击直接成交");
	}

	private static Material materialOf(MerchantBook.Entry e) {
		try { return Material.matchMaterial(e.material); } catch (RuntimeException ignored) { return Material.STONE; }
	}

	private ItemStack icon(Material material, String name, List<String> lore) {
		ItemStack stack = new ItemStack(material == null ? Material.STONE : material);
		ItemMeta meta = stack.getItemMeta();
		if (meta != null) {
			meta.displayName(LEGACY.deserialize(name));
			if (lore != null && !lore.isEmpty()) meta.lore(lore.stream().map(LEGACY::deserialize).toList());
			stack.setItemMeta(meta);
		}
		return stack;
	}
	private void fill(Holder h, Material m) { for (int i = 0; i < h.inventory.getSize(); i++) if (h.inventory.getItem(i) == null) h.inventory.setItem(i, icon(m, " ", List.of())); }
	private void set(Holder h, int slot, Material material, String name, List<String> lore, BiConsumer<Player, ClickType> action) {
		h.inventory.setItem(slot, icon(material, name, lore));
		if (action != null) h.actions.put(slot, action);
	}
	private void clear(Holder h, int slot) { h.inventory.setItem(slot, null); }

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onClick(InventoryClickEvent event) {
		if (!(event.getView().getTopInventory().getHolder(false) instanceof Holder h)) return;
		event.setCancelled(true);
		if (!(event.getWhoClicked() instanceof Player p)) return;
		int raw = event.getRawSlot();
		if (raw >= 0 && raw < h.inventory.getSize()) {
			BiConsumer<Player, ClickType> action = h.actions.get(raw);
			if (action != null) action.accept(p, event.getClick());
		}
	}
	@EventHandler(priority = EventPriority.HIGHEST)
	public void onDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory().getHolder(false) instanceof Holder) event.setCancelled(true);
	}
}
