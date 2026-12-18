package com.xiyuan.plugmc.shopkeeper;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.xiyuan.plugmc.news.api.NewsIssue;
import com.xiyuan.plugmc.news.api.NewsSection;
import com.xiyuan.plugmc.news.api.NewsService;
import com.xiyuan.plugmc.news.api.NewsStat;
import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 每周 AI 店主复盘：读取经济交易与新闻产出，生成上架与定价提案，最终由服务器校验应用。 */
final class WeeklyReviewer {
	private final ShopkeeperPlugin plugin;
	private final MerchantBook book;
	private volatile boolean inFlight;
	private volatile long lastAttemptAt;

	WeeklyReviewer(ShopkeeperPlugin plugin, MerchantBook book) { this.plugin = plugin; this.book = book; }

	boolean inFlight() { return inFlight; }

	static String isoWeek(long now, ZoneId zone) {
		LocalDate d = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
		int year = d.get(IsoFields.WEEK_BASED_YEAR);
		int week = d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
		return String.format("%04d-W%02d", year, week);
	}

	/** 每分钟调用；若当前周尚未复盘（或发现新的已发布新闻周）则异步触发一次。 */
	void maybeRun(ShopkeeperConfig cfg, ShopkeeperConfig.Weekly w) {
		if (!w.enabled() || inFlight) return;
		long now = System.currentTimeMillis();
		if (now - lastAttemptAt < 5 * 60_000L) return;
		String week = isoWeek(now, ZoneId.of("Asia/Shanghai"));
		String latestNewsWeek = latestNewsWeek();
		String target = latestNewsWeek != null && latestNewsWeek.compareTo(week) <= 0 ? week : week;
		if (week.equals(book.lastPriceReviewWeek())) return;
		lastAttemptAt = now;
		inFlight = true;
		try { run(week, cfg, w); }
		catch (RuntimeException exception) { inFlight = false; plugin.getLogger().warning("每周定价复盘启动失败: " + exception.getMessage()); }
	}

	private String latestNewsWeek() {
		try {
			RegisteredServiceProvider<NewsService> r = Bukkit.getServicesManager().getRegistration(NewsService.class);
			NewsService s = r == null ? null : r.getProvider();
			if (s == null) return null;
			return s.latestPublished().map(i -> i.week().key()).orElse(null);
		} catch (Throwable ignored) { return null; }
	}

	/** 测试/管理员强制触发：忽略本周已复盘标记。 */
	void runNow(ShopkeeperConfig cfg, ShopkeeperConfig.Weekly w) {
		if (inFlight) return; lastAttemptAt = 0; inFlight = true;
		String week = isoWeek(System.currentTimeMillis(), ZoneId.of("Asia/Shanghai"));
		try { run(week, cfg, w); } catch (RuntimeException e) { inFlight = false; plugin.getLogger().warning("手动定价复盘失败: " + e.getMessage()); }
	}

