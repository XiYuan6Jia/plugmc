package com.xiyuan.plugmc.servermenu;

import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

public final class MenuHolder implements InventoryHolder {
	public enum Page {
		MAIN,
		TREE,
		PANEL,
		STOCKS,
		PLUGINS,
		ADMIN,
		HUB,
		COSMETIC,
		VAULT,
		/** 服务器新闻加载失败时的占位页。 */
		NEWS,
		/** 云端机器服务不可用时的占位页。 */
		CLOUD_MACHINE,
		/** 主菜单分类子页（交易/玩法/世界），subject 为分类 id。 */
		SUBPAGE
	}

	private final Map<Integer, Runnable> actions = new java.util.HashMap<>();
	private final Inventory inventory;
	private final Map<Integer, MenuButton> buttons;
	private final Page page;
	private final int pageNumber;
	/** 分类页标识，供返回与刷新时重新渲染。 */
	private final String subject;

	public MenuHolder(int size, String title, Map<Integer, MenuButton> buttons, Page page, int pageNumber) {
		this(size, title, buttons, page, pageNumber, "");
	}

	public MenuHolder(int size, String title, Map<Integer, MenuButton> buttons, Page page, int pageNumber,
					  String subject) {
		this.buttons = buttons;
		this.page = page;
		this.pageNumber = pageNumber;
		this.subject = subject == null ? "" : subject;
		this.inventory = Bukkit.createInventory(this, size, MenuText.component(title));
	}

	@Override
	public Inventory getInventory() {
		return inventory;
	}

	public MenuButton getButton(int slot) {
		return buttons.get(slot);
	}

	public Page getPage() {
		return page;
	}

	public int getPageNumber() {
		return pageNumber;
	}

	public String getSubject() {
		return subject;
	}

	public void button(int slot, ItemStack icon, Runnable action) {
		setButtonItem(slot, icon);
		actions.put(slot, action);
	}

	public void click(int slot) {
		Runnable action = actions.get(slot);
		if (action != null) action.run();
	}

	public void setButtonItem(int slot, ItemStack item) {
		inventory.setItem(slot, item);
	}
}
