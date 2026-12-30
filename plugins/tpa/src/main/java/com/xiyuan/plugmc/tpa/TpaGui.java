package com.xiyuan.plugmc.tpa;

import com.xiyuan.plugmc.ui.MenuSound;
import com.xiyuan.plugmc.sethome.api.HomeService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 申请传送的玩家列表：点击玩家头颅即可发送申请，无需输入指令。
 *
 * <p>三种模式共用同一屏：传到对方身边、把对方拉过来、传到对方家。
 * 第三种模式点头像不会立刻发申请，而是先列出那个人的家让你选一层。</p>
 */
public final class TpaGui implements Listener {

	private enum Mode {
		TARGET("&8申请传送到玩家", "&7点击申请传送到他身边"),
		HERE("&8请对方传送到我这里", "&7点击申请把他传送到你这里"),
		HOME("&8申请传送到别人的家", "&7点击选择对方的家");

		private final String title;
		private final String hint;

		Mode(String title, String hint) {
			this.title = title;
			this.hint = hint;
		}

		Mode next() {
			return switch (this) {
				case TARGET -> HERE;
				case HERE -> HOME;
				case HOME -> TARGET;
			};
		}
	}

	private final TpaManager manager;
	private final TpaPlugin plugin;

	public TpaGui(TpaManager manager, TpaPlugin plugin) {
		this.plugin = plugin;
		this.manager = manager;
	}

	private static HomeService homes() {
		return Bukkit.getServicesManager().load(HomeService.class);
	}

	public void open(Player viewer, boolean here) {
		open(viewer, here ? Mode.HERE : Mode.TARGET, 0);
	}

