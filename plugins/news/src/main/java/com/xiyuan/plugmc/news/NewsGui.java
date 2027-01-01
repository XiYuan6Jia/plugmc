package com.xiyuan.plugmc.news;

import com.xiyuan.plugmc.ui.MenuSound;
import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsStat;
import com.xiyuan.plugmc.news.api.FinanceItem;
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

/** 服务器新闻界面：最新一期 + 矿物/农作物/财经新闻分类 + 往期；所有点击都只读。 */
final class NewsGui {
	static final int SIZE = 54;
	static final int PAGE_SIZE = 28;
	static final int SLOT_MINERALS = 20;
	static final int SLOT_CROPS = 24;
	static final int SLOT_FINANCE = 22;
	static final int SLOT_ANNUAL = 11;
	static final int SLOT_SPECIAL = 13;
	static final int SLOT_GALA = 15;
	static final int SLOT_BULLETIN = 38;
	static final int SLOT_PREV_ISSUE = 30;
	static final int SLOT_NEXT_ISSUE = 32;
	static final int SLOT_CHAT_REPORT = 52;
	static final int SLOT_ARCHIVE = 40;
	static final int SLOT_BACK = 45;
	static final int SLOT_CLOSE = 49;
	static final int SLOT_PREVIOUS_PAGE = 47;
	static final int SLOT_NEXT_PAGE = 51;

	private final NewsPlugin plugin;

	NewsGui(NewsPlugin plugin) {
		this.plugin = plugin;
	}

	enum Screen {
		HOME,
		DETAIL,
		ARCHIVE,
		FINANCE,
		FINANCE_DETAIL
	}

	static final class Holder implements InventoryHolder {
		final Screen screen;
		final String weekKey;
		final boolean preview;
		final boolean mineral;
		final int page;
		final String financeId;
		private final Inventory inventory;

		Holder(Screen screen, String weekKey, boolean preview, boolean mineral, int page, String title) {
			this(screen, weekKey, preview, mineral, page, title, "");
		}