	private void run(String week, ShopkeeperConfig cfg, ShopkeeperConfig.Weekly w) {
		var entries = book.snapshotEntries();
		List<MerchantBook.Entry> stocked = entries.stream().filter(e -> e.stock > 0).sorted((a,b) -> Long.compare(b.stock, a.stock)).toList();
		if (stocked.isEmpty()) { book.markPriceReview(week, "库存为空，本周无商品可上架"); inFlight = false; plugin.getLogger().info("每周定价复盘: 库存为0，跳过"); return; }
		var catalogMap = new LinkedHashMap<String, BigDecimal>();
		for (var item : plugin.catalogList()) if (item.buyPrice() != null) catalogMap.put(item.id(), item.buyPrice());
		String prompt = buildPrompt(week, stocked, catalogMap, w);
		var messages = new JsonArray(); messages.add(LlmClient.turn("system", prompt));
		messages.add(LlmClient.turn("user", "请给出 " + week + " 的本周上架与调价 JSON。"));
		plugin.getLlm().completePlain(cfg.api(), messages, w.maxTokens()).whenComplete((body, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
			try {
				if (err != null) { plugin.getLogger().warning("每周定价复盘 API 失败: " + ShopkeeperPlugin.rootMessage(err)); inFlight = false; return; }
				WeeklyReview.Result r = WeeklyReview.parse(body, stocked, catalogMap, cfg);
				if (r == null) { plugin.getLogger().warning("每周定价复盘 JSON 无效，保留原价原上架；下次重试"); inFlight = false; return; }
				book.applyPriceReview(week, r.prices(), r.listed(), r.summary());
				inFlight = false;
				book.log("每周复盘 " + week + ": 上架 " + r.listed().size() + " 种，调价 " + r.prices().size() + " 种 | " + r.summary());
				plugin.getLogger().info("每周定价复盘完成: " + week + " 上架 " + r.listed().size() + " 种，调价 " + r.prices().size() + " 种");
			} catch (RuntimeException ex) { inFlight = false; plugin.getLogger().warning("每周定价复盘应用失败: " + ex.getClass().getSimpleName() + ": " + ex.getMessage()); }
		}));
	}

	private String buildPrompt(String week, List<MerchantBook.Entry> stocked, Map<String, BigDecimal> base, ShopkeeperConfig.Weekly w) {
		StringBuilder sb = new StringBuilder();
		sb.append("你是 Minecraft 测试服里的 AI 店主阿福。现在是每周经营复盘，你要根据上周交易量、当前库存和服务器新闻的产出量，决定本周哪些有库存的商品上架，并调整售价/收购价。\n");
		sb.append("规则（服务器强制，你要遵守）：\n");
		sb.append("- 只能从下面有库存的商品列表选择上架，最多 ").append(w.maxListed()).append(" 种；stock<=0 的绝不能上架。\n");
		sb.append("- sell=新的出售单价，必须在该商品目录原价的 [").append(w.minSellFactor()).append("×, ").append(w.maxSellFactor()).append("×] 之间；buy=新的回收单价，必须在 [").append(w.minBuybackFactor()).append("×, ").append(w.maxBuybackFactor()).append("×] 之间；buy 必须低于 sell。\n");
		sb.append("- 交易量 sold=玩家上周从店主买了多少；bought=店主上周从玩家收了多少；库存 stock；产出量 production 来自服务器新闻（没有该商品数据就写 0 或忽略）。\n");
		sb.append("- 畅销或产出减少 → 可适度提价；滞销、高库存或产出大增 → 可适度降价收购价来平衡。不要剧烈波动。\n");
		sb.append("- 不要编造不存在的商品；建议理由简明扼要。\n");
		sb.append("只输出合法 JSON：{\"summary\":\"本周一句经营总结\",\"items\":[{\"item\":\"商品id\",\"listed\":true,\"sell\":1.00,\"buy\":0.50,\"reason\":\"简短理由\"}]}\n");
		sb.append("【本周】").append(week).append("\n");
		sb.append("【有库存商品：id | 名称 | 库存 | 当前售价 | 当前收购价 | 本周店主卖出sold | 本周店主回收bought】\n");
		int n = 0;
		for (MerchantBook.Entry e : stocked) { if (++n > 120) break; sb.append(e.itemId).append(" | ").append(e.displayName).append(" | ").append(e.stock).append(" | ").append(e.sellPrice).append(" | ").append(e.buyPrice).append(" | 上周阿福卖出 ").append(e.soldQty).append(" | 上周阿福回收 ").append(e.boughtQty).append(" | 全局商店成交次数 ").append(book.globalTradeEvents(e.itemId)).append("\n"); }
		sb.append("【服务器新闻产出（上周/本周预览，key|标签|数量）】\n");
		sb.append(newsDigest());
		return sb.toString();
	}

	private String newsDigest() {
		try {
			NewsService s = Bukkit.getServicesManager().load(NewsService.class);
			if (s == null) return "（news 插件不可用）\n";
			NewsIssue issue = s.latestPublished().orElseGet(s::currentPreview);
			if (issue == null) return "（暂无新闻数据）\n";
			StringBuilder b = new StringBuilder("新闻周: ").append(issue.week().key()).append(issue.published() ? " (已发布)" : " (本周预览)").append("\n");
			for (NewsSection sec : issue.sections()) {
				b.append("[").append(sec.title()).append("]\n");
				int c = 0;
				for (NewsStat stat : sec.stats()) { if (++c > 100) break; b.append(stat.key()).append(" | ").append(stat.label()).append(" | ").append(stat.amount()).append("\n"); }
			}
			return b.toString();
		} catch (Throwable t) { return "（news 读取失败）\n"; }
	}

}
