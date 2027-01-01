package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.ui.MenuSound;
import com.xiyuan.plugmc.cloudmachine.model.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 云端机器图形界面：箱子容器（54 格）里的分页列表、详情、仓库与二次确认。
 * 页面内容由纯逻辑 {@link CloudViewModel} 根据当前 PluginState 实时计算；本类只负责渲染图标、校验 Holder/玩家身份
 * 并取消所有拾取/拖拽/Shift 点击，然后把可执行按钮交给 {@link CloudActions} 重新校验并执行业务。
 */
public final class CloudGui implements Listener {
	private final CloudMachinePlugin plugin;
	private final CloudService service;
	private final CloudActions actions;
	private static final Material FILLER = Material.GRAY_STAINED_GLASS_PANE;

	public CloudGui(CloudMachinePlugin plugin, CloudService service) {
		this.plugin = plugin;
		this.service = service;
		this.actions = new CloudActions(plugin, service);
	}

	/** 当前打开界面的身份与渲染时的按钮快照；点击时必须重新构建页面核对最新状态。 */
	public static final class Holder implements InventoryHolder {
		public final CloudViewModel.View view;
		public final String id;
		public final int page;
		public final UUID viewer;
		public final Map<Integer, CloudViewModel.Button> rendered = new HashMap<>();
		private Inventory inventory;
		Holder(CloudViewModel.View view, String id, int page, UUID viewer) {
			this.view = view; this.id = id; this.page = page; this.viewer = viewer;
		}
		@Override public Inventory getInventory() { return inventory; }
	}

	/** CloudMenuService.openMain 与 /cloudmachine 都进入这个新主页面。 */
	public void openMain(Player p) { open(p, CloudViewModel.View.MAIN, null, 0); }

	void open(Player p, CloudViewModel.View view, String id, int page) {
		if (p == null || !p.isOnline()) return;
		CloudViewModel.Page model = CloudViewModel.build(service.state(), plugin.schedule(), p.getUniqueId(), p.getName(), view, id, page);
		render(p, model);
	}

	private void render(Player p, CloudViewModel.Page model) {
		boolean paged = model.view() == CloudViewModel.View.PATENTS || model.view() == CloudViewModel.View.CALLS;
		String title = model.view() == CloudViewModel.View.MAIN ? "§8云端机器"
			: "§8云端机器 §7» §f" + model.title() + (paged && model.page() > 0 ? " §7#" + (model.page() + 1) : "");
		if (title.length() > 32) title = title.substring(0, 32);
		Holder holder = new Holder(model.view(), model.targetId(), model.page(), p.getUniqueId());
		Inventory inv = Bukkit.createInventory(holder, CloudViewModel.SIZE, title);
		holder.inventory = inv;
		for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, icon(FILLER, " ", List.of()));

		if (model.view() == CloudViewModel.View.MAIN) {
			ItemStack head = icon(Material.PLAYER_HEAD, model.headerTitle(), model.headerLore());
			if (head.getItemMeta() instanceof SkullMeta skull) { skull.setOwningPlayer(p); skull.setDisplayName(model.headerTitle()); skull.setLore(model.headerLore()); head.setItemMeta(skull); }
			inv.setItem(CloudViewModel.HEADER_SLOT, head);
		} else {
			inv.setItem(CloudViewModel.HEADER_SLOT, icon(materialOr(model.headerIcon(), Material.NETHER_STAR), model.headerTitle(), model.headerLore()));
		}

		for (CloudViewModel.Capacity cap : model.capacities()) {
			Material mat = cap.input() ? Material.HOPPER : Material.CHEST;
			String name = cap.input() ? "§a输入仓库（消耗仓）" : "§6产出仓库";
			List<String> lore = new ArrayList<>();
			lore.add(CloudViewModel.capacityLine("存量 / 容量", cap.used(), cap.capacity()));
			lore.add("剩余容量：" + Math.max(0, cap.capacity() - cap.used()) + " 件");
			lore.add(cap.input() ? "§7投入库存只会存入本合约允许的输入物品" : "§7取出产物时背包放不下的部分保留在本仓库");
			inv.setItem(cap.slot(), icon(mat, name, lore));
		}