		Holder(Screen screen, String weekKey, boolean preview, boolean mineral, int page, String title, String financeId) {
			this.screen = screen;
			this.weekKey = weekKey;
			this.preview = preview;
			this.mineral = mineral;
			this.page = page;
			this.financeId = financeId == null ? "" : financeId;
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
		inventory.setItem(SLOT_FINANCE, financeCategory(issue));
		if (Bukkit.getPluginManager().isPluginEnabled("bulletin"))
			inventory.setItem(SLOT_BULLETIN, item(Material.BELL, "&6服务器公告", "&7查看官方活动、玩法指南和更新"));
		if (Bukkit.getPluginManager().isPluginEnabled("newyear")) {
			inventory.setItem(SLOT_ANNUAL, item(Material.WRITABLE_BOOK, "&e我的 2026",
				"&7查看自己的旅途、收获与年度寄语"));
			inventory.setItem(SLOT_SPECIAL, item(Material.WRITTEN_BOOK, "&6年终特刊 · 一盏灯到一条街",
				"&7翻阅测试服从开服到跨年的开发故事"));
			inventory.setItem(SLOT_GALA, item(Material.FIREWORK_ROCKET, "&c岁华灯市",
				"&7点击获取烟花秀、主城和阿福致辞按钮"));
		}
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
			inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回活动与资讯"));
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
				inventory.setItem(SLOT_PREVIOUS_PAGE, nav(Material.ARROW, "&e上一页"));
			}
			if (safePage + 1 < pages) {
				inventory.setItem(SLOT_NEXT_PAGE, nav(Material.ARROW, "&e下一页"));
			}
		}
		inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回摘要"));
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	private void openArchive(Player player, int page, String weekKey, boolean preview) {
		List<NewsIssue> timeline = plugin.timeline();
		int pages = Math.max(1, (timeline.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int safePage = Math.max(0, Math.min(page, pages - 1));
		Holder holder = new Holder(Screen.ARCHIVE, weekKey, preview, false, safePage,
			"&0往期周报 &7(" + (safePage + 1) + "/" + pages + ")");
		Inventory inventory = holder.getInventory();
		fillBackground(inventory);
		inventory.setItem(4, item(Material.BOOKSHELF, "&6往期周报",
			"&7已发布 " + plugin.publishedCount() + " 期",
			"&7每周一自动结算上一周"));
		int start = safePage * PAGE_SIZE;
		int end = Math.min(start + PAGE_SIZE, timeline.size());
		// timeline is newest first in archive display.
		List<NewsIssue> newestFirst = newestFirst(timeline);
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
			inventory.setItem(SLOT_PREVIOUS_PAGE, nav(Material.ARROW, "&e上一页"));
		}
		if (safePage + 1 < pages) {
			inventory.setItem(SLOT_NEXT_PAGE, nav(Material.ARROW, "&e下一页"));
		}
		inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回服务器新闻"));
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	// ==================== 财经新闻 ====================

	private static ItemStack financeCategory(NewsIssue issue) {
		List<FinanceItem> finance = issue.finance();
		List<String> lore = new ArrayList<>();
		if (finance.isEmpty()) {
			lore.add("&7本期暂无财经新闻");
			lore.add("&8数据来自虚拟公司交易所的真实行情、经营与分红记录");
			lore.add("&8启用交易所后此处会自动生成财经新闻");
		} else {
			lore.add("&7共 &e" + finance.size() + " 条 &7· 行情综述 / 公司新闻 / 分红公告");
			int shown = 0;
			for (FinanceItem item : finance) {
				if (shown >= 5) {
					break;
				}
				if (item.isMarket()) {
					continue;
				}
				lore.add("&7  · " + NewsFormat.toneColor(item.tone()) + shorten(NewsFormat.clean(item.title()), 26));
				shown++;
			}
			if (finance.size() > shown + 1) {
				lore.add("&8……还有 " + (finance.size() - shown - 1) + " 条");
			}
			lore.add("&e点击查看财经新闻全文");
		}
		return item(Material.GOLD_INGOT, "&6财经新闻 &7· 行情与公司动态", lore.toArray(String[]::new));
	}

	private static String shorten(String text, int maxUnits) {
		if (text == null) {
			return "";
		}
		if (text.length() <= maxUnits) {
			return text;
		}
		return text.substring(0, Math.max(0, maxUnits - 1)) + "…";
	}

	void openFinance(Player player, String weekKey, boolean preview, int page) {
		NewsIssue issue = preview ? plugin.previewFor(weekKey) : plugin.findPublished(weekKey);
		if (issue == null) {
			openDefault(player);
			return;
		}
		List<FinanceItem> finance = issue.finance();
		int pages = Math.max(1, (finance.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int safePage = Math.max(0, Math.min(page, pages - 1));
		String title = "&0财经新闻 &7· " + NewsFormat.weekLabel(issue.week()) + (pages > 1 ? " &7" + (safePage + 1) + "/" + pages : "");
		Holder holder = new Holder(Screen.FINANCE, issue.week().key(), preview, false, safePage, title);
		Inventory inventory = holder.getInventory();
		fillBackground(inventory);
		inventory.setItem(4, item(Material.GOLD_INGOT, "&6财经新闻 &7· &e" + issue.week().key(),
			"&7由虚拟公司交易所的真实行情、经营与分红数据自动生成",
			"&7全部为服务器实际记录，不预测、不编造",
			preview ? "&e本周实时财经，每周一随周报一起定格" : "&7已随周报发布定格",
			"&7共 " + finance.size() + " 条：行情综述 / 公司新闻 / 分红公告"));
		if (finance.isEmpty()) {
			inventory.setItem(22, item(Material.GRAY_DYE, "&7本期暂无财经新闻",
				"&7若虚拟公司交易所（stocks）尚未启用，启用后会自动补上",
				"&7本期没有可报道的行情、经营或分红记录"));
		} else {
			int start = safePage * PAGE_SIZE;
			int end = Math.min(start + PAGE_SIZE, finance.size());
			for (int index = start; index < end; index++) {
				FinanceItem item = finance.get(index);
				int slot = 9 + (index - start);
				inventory.setItem(slot, financeIcon(item,
					"&e点击查看全文"));
			}
			// 在聊天栏查看本期全部财经新闻
			inventory.setItem(SLOT_CHAT_REPORT, item(Material.WRITTEN_BOOK, "&e在聊天栏查看本期财经新闻",
				"&7把本期 " + finance.size() + " 条财经新闻发到你的聊天栏"));
		}
		if (pages > 1) {
			if (safePage > 0) {
				inventory.setItem(SLOT_PREVIOUS_PAGE, nav(Material.ARROW, "&e上一页"));
			}
			if (safePage + 1 < pages) {
				inventory.setItem(SLOT_NEXT_PAGE, nav(Material.ARROW, "&e下一页"));
			}
		}
		inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回上一级"));
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	private void openFinanceDetail(Player player, String weekKey, boolean preview, int index) {
		NewsIssue issue = preview ? plugin.previewFor(weekKey) : plugin.findPublished(weekKey);
		if (issue == null || issue.finance().isEmpty()) {
			openFinance(player, weekKey, preview, 0);
			return;
		}
		List<FinanceItem> finance = issue.finance();
		int safeIndex = Math.max(0, Math.min(index, finance.size() - 1));
		FinanceItem financeItem = finance.get(safeIndex);
		String title = "&0财经新闻 &7· " + NewsFormat.weekLabel(issue.week()) + " &8" + (safeIndex + 1) + "/" + finance.size();
		Holder holder = new Holder(Screen.FINANCE_DETAIL, issue.week().key(), preview, false, safeIndex, title, financeItem.id());
		Inventory inventory = holder.getInventory();
		fillBackground(inventory);
		String tag = switch (financeItem.category()) {
			case FinanceItem.MARKET -> "行情综述";
			case FinanceItem.COMPANY -> "公司新闻";
			case FinanceItem.DIVIDEND -> "分红公告";
			default -> "财经新闻";
		};
		inventory.setItem(4, financeIcon(financeItem, null));
		// 正文：把每个段落折行后完整放进成书的 Lore，玩家可悬停/Shift 查看全文
		List<String> lore = new ArrayList<>();
		lore.add("&8" + tag + " · " + NewsFormat.weekLabel(issue.week()) + (preview ? "（实时）" : ""));
		lore.add(" ");
		for (String paragraph : financeItem.paragraphs()) {
			for (String line : NewsFormat.wrap(NewsFormat.clean(paragraph), 48)) {
				lore.add("&7" + line);
			}
			lore.add(" ");
		}
		lore.add("&8在下方点击「发到聊天栏」可复制全文；左右箭头切换上一条/下一条");
		ItemStack page = item(Material.WRITTEN_BOOK, "&6&l" + NewsFormat.clean(financeItem.title()), lore.toArray(String[]::new));
		inventory.setItem(22, page);
		if (safeIndex > 0) {
			inventory.setItem(SLOT_PREV_ISSUE, nav(Material.SPECTRAL_ARROW, "&e上一条"));
		}
		if (safeIndex + 1 < finance.size()) {
			inventory.setItem(SLOT_NEXT_ISSUE, nav(Material.SPECTRAL_ARROW, "&e下一条"));
		}
		inventory.setItem(SLOT_CHAT_REPORT, item(Material.PAPER, "&e把这条财经新闻发到聊天栏",
			"&7完整标题与正文发送到你的聊天栏"));
		inventory.setItem(SLOT_BACK, nav(Material.ARROW, "&e返回财经列表"));
		inventory.setItem(SLOT_CLOSE, nav(Material.BARRIER, "&c关闭"));
		player.openInventory(inventory);
	}

	private static ItemStack financeIcon(FinanceItem financeItem, String clickHint) {
		String color = NewsFormat.toneColor(financeItem.tone());
		String prefix = switch (financeItem.category()) {
			case FinanceItem.MARKET -> "&6[综述] ";
			case FinanceItem.COMPANY -> "&b[公司] ";
			case FinanceItem.DIVIDEND -> "&d[分红] ";
			default -> "";
		};
		Material material = Material.matchMaterial(financeItem.icon());
		if (material == null || !material.isItem()) {
			material = switch (financeItem.category()) {
				case FinanceItem.MARKET -> Material.GOLD_INGOT;
				case FinanceItem.DIVIDEND -> Material.EMERALD;
				default -> Material.PAPER;
			};
		}
		List<String> lore = new ArrayList<>();
		for (String paragraph : financeItem.paragraphs()) {
			for (String line : NewsFormat.wrap(NewsFormat.clean(paragraph), 44)) {
				lore.add("&7" + line);
			}
			lore.add(" ");
		}
		if (clickHint != null) {
			lore.add(clickHint);
		}
		return item(material, prefix + color + NewsFormat.clean(financeItem.title()), lore.toArray(String[]::new));
	}

	void handleClick(Player player, Holder holder, int slot) {
		ItemStack icon = holder.inventory.getItem(slot);
		if (icon == null || icon.getType() == Material.BLACK_STAINED_GLASS_PANE) return;
		if (slot == SLOT_BACK) MenuSound.BACK.play(player);
		else if (slot == SLOT_CLOSE) MenuSound.CLOSE.play(player);
		else if (slot == SLOT_PREVIOUS_PAGE || slot == SLOT_NEXT_PAGE
			|| ((holder.screen == Screen.HOME || holder.screen == Screen.FINANCE_DETAIL)
				&& (slot == SLOT_PREV_ISSUE || slot == SLOT_NEXT_ISSUE))) MenuSound.PAGE.play(player);
		else if (slot == SLOT_CHAT_REPORT || (holder.screen == Screen.HOME && slot != 4)
			|| (holder.screen == Screen.ARCHIVE || holder.screen == Screen.FINANCE) && slot >= 9 && slot < 9 + PAGE_SIZE) {
			MenuSound.OPEN.play(player);
		}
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
			return;
		}
		if (holder.screen == Screen.FINANCE) {
			handleFinanceClick(player, holder, slot);
			return;
		}
		if (holder.screen == Screen.FINANCE_DETAIL) {
			handleFinanceDetailClick(player, holder, slot);
		}
	}

	private void handleHomeClick(Player player, Holder holder, int slot) {
		switch (slot) {
			case SLOT_BULLETIN -> Bukkit.getScheduler().runTask(plugin, () -> {
				if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder(false) != holder) return;
				if (!player.performCommand("bulletin")) player.sendMessage("活动公告暂不可用。");
			});
			case SLOT_ANNUAL, SLOT_SPECIAL, SLOT_GALA -> {
				if (!Bukkit.getPluginManager().isPluginEnabled("newyear")) return;
				Bukkit.getScheduler().runTask(plugin, () -> {
					if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder(false) != holder) return;
					player.closeInventory();
					player.performCommand(slot == SLOT_ANNUAL ? "newyear report"
						: slot == SLOT_SPECIAL ? "newyear special" : "newyear");
				});
			}
			case SLOT_MINERALS -> openDetail(player, holder.weekKey, holder.preview, true, 0);
			case SLOT_CROPS -> openDetail(player, holder.weekKey, holder.preview, false, 0);
			case SLOT_FINANCE -> openFinance(player, holder.weekKey, holder.preview, 0);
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
					player.sendMessage(NewsText.component(NewsFormat.chatReport(issue, plugin.zone(), true, issue.finance())));
				}
			}
			case SLOT_ARCHIVE -> openArchive(player, 0, holder.weekKey, holder.preview);
			case SLOT_BACK -> {
				player.closeInventory();
				if (plugin.serverMenuAvailable()) {
					player.performCommand("server-menu:menu world");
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
		if (slot == SLOT_PREVIOUS_PAGE && holder.page > 0) {
			openDetail(player, holder.weekKey, holder.preview, holder.mineral, holder.page - 1);
		} else if (slot == SLOT_BACK) {
			openHome(player, holder.weekKey, holder.preview);
		}
	}

	private void handleArchiveClick(Player player, Holder holder, int slot) {
		if (slot == SLOT_CLOSE) {
			player.closeInventory();
			return;
		}
		if (slot == SLOT_BACK) {
			if (holder.weekKey == null || holder.weekKey.isEmpty()) openDefault(player);
			else openHome(player, holder.weekKey, holder.preview);
			return;
		}
		if (slot == SLOT_NEXT_PAGE) {
			openArchive(player, holder.page + 1, holder.weekKey, holder.preview);
			return;
		}
		if (slot == SLOT_PREVIOUS_PAGE) {
			if (holder.page > 0) {
				openArchive(player, holder.page - 1, holder.weekKey, holder.preview);
			}
			return;
		}
		if (slot < 9 || slot >= 9 + PAGE_SIZE) {
			return;
		}
		List<NewsIssue> newestFirst = newestFirst(plugin.timeline());
		int index = holder.page * PAGE_SIZE + (slot - 9);
		if (index >= 0 && index < newestFirst.size()) {
			NewsIssue issue = newestFirst.get(index);
			openHome(player, issue.week().key(), !issue.published());
		}
	}

	private void handleFinanceClick(Player player, Holder holder, int slot) {
		if (slot == SLOT_CLOSE) {
			player.closeInventory();
			return;
		}
		NewsIssue issue = holder.preview ? plugin.previewFor(holder.weekKey) : plugin.findPublished(holder.weekKey);
		if (issue == null) {
			openDefault(player);
			return;
		}
		if (slot == SLOT_NEXT_PAGE) {
			openFinance(player, holder.weekKey, holder.preview, holder.page + 1);
			return;
		}
		if (slot == SLOT_BACK && com.xiyuan.plugmc.ui.MenuOrigin.back(player, "finance")) return;
		if (slot == SLOT_BACK || slot == SLOT_PREVIOUS_PAGE) {
			if (slot == SLOT_PREVIOUS_PAGE && holder.page > 0) {
				openFinance(player, holder.weekKey, holder.preview, holder.page - 1);
			} else {
				openHome(player, holder.weekKey, holder.preview);
			}
			return;
		}
		if (slot == SLOT_CHAT_REPORT) {
			String label = holder.weekKey + (holder.preview ? " · 本周实时" : "");
			player.sendMessage(NewsText.component(NewsFormat.financeReport(label, issue.finance())));
			return;
		}
		if (slot >= 9 && slot < 9 + PAGE_SIZE) {
			int index = holder.page * PAGE_SIZE + (slot - 9);
			if (index >= 0 && index < issue.finance().size()) {
				openFinanceDetail(player, holder.weekKey, holder.preview, index);
			}
		}
	}

	private void handleFinanceDetailClick(Player player, Holder holder, int slot) {
		if (slot == SLOT_CLOSE) {
			player.closeInventory();
			return;
		}
		NewsIssue issue = holder.preview ? plugin.previewFor(holder.weekKey) : plugin.findPublished(holder.weekKey);
		if (issue == null || issue.finance().isEmpty()) {
			openDefault(player);
			return;
		}
		List<FinanceItem> finance = issue.finance();
		int index = holder.page;
		if (slot == SLOT_PREV_ISSUE) {
			openFinanceDetail(player, holder.weekKey, holder.preview, index - 1);
			return;
		}
		if (slot == SLOT_NEXT_ISSUE) {
			openFinanceDetail(player, holder.weekKey, holder.preview, index + 1);
			return;
		}
		if (slot == SLOT_BACK) {
			openFinance(player, holder.weekKey, holder.preview, index / PAGE_SIZE);
			return;
		}
		if (slot == SLOT_CHAT_REPORT && index >= 0 && index < finance.size()) {
			player.sendMessage(NewsText.component("&6&l财经新闻 &7· &e" + holder.weekKey + "\n" + NewsFormat.financeItem(finance.get(index))));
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

	/** 按周次从新到旧排列；不用 List.reverse，因为已发布会是周一排序而本周预览要排在最前。 */
	private static List<NewsIssue> newestFirst(List<NewsIssue> timeline) {
		List<NewsIssue> sorted = new ArrayList<>(timeline);
		sorted.sort((left, right) -> right.week().key().compareTo(left.week().key()));
		return sorted;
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