	private void open(Player viewer, Mode mode, int page) {
		List<Player> targets = new ArrayList<>();
		for (Player online : Bukkit.getOnlinePlayers()) {
			if (online == viewer || !viewer.canSee(online)) {
				continue;
			}
			// 「传送到他家」模式下，没家的人列出来只会让人白点
			if (mode == Mode.HOME && manager.homeNamesOf(online).isEmpty()) {
				continue;
			}
			targets.add(online);
		}
		targets.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));

		int pages = Math.max(1, (targets.size() + 44) / 45);
		int current = Math.clamp(page, 0, pages - 1);
		TpaMenuHolder holder = new TpaMenuHolder(6, mode.title + " &7(" + (current + 1) + "/" + pages + ")");
		holder.fill(filler());

		if (targets.isEmpty()) {
			holder.set(22, button(Material.BARRIER,
				mode == Mode.HOME ? "&7没有其他在线玩家设过家" : "&7当前没有其他在线玩家",
				List.of()), null);
		} else {
			for (int index = 0; index < Math.min(45, targets.size() - current * 45); index++) {
				Player target = targets.get(current * 45 + index);
				holder.set(index, head(target, mode), p -> {
					if (!target.isOnline()) {
						MenuSound.FAIL.play(p);
						open(p, mode, current);
					} else if (mode == Mode.HOME) {
						MenuSound.OPEN.play(p);
						openHomes(p, target, current, 0);
					} else if (MenuSound.result(p, manager.request(p, target, mode == Mode.HERE
						? TpaRequest.Direction.TO_SENDER : TpaRequest.Direction.TO_TARGET))) {
						p.closeInventory();
					}
				});
			}
		}

		if (Bukkit.getPluginManager().isPluginEnabled("server-menu")) {
			holder.set(45, button(Material.ARROW, "&e返回玩法与社区", List.of()), p -> p.performCommand("server-menu:menu community"));
		}
		if (current > 0) holder.set(47, button(Material.ARROW, "&e上一页", List.of()), p -> open(p, mode, current - 1));
		if (current + 1 < pages) holder.set(51, button(Material.ARROW, "&e下一页", List.of()), p -> open(p, mode, current + 1));
		Mode next = mode.next() == Mode.HOME && !viewer.hasPermission("tpa.home") ? Mode.TARGET : mode.next();
		holder.set(48, button(Material.COMPASS, "&e切换至 " + next.title.substring(2),
			List.of("&7点击切换传送方向或目标")), p -> { MenuSound.REFRESH.play(p); open(p, next, 0); });
		holder.set(49, button(Material.BARRIER, "&c关闭", List.of()), Player::closeInventory);
		String requester = manager.pendingRequesterName(viewer);
		String description = manager.pendingDescription(viewer);
		if (requester != null && description != null) {
			holder.set(50, button(Material.LIME_WOOL, "&a接受 " + requester + " 的申请", List.of(description)), p -> {
				if (MenuSound.result(p, manager.accept(p, requester))) p.closeInventory();
				else open(p, mode, current);
			});
			holder.set(52, button(Material.RED_WOOL, "&c拒绝 " + requester + " 的申请", List.of(description)), p -> {
				(manager.deny(p, requester) ? MenuSound.CANCEL : MenuSound.FAIL).play(p);
				open(p, mode, current);
			});
		}
		viewer.openInventory(holder.getInventory());
	}

	private void openHomes(Player viewer, Player target, int parentPage, int page) {
		List<String> names = manager.homeNamesOf(target);
		int pages = Math.max(1, (names.size() + 44) / 45);
		int current = Math.clamp(page, 0, pages - 1);
		TpaMenuHolder holder = new TpaMenuHolder(6, "&8" + target.getName() + " 的家园 &7(" + (current + 1) + "/" + pages + ")");
		holder.fill(filler());
		for (int index = 0; index < Math.min(45, names.size() - current * 45); index++) {
			String home = names.get(current * 45 + index);
			holder.set(index, button(Material.OAK_DOOR, "&f" + home, List.of("&e点击向 " + target.getName() + " 发送申请")), p -> {
				if (MenuSound.result(p, target.isOnline() && manager.request(p, target, TpaRequest.Direction.TO_HOME, home))) {
					p.closeInventory();
				} else open(p, Mode.HOME, parentPage);
			});
		}
		if (names.isEmpty()) holder.set(22, button(Material.GRAY_DYE, "&7暂无可选家园", List.of()), null);
		if (current > 0) holder.set(47, button(Material.ARROW, "&e上一页", List.of()), p -> openHomes(p, target, parentPage, current - 1));
		if (current + 1 < pages) holder.set(51, button(Material.ARROW, "&e下一页", List.of()), p -> openHomes(p, target, parentPage, current + 1));
		holder.set(45, button(Material.ARROW, "&e返回玩家列表", List.of()), p -> open(p, Mode.HOME, parentPage));
		holder.set(49, button(Material.BARRIER, "&c关闭", List.of()), Player::closeInventory);
		viewer.openInventory(holder.getInventory());
	}

	private ItemStack head(Player target, Mode mode) {
		ItemStack head = new ItemStack(Material.PLAYER_HEAD);
		if (head.getItemMeta() instanceof SkullMeta meta) {
			meta.setOwningPlayer(target);
			meta.displayName(TpaText.of("&f" + target.getName()));
			List<String> lore = new ArrayList<>();
			lore.add(mode.hint);
			if (mode == Mode.HOME) {
				List<String> homes = manager.homeNamesOf(target);
				lore.add("&7家园：&f" + String.join("&7、&f", homes));
			}
			lore.add("&8对方会收到一键接受按钮");
			meta.lore(lore.stream().map(TpaText::of).toList());
			head.setItemMeta(meta);
		}
		return head;
	}

	private ItemStack button(Material material, String name, List<String> lore) {
		ItemStack item = new ItemStack(material);
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.displayName(TpaText.of(name));
			if (!lore.isEmpty()) {
				meta.lore(lore.stream().map(TpaText::of).toList());
			}
			item.setItemMeta(meta);
		}
		return item;
	}

	private ItemStack filler() {
		return button(Material.BLACK_STAINED_GLASS_PANE, "&8 ", List.of());
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onClick(InventoryClickEvent event) {
		if (!(event.getView().getTopInventory().getHolder(false) instanceof TpaMenuHolder holder)) {
			return;
		}
		event.setCancelled(true);
		if (!(event.getWhoClicked() instanceof Player player)) {
			return;
		}
		int rawSlot = event.getRawSlot();
		if (rawSlot >= 0 && rawSlot < event.getView().getTopInventory().getSize()) {
			if (!event.isLeftClick() && !event.isRightClick()) return;
			Bukkit.getScheduler().runTask(plugin, () -> {
				if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder(false) != holder) return;
				holder.handle(player, rawSlot);
			});
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory().getHolder(false) instanceof TpaMenuHolder) {
			event.setCancelled(true);
		}
	}
}
