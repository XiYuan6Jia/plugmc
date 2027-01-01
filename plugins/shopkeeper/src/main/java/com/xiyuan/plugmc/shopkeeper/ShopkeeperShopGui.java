package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.ui.MenuSound;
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
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** 阿福 GUI 商店：直接按默认价买卖，也提供议价与向阿福推销的入口。所有按钮只读展示，真实交易由阿福插件主线程校验并记账。 */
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
		set(h, 14, Material.BOOK, "&e讨价还价", List.of("&7先挑选商品，再点击详情中的讨价还价", "&7确认报价前不会扣款"), (p,c) -> openBuy(p, 0));
		set(h, 16, Material.BELL, "&d向阿福推销", List.of("&7主动向阿福推销背包里的物品，自己开价、讲理由", "&8即使本周收购页没写，也可以试着说服他", "&7阿福会根据销路与利润决定 接受/还价/拒绝"), (p,c) -> openPitch(p));
		if (plugin.getServer().getPluginManager().isPluginEnabled("server-menu")) {
			set(h, 18, Material.ARROW, "&e返回商店与市场", List.of(), (p,c) -> p.performCommand("server-menu:menu econ-shops"));
		}
		set(h, 26, Material.CHEST, "&b我的背包", List.of("&7查看余额和可卖物品"), (p,c) -> { p.closeInventory(); p.performCommand("sk sell"); });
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
		if (current > 0) set(h, 47, Material.ARROW, "&e上一页", List.of(), (p,c) -> openList(p, mode, current - 1));
		else clear(h, 47);
		set(h, 45, Material.ARROW, "&e返回阿福的铺子", List.of(), (p,c) -> openMenu(p));
		set(h, 49, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		if (current + 1 < pageCount) set(h, 51, Material.ARROW, "&e下一页", List.of(), (p,c) -> openList(p, mode, current + 1));
		else clear(h, 51);
		set(h, 48, Material.GOLD_INGOT, "&6店主钱包：&e" + plugin.formatMoney(plugin.merchantBalance()), List.of("&7和店主交易会真实扣款/入账"), null);
		if (mode.equals("buy") && entries.isEmpty()) {
			set(h, 22, Material.GRAY_DYE, "&7暂时没有在售商品", List.of("&7可以返回铺子查看本周收购"), null);
		}
		if (mode.equals("sell") && entries.isEmpty()) {
			set(h, 22, Material.BARRIER, "&c阿福本周不收购", List.of("&7他只收有把握转卖赚钱的货，不好卖的货不收"), null);
			set(h, 24, Material.BELL, "&d向阿福推销", List.of("&7收购页没写？也可以主动说服阿福收你的货", "&8自己选物品、数量，开价讲理由"), (p,c) -> openPitch(p));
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
				set(h, 20, Material.LIME_STAINED_GLASS_PANE, "&a买 1 个", buyLore(player, e, 1), (p,c) -> directBuy(p, itemId, 1, page));
				if (e.stock >= 16) set(h, 21, Material.LIME_STAINED_GLASS_PANE, "&a买 16 个", buyLore(player, e, 16), (p,c) -> directBuy(p, itemId, 16, page)); else clear(h, 21);
				if (e.stock >= 64) set(h, 22, Material.LIME_STAINED_GLASS_PANE, "&a买 64 个", buyLore(player, e, 64), (p,c) -> directBuy(p, itemId, 64, page)); else clear(h, 22);
			}
		} else {
			long remaining = Math.max(0, e.buyLimit - e.boughtQty);
			if (!e.buyback) {
				set(h, 20, Material.BARRIER, "&c阿福本周不收购", List.of("&7他只收有把握转卖赚钱的货", "&8不好卖、没有销路的货不收"), null);
			} else if (remaining <= 0) {
				set(h, 20, Material.BARRIER, "&c本周收购名额已用完", List.of("&7这项本周最多收 " + Math.max(0, e.buyLimit) + " 件，已收 " + Math.max(0, e.boughtQty) + " 件", "&8等下周复盘后额度会重置"), null);
			} else {
				set(h, 20, Material.RED_STAINED_GLASS_PANE, "&6卖 1 个", sellLore(player, e, 1), (p,c) -> directSell(p, itemId, 1, page));
				if (remaining >= 16) set(h, 21, Material.RED_STAINED_GLASS_PANE, "&6卖 16 个", sellLore(player, e, 16), (p,c) -> directSell(p, itemId, 16, page)); else clear(h, 21);
				if (remaining >= 64) set(h, 22, Material.RED_STAINED_GLASS_PANE, "&6卖 64 个", sellLore(player, e, 64), (p,c) -> directSell(p, itemId, 64, page)); else clear(h, 22);
			}
		}
		set(h, 30, Material.BOOK, "&e讨价还价", List.of("&7在聊天栏提出你的价格", "&7店主会在底线和库存内还价", "&7点击后输入数量/价"), (p,c) -> startBargain(p, e, buy));
		if (!buy) set(h, 32, Material.BELL, "&d向阿福推销这项", List.of("&7即使未计入本周收购/额度用完，也可以开价说服阿福", "&8点击为 1 个开价，由阿福决定接受/还价/拒绝"), (p,c) -> openPitchPrice(p, itemId, 1));
		set(h, 36, Material.ARROW, "&e返回列表", List.of(), (p,c) -> openList(p, mode, page));
		set(h, 44, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		player.openInventory(h.inventory);
	}

	private record PitchItem(MerchantBook.Entry entry, int count) {}

	/** 扫描背包中的普通物品，按商店目录匹配并聚合同一品类的数量；只收无附魔/无自定义名字/lore 的普通物品。 */
	private List<PitchItem> pitchCandidates(Player player) {
		Map<String, MerchantBook.Entry> byMaterial = new HashMap<>();
		for (MerchantBook.Entry e : plugin.merchantEntries()) {
			if (e == null || e.material == null || e.material.isEmpty()) continue;
			byMaterial.putIfAbsent(e.material, e);
		}
		Map<String, Integer> counts = new LinkedHashMap<>();
		Map<String, MerchantBook.Entry> chosen = new HashMap<>();
		ItemStack[] contents = player.getInventory().getStorageContents();
		if (contents != null) for (ItemStack stack : contents) {
			if (stack == null || stack.getAmount() <= 0) continue;
			Material material = stack.getType();
			if (material.isAir() || !material.isItem()) continue;
			if (!stack.isSimilar(new ItemStack(material))) continue;
			MerchantBook.Entry e = byMaterial.get(material.name());
			if (e == null) continue;
			counts.merge(e.itemId, stack.getAmount(), Integer::sum);
			chosen.put(e.itemId, e);
		}
		List<PitchItem> out = new ArrayList<>();
		for (Map.Entry<String, Integer> c : counts.entrySet()) {
			MerchantBook.Entry e = chosen.get(c.getKey());
			if (e != null && c.getValue() > 0) out.add(new PitchItem(e, c.getValue()));
		}
		return out;
	}

	private String sellPriceText(MerchantBook.Entry e) {
		BigDecimal price = plugin.merchantPrice(e, true);
		if (price != null) return plugin.formatMoney(price).toPlainString();
		try { return new BigDecimal(e.sellPrice).setScale(2, RoundingMode.HALF_UP).toPlainString(); } catch (RuntimeException ignored) { return "0.00"; }
	}

	private String buyPriceText(MerchantBook.Entry e) {
		BigDecimal price = plugin.merchantPrice(e, false);
		if (price != null) return plugin.formatMoney(price).toPlainString();
		try { return new BigDecimal(e.buyPrice).setScale(2, RoundingMode.HALF_UP).toPlainString(); } catch (RuntimeException ignored) { return "0.00"; }
	}

	/** 向阿福推销第一步：从背包里选出可推销的普通物品（即使本周收购页未列出或额度已用完也能推销）。 */
	void openPitch(Player player) { openPitchPage(player, 0); }

	private void openPitchPage(Player player, int page) {
		if (player == null) return;
		List<PitchItem> candidates = pitchCandidates(player);
		int pageCount = Math.max(1, (candidates.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int current = Math.max(0, Math.min(page, pageCount - 1));
		Holder h = new Holder("&8向阿福推销 · 选择物品", 6);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		h.mode = "pitch"; h.page = current;
		int start = current * PAGE_SIZE;
		if (candidates.isEmpty()) {
			set(h, 22, Material.BARRIER, "&c背包里没有可推销的商品", List.of("&7只有商店目录里的普通物品才能推销", "&7附魔、自定义名字或带 lore 的物品不算", "&7整理一下背包，或先看看阿福本周收购页"), null);
		} else {
			for (int i = 0; i < PAGE_SIZE && start + i < candidates.size(); i++) {
				PitchItem c = candidates.get(start + i);
				MerchantBook.Entry e = c.entry();
				List<String> lore = new ArrayList<>();
				lore.add("&7你背包里有 &f" + c.count() + " &7个");
				if (e.buyback && e.buyLimit > e.boughtQty) lore.add("&7本周收购页：&a已批准&7，收购价 &e" + buyPriceText(e) + " &7/ 个");
				else lore.add("&e本周收购页：未列出/额度已用完，可主动推销");
				lore.add("&7店主转售价：&e" + sellPriceText(e) + " &7/ 个");
				lore.add("&8点击选择推销数量");
				set(h, i, materialOf(e), "&f" + e.displayName + " &8(" + e.itemId + ")", lore, (p, click) -> openPitchQuantity(p, e.itemId));
			}
		}
		if (current > 0) set(h, 47, Material.ARROW, "&e上一页", List.of(), (p,c) -> openPitchPage(p, current - 1));
		else clear(h, 47);
		set(h, 48, Material.GOLD_INGOT, "&6店主钱包：&e" + plugin.formatMoney(plugin.merchantBalance()), List.of("&7阿福会按自己的现金和库存决定收多少"), null);
		set(h, 45, Material.ARROW, "&e返回阿福的铺子", List.of(), (p,c) -> openMenu(p));
		set(h, 49, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		if (current + 1 < pageCount) set(h, 51, Material.ARROW, "&e下一页", List.of(), (p,c) -> openPitchPage(p, current + 1));
		else clear(h, 51);
		player.openInventory(h.inventory);
	}

	/** 向阿福推销第二步：选择推销数量，只展示不超过可推销上限的候选数量。 */
	void openPitchQuantity(Player player, String itemId) {
		if (player == null) return;
		MerchantBook.Entry e = itemId == null ? null : plugin.merchantEntry(itemId);
		if (e == null) { openPitch(player); return; }
		int cap = Math.max(0, plugin.pitchQuantityCap(player, e));
		int have = plugin.countPlayerItem(player, itemId);
		BigDecimal maxAccept = plugin.pitchMaxAccept(e);
		boolean hasMax = maxAccept != null && maxAccept.signum() > 0;
		Holder h = new Holder("&8向阿福推销 · 选择数量", 4);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		h.mode = "pitch";
		List<String> info = new ArrayList<>();
		info.add("&7你背包里有：&f" + have + " 个");
		if (e.buyback && e.buyLimit > e.boughtQty) info.add("&7本周收购页：&a已批准&7，收购价 &e" + buyPriceText(e) + " &7/ 个");
		else info.add("&e本周收购页：未列出/额度已用完，可主动推销");
		info.add("&7店主转售价：&e" + sellPriceText(e) + " &7/ 个");
		info.add(hasMax ? "&7最高可接受单价：&e" + plugin.formatMoney(maxAccept) + " &7/ 个 &8(转售价85%)" : "&c店主暂未给出可接受的报价上限");
		info.add("&7店主现金：&e" + plugin.formatMoney(plugin.merchantBalance()));
		info.add("&7当前库存：&f" + e.stock + " &7/ 上限 " + Math.max(0, e.maxStock) + " &8(可再收 " + Math.max(0L, (long) Math.max(0, e.maxStock) - e.stock) + ")");
		info.add("&7可推销上限：&e" + cap + " &7个");
		h.inventory.setItem(4, icon(materialOf(e), "&f" + e.displayName + " &8(" + e.itemId + ")", info));
		if (cap <= 0) {
			set(h, 22, Material.BARRIER, "&c现在无法推销这件商品", List.of("&7可能原因：背包里的普通物品不足 / 店主仓库已满 / 超过单次上限", "&7你背包里有 &f" + have + " &7个，当前可推销 &e" + cap + " &7个", "&8腾出仓库或整理背包后再试试"), null);
		} else {
			List<Integer> quantities = new ArrayList<>();
			for (int q : new int[]{1, 8, 16, 32, 64}) if (q <= cap) quantities.add(q);
			boolean addAll = quantities.isEmpty() || quantities.get(quantities.size() - 1) != cap;
			int buttonCount = quantities.size() + (addAll ? 1 : 0);
			int slotStart = 22 - (buttonCount - 1) / 2;
			for (int i = 0; i < quantities.size(); i++) {
				final int qty = quantities.get(i);
				set(h, slotStart + i, Material.LIME_STAINED_GLASS_PANE, "&a推销 &f" + qty + " &a个", List.of("&7想推销 &f" + qty + " &7个 &8(可推销上限 " + cap + " 个)", "&7点击后去开价", "&8阿福会根据销路/库存/利润决定接受、还价或拒绝"), (p,c) -> openPitchPrice(p, itemId, qty));
			}
			if (addAll) {
				final int all = cap;
				set(h, slotStart + quantities.size(), Material.EMERALD, "&a全部 &f" + all + " &a个", List.of("&7想推销 &f" + all + " &7个 &8(当前可推销上限)", "&7点击后去开价", "&8阿福会根据销路/库存/利润决定接受、还价或拒绝"), (p,c) -> openPitchPrice(p, itemId, all));
			}
		}
		set(h, 27, Material.ARROW, "&e返回", List.of(), (p,c) -> openPitch(p));
		set(h, 35, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		player.openInventory(h.inventory);
	}

	/** 向阿福推销第三步：展示上限、现金、库存，选择按上限/本周收购价开价，或自定义价格并写理由。 */
	void openPitchPrice(Player player, String itemId, int quantity) {
		if (player == null) return;
		MerchantBook.Entry e = itemId == null ? null : plugin.merchantEntry(itemId);
		if (e == null) { openPitch(player); return; }
		int qty = Math.max(1, quantity);
		int have = plugin.countPlayerItem(player, itemId);
		BigDecimal maxAccept = plugin.pitchMaxAccept(e);
		boolean hasMax = maxAccept != null && maxAccept.signum() > 0;
		int cap = Math.max(0, plugin.pitchQuantityCap(player, e));
		boolean feasible = cap > 0 && qty <= cap;
		Holder h = new Holder("&8向阿福推销 · 开价", 5);
		fill(h, Material.GRAY_STAINED_GLASS_PANE);
		h.mode = "pitch";
		List<String> info = new ArrayList<>();
		info.add("&7推销数量：&f" + qty + " 个");
		info.add("&7你背包里有：&f" + have + " 个" + (have < qty ? " &c(不足)" : ""));
		info.add("&7店主转售价：&e" + sellPriceText(e) + " &7/ 个");
		info.add(hasMax ? "&7最高可接受单价上限：&e" + plugin.formatMoney(maxAccept) + " &7/ 个 &8(即转售价85%)" : "&c最高可接受单价上限：暂无");
		info.add("&7当前店主现金：&e" + plugin.formatMoney(plugin.merchantBalance()));
		info.add("&7当前库存：&f" + e.stock + " &7/ 上限 " + Math.max(0, e.maxStock) + (e.stock + (long) qty > e.maxStock ? " &c(仓库放不下 " + qty + " 个)" : ""));
		info.add("&7本周收购页：" + (e.buyback && e.buyLimit > e.boughtQty ? "&a已批准" : "&e未列出/额度已用完") + " &8(不影响主动推销)");
		info.add(feasible ? "&7当前可推销：&e" + cap + " &7个" : "&c当前无法推销 " + qty + " 个 &8(可推销上限 " + cap + " 个：背包不足/仓库已满/超单次上限)");
		info.add("&8即使本周收购清单未列这项，你也可以说服阿福单次破例收你的；");
		info.add("&8他会根据销路/库存/利润决定接受、还价或拒绝；最终成交价不会高于上限。");
		h.inventory.setItem(13, icon(materialOf(e), "&6" + e.displayName + " &8(" + e.itemId + ")", info));
		if (hasMax) {
			BigDecimal gross = maxAccept.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
			BigDecimal tax = plugin.taxFor(gross);
			List<String> lore = new ArrayList<>();
			lore.add("&7报价：&e" + plugin.formatMoney(maxAccept) + " &7金币 / 个 &8(当前最高可接受单价)");
			lore.add("&7合计货款：&e" + plugin.formatMoney(gross) + " &7金币");
			lore.add("&7若按此价成交预计到手：&e" + plugin.formatMoney(gross.subtract(tax)) + " &7金币 &8(已扣税)");
			lore.add("&8点击直接向阿福开价，最终成交价不会高于上限");
			lore.add("&8他会根据销路/库存/利润决定接受、还价或拒绝");
			set(h, 20, Material.LIME_STAINED_GLASS_PANE, "&a按上限开价", lore, (p,c) -> { p.closeInventory(); plugin.submitPitch(p, itemId, qty, maxAccept, "我觉得这批货有销路，按我能给的最高价卖给你，你看行不行？"); });
		} else {
			set(h, 20, Material.BARRIER, "&c暂时无法按上限开价", List.of("&7店主现在没有给这项定出可接受的转售价", "&7你仍然可以自定义价格并说明理由，由阿福决定"), null);
		}
		BigDecimal buyPrice = null;
		if (hasMax && e.buyback) { try { buyPrice = new BigDecimal(e.buyPrice); } catch (RuntimeException ignored) { buyPrice = null; } }
		if (buyPrice != null && buyPrice.signum() > 0) {
			final BigDecimal listedPrice = buyPrice;
			BigDecimal gross = listedPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
			BigDecimal tax = plugin.taxFor(gross);
			List<String> lore = new ArrayList<>();
			lore.add("&7按本周商定收购价：&e" + plugin.formatMoney(listedPrice) + " &7金币 / 个");
			lore.add("&7合计货款：&e" + plugin.formatMoney(gross) + " &7金币");
			lore.add("&7若按此价成交预计到手：&e" + plugin.formatMoney(gross.subtract(tax)) + " &7金币 &8(已扣税)");
			lore.add("&8点击直接向阿福开价");
			set(h, 22, Material.YELLOW_STAINED_GLASS_PANE, "&e按本周收购价开价", lore, (p,c) -> { p.closeInventory(); plugin.submitPitch(p, itemId, qty, listedPrice, "就按本周收购价来，这批货成色不错，你转手也划算。"); });
		}
		set(h, 24, Material.WRITABLE_BOOK, "&e自定义价格 + 推销理由", List.of("&7点击后直接在聊天栏输入：&f1.50 这石头成色好，肯定好卖", "&8先写单价，空格后写一句推销理由", "&8开价可高于上限，阿福会还价或拒绝"), (p,c) -> { p.closeInventory(); plugin.beginPitchInput(p, itemId, qty); });
		set(h, 36, Material.ARROW, "&e返回", List.of(), (p,c) -> openPitchQuantity(p, itemId));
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
		if (offer.pitch) info.add("&7你的推销理由：&f" + (offer.pitchText == null || offer.pitchText.isBlank() ? "（未填写）" : offer.pitchText));
		info.add("&8报价有限期，过期需重新跟阿福讲价。");
		h.inventory.setItem(13, icon(materialOf(e), "&6" + (buy ? "购买报价单" : "出售报价单"), info));
		if ("OPEN".equals(offer.status)) {
			set(h, 29, Material.LIME_STAINED_GLASS_PANE, buy ? "&a&l确认购买" : "&a&l确认卖给店主", List.of("&7点击立即按以上价格成交", "&8只会成交一次"), (p,c) -> { p.closeInventory(); plugin.confirmOfferFromGui(p, offerId); });
			set(h, 33, Material.RED_STAINED_GLASS_PANE, "&c取消报价", List.of("&7放弃这张报价单"), (p,c) -> { p.closeInventory(); p.performCommand("sk cancel " + offerId); });
		}
		set(h, 36, Material.ARROW, "&e返回阿福的铺子", List.of(), (p,c) -> openMenu(p));
		set(h, 44, Material.BARRIER, "&c关闭", List.of(), (p,c) -> p.closeInventory());
		player.openInventory(h.inventory);
	}

	private void startBargain(Player p, MerchantBook.Entry e, boolean buy) {
		p.closeInventory();
		String verb = buy ? "买" : "卖";
		String proposal = "/sk 我想" + verb + " 8 个" + e.displayName + "，每件 " + plugin.merchantPrice(e, buy) + " 金币，行吗？";
		p.sendMessage(LEGACY.deserialize("&e[点击填写报价] &7修改数量和单价后发送给阿福")
			.clickEvent(net.kyori.adventure.text.event.ClickEvent.suggestCommand(proposal)));
	}

	private void directBuy(Player p, String itemId, int qty, int page) {
		ShopkeeperPlugin.TradeOutcome out;
		try { out = plugin.directBuy(p, itemId, qty); } catch (RuntimeException e) { out = new ShopkeeperPlugin.TradeOutcome(false, "交易过程出错，未成交", itemId, 0, null); }
		MenuSound.result(p, out.success());
		p.sendMessage(LEGACY.deserialize(out.success() ? "&a已买好。 &7" + out.message() : "&c没买成。 &7" + out.message()));
		openItem(p, itemId, "buy", page);
	}
	private void directSell(Player p, String itemId, int qty, int page) {
		ShopkeeperPlugin.TradeOutcome out;
		try { out = plugin.directSell(p, itemId, qty); } catch (RuntimeException e) { out = new ShopkeeperPlugin.TradeOutcome(false, "交易过程出错，未成交", itemId, 0, null); }
		MenuSound.result(p, out.success());
		p.sendMessage(LEGACY.deserialize(out.success() ? "&a已卖出。 &7" + out.message() : "&c没卖成。 &7" + out.message()));
		openItem(p, itemId, "sell", page);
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
			if (action == null || (!event.isLeftClick() && !event.isRightClick())) return;
			ClickType click = event.getClick();
			plugin.getServer().getScheduler().runTask(plugin, () -> {
				if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != h) return;
				Material icon = h.inventory.getItem(raw).getType();
				if (icon == Material.ARROW) {
					(raw == 47 || raw == 51 ? MenuSound.PAGE : MenuSound.BACK).play(p);
				} else if (icon == Material.BARRIER) MenuSound.CLOSE.play(p);
				else if (h.inventory.getSize() == 54 || h.inventory.getSize() == 27) MenuSound.OPEN.play(p);
				else if (h.inventory.getSize() == 36) MenuSound.PROMPT.play(p);
				else if (raw == 30 || raw == 32) MenuSound.PROMPT.play(p);
				else if (raw == 33) MenuSound.CANCEL.play(p);
				else if (h.mode.equals("pitch")) MenuSound.CONFIRM.play(p);
				action.accept(p, click);
			});
		}
	}
	@EventHandler(priority = EventPriority.HIGHEST)
	public void onDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory().getHolder(false) instanceof Holder) event.setCancelled(true);
	}
}
