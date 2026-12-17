package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsStat;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 服务器新闻界面：最新一期 + 矿物/农作物分类 + 往期；所有点击都只读。 */
final class NewsGui {
	static final int SIZE = 54;
	static final int PAGE_SIZE = 28;
	static final int SLOT_MINERALS = 20;
	static final int SLOT_CROPS = 24;
	static final int SLOT_PREV_ISSUE = 30;
	static final int SLOT_NEXT_ISSUE = 32;
	static final int SLOT_CHAT_REPORT = 34;
	static final int SLOT_ARCHIVE = 40;
	static final int SLOT_BACK = 45;
	static final int SLOT_CLOSE = 49;
	static final int SLOT_NEXT_PAGE = 53;

	private final NewsPlugin plugin;

	NewsGui(NewsPlugin plugin) {
		this.plugin = plugin;
	}

	enum Screen {
		HOME,
		DETAIL,
		ARCHIVE
	}

	static final class Holder implements InventoryHolder {
		final Screen screen;
		final String weekKey;
		final boolean preview;
		final boolean mineral;
		final int page;
		private final Inventory inventory;

		Holder(Screen screen, String weekKey, boolean preview, boolean mineral, int page, String title) {
			this.screen = screen;
			this.weekKey = weekKey;
			this.preview = preview;
			this.mineral = mineral;
			this.page = page;
			this.inventory = Bukkit.createInventory(this, SIZE, NewsText.component(title));
		}

		@Override
		public Inventory getInventory() {
			return inventory;
		}
	}

	void openDefault(Player player) {
		NewsIssue latest = plugin.latestIssue();
		if (latest != null) {
			openHome(player, latest.week().key(), false);
		} else {
			openPreview(player);
		}
	}

	void openPreview(Player player) {
		openHome(player, plugin.currentWeek().key(), true);
	}

