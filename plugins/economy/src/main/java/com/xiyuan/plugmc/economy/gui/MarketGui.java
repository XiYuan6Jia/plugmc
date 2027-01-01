package com.xiyuan.plugmc.economy.gui;

import com.xiyuan.plugmc.ui.MenuSound;
import com.xiyuan.plugmc.economy.market.MarketListing;
import com.xiyuan.plugmc.economy.market.MarketService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class MarketGui {
	private static final DateTimeFormatter TIME = DateTimeFormatter
		.ofPattern("MM-dd HH:mm")
		.withZone(ZoneId.systemDefault());
	private static final int PAGE_SIZE = 45;

	private final MarketService service;
	private final ChatPrompt chatPrompt;

	public MarketGui(MarketService service, ChatPrompt chatPrompt) {
		this.service = service;
		this.chatPrompt = chatPrompt;
	}

	public void openMain(Player player) {
		openList(player, "&8玩家市场", null, 0, "");
	}

	public void openSearch(Player player, String query) {
		openList(player, "&8市场搜索：" + query, null, 0, query);
	}

	public void openOwn(Player player) {
		openList(player, "&8我的挂单", player.getUniqueId(), 0, "");
	}

	/**
	 * 打开某一个卖家名下的挂单。
	 *
	 * <p>列表本身就是「谁在卖什么」的自洽视图，所以只要把 {@code service.listings()}
	 * 换成按卖家过滤后的子集，翻页、详情、返回都会自然留在这个人身上 —— 不需要
	 * 另外维护「过滤条件」这种状态。</p>
	 *
	 * @return 这个卖家是否还有在售挂单；false 时调用方自己给提示
	 */
	public boolean openSeller(Player player, java.util.UUID seller) {
		List<MarketListing> listings = service.listings().stream()
			.filter(MarketListing::active)
			.filter(listing -> listing.seller().equals(seller))
			.toList();
		if (listings.isEmpty()) {
			return false;
		}
		String name = Bukkit.getOfflinePlayer(seller).getName();
		openList(player, "&8" + (name == null ? "这个摊主" : name) + " 的在售", seller, 0, "");
		return true;
	}

	private void openList(
		Player player,
		String title,
		java.util.UUID seller,
		int page,
		String query
	) {
		List<MarketListing> listings = service.search(query).stream()
			.filter(MarketListing::active)
			.filter(listing -> seller == null || seller.equals(listing.seller()))
			.toList();
		int pageCount = Math.max(1, (listings.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int current = Math.max(0, Math.min(page, pageCount - 1));
		EconomyMenuHolder holder = new EconomyMenuHolder(
			6,
			title + " &7(" + (current + 1) + "/" + pageCount + ")"
		);
		holder.fill(filler());

		if (listings.isEmpty()) {
			holder.set(22, button(Material.CHEST, "&7暂无挂单", List.of("&7点击下方绿宝石上架主手物品")), null);
		} else {
			int start = current * PAGE_SIZE;
			for (int index = 0; index < PAGE_SIZE && start + index < listings.size(); index++) {
				MarketListing listing = listings.get(start + index);
				holder.link(index, icon(listing), p ->
					openDetail(p, listing.id(), title, seller, current, query)
				);
			}
		}

		if (current > 0) {
			holder.set(47, button(Material.ARROW, "&e上一页", List.of()), p ->
				openList(p, title, seller, current - 1, query)
			);
		}
		if (seller == null && query.isEmpty()) {
			holder.rootFooter();
			holder.link(46, button(Material.PLAYER_HEAD, "&b我的挂单", List.of("&7查看或下架自己的商品")), this::openOwn);
		} else {
			holder.footer("上一级", p -> {
				if (!com.xiyuan.plugmc.ui.MenuOrigin.back(p, "personal-market")) openMain(p);
			});
		}
		holder.set(48, button(Material.COMPASS, "&b搜索挂单", List.of("&7点击后在聊天栏输入关键词")),
			p -> chatPrompt.request(p, "请输入市场搜索关键词：", text -> openSearch(p, text)));
		holder.set(50, button(Material.EMERALD, "&a上架主手物品", List.of(
			"&7把主手物品挂到市场出售",
			"&8点击后输入单价"
		)), this::startListing);
		if (current + 1 < pageCount) {
			holder.set(51, button(Material.ARROW, "&e下一页", List.of()), p ->
				openList(p, title, seller, current + 1, query)
			);
		}
		player.openInventory(holder.getInventory());
	}

	private void openDetail(
		Player player,
		long id,
		String title,
		java.util.UUID seller,
		int page,
		String query
	) {
		MarketListing listing = service.listing(id);
		if (listing == null || !listing.active()) {
			player.sendMessage("该挂单已结束。");
			openList(player, title, seller, page, query);
			return;
		}

		EconomyMenuHolder holder = new EconomyMenuHolder(5, "&8挂单 #" + id);
		holder.fill(filler());
		holder.set(13, icon(listing), null);
		holder.set(4, button(Material.GOLD_INGOT, "&6余额", List.of(
			"&e" + service.format(service.balance(player))
		)), null);

		if (!listing.seller().equals(player.getUniqueId())) {
			holder.set(20, buyButton(listing, 1), p -> {
				MenuSound.result(p, service.buy(p, id, 1));
				openDetail(p, id, title, seller, page, query);
			});
			holder.set(21, buyButton(listing, 16), p -> {
				MenuSound.result(p, service.buy(p, id, 16));
				openDetail(p, id, title, seller, page, query);
			});
			holder.set(22, buyButton(listing, 64), p -> {
				MenuSound.result(p, service.buy(p, id, 64));
				openDetail(p, id, title, seller, page, query);
			});
			holder.set(23, buyButton(listing, listing.amount()), p -> {
				MenuSound.result(p, service.buy(p, id, listing.amount()));
				openDetail(p, id, title, seller, page, query);
			});
		} else {
			holder.set(31, button(Material.RED_STAINED_GLASS_PANE, "&c下架挂单", List.of(
				"&7商品会退回邮箱"
			)), p -> {
				MenuSound.result(p, service.cancel(p, id));
				openList(p, title, seller, page, query);
			});
		}

		holder.footer("挂单列表", p -> openList(p, title, seller, page, query));
		player.openInventory(holder.getInventory());
	}

	private void startListing(Player player) {
		var hand = player.getInventory().getItemInMainHand();
		if (hand.getType().isAir() || hand.getAmount() <= 0) {
			MenuSound.FAIL.play(player);
			player.sendMessage("请先把要上架的物品拿在主手。");
			return;
		}
		chatPrompt.request(player, "请输入「" + hand.getType().name() + "」的单价：", input -> {
			BigDecimal price;
			try {
				price = new BigDecimal(input);
			} catch (NumberFormatException exception) {
				MenuSound.FAIL.play(player);
				player.sendMessage("单价无效：" + input);
				return;
			}
			if (price.signum() <= 0) {
				MenuSound.FAIL.play(player);
				player.sendMessage("单价必须大于 0。");
				return;
			}
			openQuantity(player, price);
		});
	}

	private void openQuantity(Player player, BigDecimal price) {
		var hand = player.getInventory().getItemInMainHand();
		if (hand.getType().isAir() || hand.getAmount() <= 0) {
			MenuSound.FAIL.play(player);
			player.sendMessage("主手已经空了，上架取消。");
			openMain(player);
			return;
		}
		int available = hand.getAmount();
		EconomyMenuHolder holder = new EconomyMenuHolder(3, "&8上架数量");
		holder.fill(filler());
		holder.set(4, button(Material.PAPER, "&f" + hand.getType().name(), List.of(
			"&7单价：&e" + service.format(price),
			"&7主手数量：&f" + available
		)), null);
		if (available > 1) holder.set(10, quantityButton(1, price, available), p -> list(p, price, 1, false));
		if (available > 16) holder.set(12, quantityButton(16, price, available), p -> list(p, price, 16, false));
		if (available > 64) holder.set(14, quantityButton(64, price, available), p -> list(p, price, 64, false));
		holder.set(available == 1 ? 13 : 16, button(Material.CHEST, "&a全部上架 &7(" + available + ")", List.of(
			"&7总价：&e" + service.format(price.multiply(BigDecimal.valueOf(available)))
		)), p -> list(p, price, available, true));
		holder.footer("市场", this::openMain);
		player.openInventory(holder.getInventory());
	}

	private void list(Player player, BigDecimal price, int amount, boolean all) {
		player.closeInventory();
		if (MenuSound.result(player, service.create(player, price, amount, all))) {
			openOwn(player);
		} else {
			openMain(player);
		}
	}

	private ItemStack quantityButton(int amount, BigDecimal price, int available) {
		int actual = Math.min(amount, available);
		return button(Material.LIME_STAINED_GLASS_PANE, "&a上架 " + actual + " 个", List.of(
			"&7单价：&e" + service.format(price),
			"&7总价：&e" + service.format(price.multiply(BigDecimal.valueOf(actual)))
		));
	}

	private ItemStack icon(MarketListing listing) {		ItemStack icon = listing.item().clone();
		ItemMeta meta = icon.getItemMeta();
		if (meta != null) {
			meta.displayName(MenuText.component("&f#" + listing.id() + " &7· &e"
				+ listing.item().getType().name()));
			meta.lore(MenuText.components(List.of(
				"&7单价：&e" + service.format(listing.unitPrice()),
				"&7数量：&f" + listing.amount(),
				"&7卖家：&f" + (listing.sellerName().isBlank() ? "未知" : listing.sellerName()),
				"&7过期：&f" + TIME.format(Instant.ofEpochMilli(listing.expiresAt())),
				"&8点击查看详情"
			)));
			icon.setItemMeta(meta);
		}
		return icon;
	}

	private ItemStack buyButton(MarketListing listing, int amount) {
		int actual = Math.min(amount, listing.amount());
		BigDecimal total = listing.unitPrice().multiply(BigDecimal.valueOf(actual));
		return button(Material.LIME_STAINED_GLASS_PANE, "&a购买 " + actual + " 个", List.of(
			"&7花费：&e" + service.format(total)
		));
	}

	private ItemStack button(Material material, String name, List<String> lore) {
		ItemStack item = new ItemStack(material);
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.displayName(MenuText.component(name));
			if (!lore.isEmpty()) {
				meta.lore(MenuText.components(lore));
			}
			item.setItemMeta(meta);
		}
		return item;
	}

	private ItemStack filler() {
		return button(Material.GRAY_STAINED_GLASS_PANE, "&8 ", List.of());
	}
}