		for (CloudViewModel.Stock stock : model.stocks()) {
			Material mat = CloudItems.material(stock.itemKey());
			if (mat == null || !mat.isItem() || mat.isAir()) mat = Material.PAPER;
			long amount = Math.max(0, stock.amount());
			int visual = (int) Math.max(1, Math.min(amount, mat.getMaxStackSize()));
			ItemStack item;
			try { item = new ItemStack(mat, visual); } catch (RuntimeException ex) { item = new ItemStack(Material.PAPER, 1); }
			String name = (amount > 0 ? "§f" : "§8") + CloudViewModel.keyDisplay(stock.itemKey()) + " §7× " + amount;
			List<String> lore = new ArrayList<>();
			lore.add((stock.input() ? "§7输入仓库" : "§7产出仓库") + "中的实际存量：§f" + amount + " 件");
			lore.add("§8物品键：" + stock.itemKey());
			lore.add(stock.input() ? "§7这份物品是合约的输入物料；点击「投入库存」只会存入此仓库" : "§7这份物品是合约的产出；点击「取出产物」可领取");
			if (amount == 0) lore.add("§8当前存量为 0（合约期望种类，暂无实物）");
			inv.setItem(stock.slot(), iconWithAmount(item, name, lore));
		}

		for (CloudViewModel.Button button : model.buttons()) {
			if (button.slot() < 0 || button.slot() >= CloudViewModel.SIZE) continue;
			List<String> lore = new ArrayList<>(button.lore());
			if (button.actionable()) lore.add("§e点击执行");
			else if (button.action() == CloudViewModel.Action.NONE) lore.add("§8仅展示，不可点击");
			else lore.add("§8当前条件不满足，点击只会提示原因");
			Material mat = button.actionable() ? materialOr(button.icon(), Material.BARRIER) : (button.action() == CloudViewModel.Action.NONE ? Material.BOOK : Material.GRAY_STAINED_GLASS_PANE);
			inv.setItem(button.slot(), icon(mat, button.title(), lore));
			if (button.action() != null && button.action() != CloudViewModel.Action.NONE) holder.rendered.put(button.slot(), button);
		}
		p.openInventory(inv);
	}

	private static Material materialOr(String name, Material fallback) {
		Material m = CloudItems.material(name);
		return m == null || !m.isItem() || m.isAir() ? fallback : m;
	}

	private static ItemStack icon(Material mat, String name, List<String> lore) {
		ItemStack item = new ItemStack(mat == null ? Material.PAPER : mat);
		return iconWithAmount(item, name, lore);
	}

	private static ItemStack iconWithAmount(ItemStack item, String name, List<String> lore) {
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.setDisplayName(name);
			meta.setLore(lore == null ? List.of() : lore);
			meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
			item.setItemMeta(meta);
		}
		return item;
	}

	private static boolean isCloudInventory(Inventory inv) {
		return inv != null && inv.getHolder() instanceof Holder;
	}

	/** 不论点击发生在箱子、玩家背包、快捷栏、数字键、Shift、丢弃或拖拽，只要当前打开的是云端机器界面一律取消。 */
	@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
	public void onClick(InventoryClickEvent e) {
		if (e.getView() == null) return;
		Inventory top = e.getView().getTopInventory();
		if (!(top.getHolder() instanceof Holder holder)) return;
		e.setCancelled(true);
		if (!(e.getWhoClicked() instanceof Player p)) return;
		if (!p.getUniqueId().equals(holder.viewer)) return;
		int raw = e.getRawSlot();
		if (raw < 0 || raw >= top.getSize()) return;
		CloudViewModel.Button rendered = holder.rendered.get(raw);
		if (rendered == null) return;
		if (!e.isLeftClick() && !e.isRightClick()) return;
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (p.isOnline()) handle(p, holder, rendered);
		});
	}

	@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
	public void onDrag(InventoryDragEvent e) {
		if (e.getView() == null) return;
		if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
	}

	private void handle(Player p, Holder holder, CloudViewModel.Button rendered) {
		if (!p.getUniqueId().equals(holder.viewer)) return;
		if (holder.getInventory() == null || p.getOpenInventory().getTopInventory().getHolder() != holder) return;
		// 用一个全新页面核对渲染之后业务状态是否变化：按钮仍存在且仍可点才执行；禁用/消失只反馈并刷新。
		CloudViewModel.Page fresh = CloudViewModel.build(service.state(), plugin.schedule(), p.getUniqueId(), p.getName(), holder.view, holder.id, holder.page);
		CloudViewModel.ClickCheck check = CloudViewModel.checkClick(fresh, rendered.action(), rendered.targetId());
		if (check.decision() != CloudViewModel.ClickDecision.EXECUTE) {
			feedback(p, check.reason());
			MenuSound.FAIL.play(p);
			open(p, holder.view, holder.id, holder.page);
			return;
		}
		switch (rendered.action()) {
			case BACK -> MenuSound.BACK.play(p);
			case CLOSE -> MenuSound.CLOSE.play(p);
			case REFRESH -> MenuSound.REFRESH.play(p);
			case PATENT_PREV, PATENT_NEXT, CALL_PREV, CALL_NEXT -> MenuSound.PAGE.play(p);
			case CONFIRM_ASK, ABANDON_ASK, CALL_DELETE_ASK, CALL_STOP_ASK -> MenuSound.CONFIRM.play(p);
			case OPEN_VERIFY, OPEN_PATENTS, OPEN_CALLS, OPEN_HELP, PATENT_DETAIL, CALL_DETAIL -> MenuSound.OPEN.play(p);
			default -> { }
		}
		dispatch(p, holder, fresh, check.current());
	}

	private void feedback(Player p, String message) {
		if (message != null && !message.isBlank()) p.sendMessage("§6[云端机器] §7" + message);
	}

	private void feedback(Player player, CloudActions.Result result) {
		MenuSound.result(player, result.ok());
		feedback(player, result.message());
	}

	private void dispatch(Player p, Holder holder, CloudViewModel.Page fresh, CloudViewModel.Button b) {
		// 目标 ID 以刚按最新状态重建的页面为准（入口从主页面进入时 Holder.id 可能为 null，不能拿来执行业务）。
		String target = fresh.targetId() != null ? fresh.targetId() : holder.id;
		switch (b.action()) {
			case CLOSE -> p.closeInventory();
			case BACK -> {
				if (com.xiyuan.plugmc.ui.MenuOrigin.back(p, fresh.view().name().toLowerCase(java.util.Locale.ROOT))) return;
				if (fresh.view() == CloudViewModel.View.MAIN) {
					if (!Bukkit.getPluginManager().isPluginEnabled("server-menu") || !p.performCommand("server-menu:menu mine-production")) p.closeInventory();
				} else if (fresh.backView() == null) open(p, CloudViewModel.View.MAIN, null, 0);
				else open(p, fresh.backView(), fresh.backView() == CloudViewModel.View.MAIN ? null : fresh.targetId(), fresh.backPage());
			}
			case REFRESH -> open(p, holder.view, target, holder.page);
			case OPEN_VERIFY -> open(p, CloudViewModel.View.WORKSHOP, null, 0);
			case OPEN_PATENTS -> open(p, CloudViewModel.View.PATENTS, null, 0);
			case OPEN_CALLS -> open(p, CloudViewModel.View.CALLS, null, 0);
			case OPEN_HELP -> open(p, CloudViewModel.View.HELP, null, 0);
			case NEW_DESIGN -> {
				p.closeInventory();
				// CloudActions.newDesign 成功后已发聊天栏可点击引导，这里只反馈结果文字。
				feedback(p, actions.newDesign(p));
			}
			case CONTINUE_DESIGN -> {
				p.closeInventory();
				feedback(p, actions.continueDesign(p));
			}
			case CONFIRM_ASK -> open(p, CloudViewModel.View.CONFIRM_ASK, fresh.targetId(), 0);
			case CONFIRM_YES -> {
				p.closeInventory();
				CloudActions.Result r = actions.confirmOwnedDesign(p, b.targetId());
				feedback(p, r);
				if (!r.ok()) open(p, CloudViewModel.View.WORKSHOP, null, 0);
			}
			case ABANDON_ASK -> open(p, CloudViewModel.View.ABANDON_ASK, fresh.targetId(), 0);
			case ABANDON_YES -> {
				p.closeInventory();
				CloudActions.Result r = actions.abandonConfirmed(p, b.targetId());
				feedback(p, r);
				open(p, CloudViewModel.View.WORKSHOP, null, 0);
			}
			case PATENT_PREV -> open(p, CloudViewModel.View.PATENTS, null, Math.max(0, holder.page - 1));
			case PATENT_NEXT -> open(p, CloudViewModel.View.PATENTS, null, holder.page + 1);
			case PATENT_DETAIL -> open(p, CloudViewModel.View.PATENT, b.targetId(), holder.page);
			case PATENT_CALL -> {
				CloudActions.Result r = actions.createCall(p, fresh.targetId());
				feedback(p, r);
				if (r.ok() && r.refId() != null) open(p, CloudViewModel.View.CALL, r.refId(), 0);
				else open(p, CloudViewModel.View.PATENT, fresh.targetId(), holder.page);
			}
			case PATENT_VIEW -> {
				p.closeInventory();
				CloudActions.Result r = actions.viewArchive(p, fresh.targetId());
				feedback(p, r);
				if (!r.ok()) open(p, CloudViewModel.View.PATENT, fresh.targetId(), holder.page);
			}
			case CALL_PREV -> open(p, CloudViewModel.View.CALLS, null, Math.max(0, holder.page - 1));
			case CALL_NEXT -> open(p, CloudViewModel.View.CALLS, null, holder.page + 1);
			case CALL_DETAIL -> open(p, CloudViewModel.View.CALL, b.targetId(), holder.page);
			case CALL_STOCK -> {
				feedback(p, actions.stockCall(p, fresh.targetId()));
				open(p, CloudViewModel.View.CALL, fresh.targetId(), holder.page);
			}
			case CALL_TAKE -> {
				feedback(p, actions.takeCall(p, fresh.targetId()));
				open(p, CloudViewModel.View.CALL, fresh.targetId(), holder.page);
			}
			case CALL_PAUSE -> {
				feedback(p, actions.setCallRunning(p, fresh.targetId(), false));
				open(p, CloudViewModel.View.CALL, fresh.targetId(), holder.page);
			}
			case CALL_RESUME -> {
				feedback(p, actions.setCallRunning(p, fresh.targetId(), true));
				open(p, CloudViewModel.View.CALL, fresh.targetId(), holder.page);
			}
			case CALL_STOP_ASK -> open(p, CloudViewModel.View.CALL_STOP_ASK, fresh.targetId(), holder.page);
			case CALL_STOP_YES -> {
				feedback(p, actions.stopCall(p, fresh.targetId()));
				open(p, CloudViewModel.View.CALL, fresh.targetId(), holder.page);
			}
			case CALL_DELETE_ASK -> open(p, CloudViewModel.View.CALL_DELETE_ASK, fresh.targetId(), holder.page);
			case CALL_DELETE_YES -> {
				CloudActions.Result r = actions.deleteCall(p, fresh.targetId());
				feedback(p, r);
				if (r.ok()) open(p, CloudViewModel.View.CALLS, null, holder.page);
				else open(p, CloudViewModel.View.CALL, fresh.targetId(), holder.page);
			}
			default -> { }
		}
	}
}