	void openHome(Player player, String weekKey, boolean preview) {
		NewsIssue issue = preview ? plugin.previewFor(weekKey) : plugin.findPublished(weekKey);
		if (issue == null) {
			player.sendMessage(NewsText.component("&c找不到这一期周报：" + weekKey));
			return;
		}
		String title = (preview ? "&0本周预览 " : "&0服务器新闻 ") + NewsFormat.weekLabel(issue.week());
		Holder holder = new Holder(Screen.HOME, issue.week().key(), preview, false, 0, title);
		Inventory inventory = holder.getInventory();
		fillBackground(inventory);
		inventory.setItem(4, item(preview ? Material.WRITABLE_BOOK : Material.PAPER,
			"&6服务器周报 &e" + issue.week().key(),
			"&7统计区间：&f" + NewsFormat.range(issue.week()),
			preview ? "&e本周实时统计，每周一自动发布"
				: "&7发布时间：&f" + NewsFormat.time(issue.publishedAt(), plugin.zone()),
			"&7口径：玩家挖掉的矿石方块、收获的农作物产物",
			issue.complete() ? "&8本周从周一 00:00 开始完整记录"
				: "&e本周从 " + NewsFormat.time(issue.coveredFrom(), plugin.zone()) + " 起记录，数据不完整"));
		inventory.setItem(SLOT_MINERALS, category(Material.IRON_PICKAXE, "矿物开采",
			issue.section(NewsLedger.MINERALS).orElse(null), "&e点击查看每种矿物的数量"));
		inventory.setItem(SLOT_CROPS, category(Material.WHEAT, "农作物产量",
			issue.section(NewsLedger.CROPS).orElse(null), "&e点击查看每种农作物的数量"));
		List<NewsIssue> timeline = plugin.timeline();
		int index = timelineIndex(timeline, issue);
		if (index > 0) {
			inventory.setItem(SLOT_PREV_ISSUE, nav(Material.ARROW, "&e上一期"));
		}
		if (index >= 0 && index + 1 < timeline.size()) {
			inventory.setItem(SLOT_NEXT_ISSUE, nav(Material.ARROW, "&e下一期"));
		}
		inventory.setItem(SLOT_CHAT_REPORT, item(Material.WRITTEN_BOOK, "&e在聊天栏查看这份周报",
			"&7把完整统计发送到聊天栏"));
		inventory.setItem(SLOT_ARCHIVE, item(Material.BOOKSHELF, "&b往期周报",
			"&7已发布 " + plugin.publishedCount() + " 期",
			"&e点击查看往期"));
		if (plugin.serverMenuAvailable()) {
			inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回服务器菜单"));
		} else {
			inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回关闭"));
		}
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	private void openDetail(Player player, String weekKey, boolean preview, boolean mineral, int page) {
		NewsIssue issue = preview ? plugin.previewFor(weekKey) : plugin.findPublished(weekKey);
		if (issue == null) {
			openDefault(player);
			return;
		}
		NewsSection section = issue.section(mineral ? NewsLedger.MINERALS : NewsLedger.CROPS).orElse(null);
		if (section == null) {
			return;
		}
		int pages = Math.max(1, (section.stats().size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int safePage = Math.max(0, Math.min(page, pages - 1));
		String title = (mineral ? "&0矿物开采 " : "&0农作物产量 ") + NewsFormat.weekLabel(issue.week())
			+ (pages > 1 ? " &7" + (safePage + 1) + "/" + pages : "");
		Holder holder = new Holder(Screen.DETAIL, issue.week().key(), preview, mineral, safePage, title);
		Inventory inventory = holder.getInventory();
		fillBackground(inventory);
		inventory.setItem(4, item(mineral ? Material.IRON_PICKAXE : Material.WHEAT,
			"&6" + section.title() + " &7· &e" + NewsFormat.number(section.total()) + " " + section.unit(),
			"&7" + section.description(),
			"&7周次：&f" + issue.week().key() + "  &8(" + NewsFormat.range(issue.week()) + ")",
			issue.complete() ? "&8点击下方条目查看全部" : "&e本期数据不完整"));
		int start = safePage * PAGE_SIZE;
		int end = Math.min(start + PAGE_SIZE, section.stats().size());
		int slot = 9;
		for (int index = start; index < end; index++) {
			NewsStat stat = section.stats().get(index);
			inventory.setItem(slot++, item(materialOf(mineral, stat.key()),
				"&f" + stat.label() + " &e×" + NewsFormat.number(stat.amount()),
				"&7占本期总量：&f" + NewsFormat.percent(stat.amount(), section.total()),
				"&8" + stat.key().toLowerCase(Locale.ROOT)));
		}
		if (section.stats().isEmpty()) {
			inventory.setItem(22, item(Material.GRAY_DYE, "&7本期暂无记录",
				preview ? "&7本周数据还在实时累计" : "&7这一周没有收到对应的挖掘或收获记录"));
		}
		if (pages > 1) {
			if (safePage > 0) {
				inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e上一页"));
			}
			if (safePage + 1 < pages) {
				inventory.setItem(SLOT_NEXT_PAGE, nav(Material.ARROW, "&e下一页"));
			}
		}
		if (safePage == 0) {
			inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回摘要"));
		}
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	private void openArchive(Player player, int page) {
		List<NewsIssue> timeline = plugin.timeline();
		int pages = Math.max(1, (timeline.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int safePage = Math.max(0, Math.min(page, pages - 1));
		Holder holder = new Holder(Screen.ARCHIVE, "", false, false, safePage,
			"&0往期周报 &7(" + (safePage + 1) + "/" + pages + ")");
		Inventory inventory = holder.getInventory();
		fillBackground(inventory);
		inventory.setItem(4, item(Material.BOOKSHELF, "&6往期周报",
			"&7已发布 " + plugin.publishedCount() + " 期",
			"&7每周一自动结算上一周"));
		int start = safePage * PAGE_SIZE;
		int end = Math.min(start + PAGE_SIZE, timeline.size());
		// timeline is newest first in archive display.
		List<NewsIssue> newestFirst = new ArrayList<>(timeline);
		java.util.Collections.reverse(newestFirst);
		for (int index = start; index < end; index++) {
			NewsIssue issue = newestFirst.get(index);
			int slot = 9 + (index - start);
			inventory.setItem(slot, item(issue.published() ? Material.PAPER : Material.WRITABLE_BOOK,
				"&e" + issue.week().key() + (issue.published() ? "" : " &7（本周预览）"),
				"&7" + NewsFormat.range(issue.week()),
				"&7矿物 &e" + NewsFormat.number(issue.total(NewsLedger.MINERALS)) + " 块"
					+ "  &7农作物 &e" + NewsFormat.number(issue.total(NewsLedger.CROPS)) + " 个",
				issue.published()
					? (issue.complete() ? "&8点击查看这一期" : "&e这一期数据不完整，点击查看")
					: "&e本周实时数据，点击查看"));
		}
		if (safePage > 0) {
			inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e上一页"));
		}
		if (safePage + 1 < pages) {
			inventory.setItem(SLOT_NEXT_PAGE, nav(Material.ARROW, "&e下一页"));
		}
		inventory.setItem(48, nav(Material.ARROW, "&e返回服务器新闻"));
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	void handleClick(Player player, Holder holder, int slot) {
		if (holder.screen == Screen.HOME) {
			handleHomeClick(player, holder, slot);
			return;
		}
		if (holder.screen == Screen.DETAIL) {
			handleDetailClick(player, holder, slot);
			return;
		}
		if (holder.screen == Screen.ARCHIVE) {
			handleArchiveClick(player, holder, slot);
		}
	}

	private void handleHomeClick(Player player, Holder holder, int slot) {
		switch (slot) {
			case SLOT_MINERALS -> openDetail(player, holder.weekKey, holder.preview, true, 0);
			case SLOT_CROPS -> openDetail(player, holder.weekKey, holder.preview, false, 0);
			case SLOT_PREV_ISSUE, SLOT_NEXT_ISSUE -> {
				List<NewsIssue> timeline = plugin.timeline();
				int index = -1;
				for (int i = 0; i < timeline.size(); i++) {
					if (timeline.get(i).week().key().equals(holder.weekKey)) {
						index = i;
						break;
					}
				}
				int target = index + (slot == SLOT_PREV_ISSUE ? -1 : 1);
				if (index >= 0 && target >= 0 && target < timeline.size()) {
					NewsIssue next = timeline.get(target);
					openHome(player, next.week().key(), !next.published());
				}
			}
			case SLOT_CHAT_REPORT -> {
				NewsIssue issue = holder.preview ? plugin.previewFor(holder.weekKey) : plugin.findPublished(holder.weekKey);
				if (issue != null) {
					player.sendMessage(NewsText.component(NewsFormat.chatReport(issue, plugin.zone(), true)));
				}
			}
			case SLOT_ARCHIVE -> openArchive(player, 0);
			case SLOT_BACK -> {
				player.closeInventory();
				if (plugin.serverMenuAvailable()) {
					player.performCommand("menu");
				}
			}
			case SLOT_CLOSE -> player.closeInventory();
			default -> {
			}
		}
	}

	private void handleDetailClick(Player player, Holder holder, int slot) {
		if (slot == SLOT_CLOSE) {
			player.closeInventory();
			return;
		}
		if (slot == SLOT_NEXT_PAGE) {
			openDetail(player, holder.weekKey, holder.preview, holder.mineral, holder.page + 1);
			return;
		}
		if (slot == SLOT_BACK) {
			if (holder.page > 0) {
				openDetail(player, holder.weekKey, holder.preview, holder.mineral, holder.page - 1);
			} else {
				openHome(player, holder.weekKey, holder.preview);
			}
		}
	}

	private void handleArchiveClick(Player player, Holder holder, int slot) {
		if (slot == SLOT_CLOSE) {
			player.closeInventory();
			return;
		}
		if (slot == 48) {
			openDefault(player);
			return;
		}
		if (slot == SLOT_NEXT_PAGE) {
			openArchive(player, holder.page + 1);
			return;
		}
		if (slot == SLOT_BACK) {
			if (holder.page > 0) {
				openArchive(player, holder.page - 1);
			}
			return;
		}
		if (slot < 9 || slot >= 9 + PAGE_SIZE) {
			return;
		}
		List<NewsIssue> newestFirst = new ArrayList<>(plugin.timeline());
		java.util.Collections.reverse(newestFirst);
		int index = holder.page * PAGE_SIZE + (slot - 9);
		if (index >= 0 && index < newestFirst.size()) {
			NewsIssue issue = newestFirst.get(index);
			openHome(player, issue.week().key(), !issue.published());
		}
	}

	private static int timelineIndex(List<NewsIssue> timeline, NewsIssue issue) {
		for (int i = 0; i < timeline.size(); i++) {
			if (timeline.get(i).week().key().equals(issue.week().key())) {
				return i;
			}
		}
		return -1;
	}

	private void fillBackground(Inventory inventory) {
		ItemStack pane = item(Material.BLACK_STAINED_GLASS_PANE, " ");
		for (int slot = 0; slot < SIZE; slot++) {
			inventory.setItem(slot, pane.clone());
		}
	}

	private static ItemStack category(Material material, String title, NewsSection section, String clickHint) {
		List<String> lore = new ArrayList<>();
		if (section != null && section.total() > 0) {
			lore.add("&7全服共 &e" + NewsFormat.number(section.total()) + " " + section.unit());
			for (int index = 0; index < Math.min(5, section.stats().size()); index++) {
				NewsStat stat = section.stats().get(index);
				lore.add("&7  · &f" + stat.label() + " &e" + NewsFormat.number(stat.amount()));
			}
			if (section.stats().size() > 5) {
				lore.add("&8……还有 " + (section.stats().size() - 5) + " 种");
			}
		} else {
			lore.add("&7本期暂无记录");
		}
		lore.add(clickHint);
		return item(material, "&6" + title, lore.toArray(String[]::new));
	}

	private static ItemStack nav(Material material, String name) {
		return item(material, name);
	}

	private static Material materialOf(boolean mineral, String key) {
		try {
			Material material = Material.valueOf(key);
			if (material.isItem()) {
				return material;
			}
		} catch (IllegalArgumentException ignored) {
		}
		return mineral ? Material.STONE : Material.WHEAT;
	}

	static ItemStack item(Material material, String name, String... lore) {
		ItemStack stack = new ItemStack(material);
		ItemMeta meta = stack.getItemMeta();
		if (meta != null) {
			meta.displayName(NewsText.component(name));
			if (lore.length > 0) {
				List<net.kyori.adventure.text.Component> lines = new ArrayList<>();
				for (String line : lore) {
					lines.add(NewsText.component(line));
				}
				meta.lore(lines);
			}
			stack.setItemMeta(meta);
		}
		return stack;
	}
}
