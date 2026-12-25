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
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 每周 AI 店主复盘：读取经济交易与新闻产出，生成上架、定价与收购清单提案，最终由服务器校验应用。 */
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
		if (entries.isEmpty()) { book.markPriceReview(week, "目录为空，本周无商品可复盘"); inFlight = false; plugin.getLogger().info("每周定价复盘: 目录为空，跳过"); return; }
		var catalogMap = new LinkedHashMap<String, BigDecimal>();
		for (var item : plugin.catalogList()) if (item.buyPrice() != null) catalogMap.put(item.id(), item.buyPrice());
		// 即使当前库存为 0，也允许 AI 从全部目录候选中批准收购（买回有销路的货），所以不再因 stocked 为空而跳过。
		String prompt = buildPrompt(week, stocked, entries, catalogMap, w);
		var messages = new JsonArray(); messages.add(LlmClient.turn("system", prompt));
		messages.add(LlmClient.turn("user", "请给出 " + week + " 的本周上架、调价与收购清单 JSON。"));
		plugin.getLlm().completePlain(cfg.api(), messages, w.maxTokens()).whenComplete((body, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
			try {
				if (err != null) { plugin.getLogger().warning("每周定价复盘 API 失败: " + ShopkeeperPlugin.rootMessage(err)); inFlight = false; return; }
				WeeklyReview.Result r = WeeklyReview.parse(body, stocked, entries, catalogMap, cfg);
				if (r == null) { plugin.getLogger().warning("每周定价复盘 JSON 无效，保留原价原上架；下次重试"); inFlight = false; return; }
				book.applyPriceReview(week, r.prices(), r.listed(), r.buybacks(), r.summary());
				inFlight = false;
				book.log("每周复盘 " + week + ": 上架 " + r.listed().size() + " 种，调价 " + r.prices().size() + " 种，收购 " + r.buybacks().size() + " 种 | " + r.summary());
				plugin.getLogger().info("每周定价复盘完成: " + week + " 上架 " + r.listed().size() + " 种，调价 " + r.prices().size() + " 种，收购 " + r.buybacks().size() + " 种");
			} catch (RuntimeException ex) { inFlight = false; plugin.getLogger().warning("每周定价复盘应用失败: " + ex.getClass().getSimpleName() + ": " + ex.getMessage()); }
		}));
	}

	private String buildPrompt(String week, List<MerchantBook.Entry> stocked, List<MerchantBook.Entry> allEntries, Map<String, BigDecimal> base, ShopkeeperConfig.Weekly w) {
		StringBuilder sb = new StringBuilder();
		sb.append("你是 Minecraft 测试服里的 AI 店主阿福，是自负盈亏的生意人。现在是每周经营复盘：根据上周交易量、当前库存、全局成交热度和服务器新闻的产出量，决定本周哪些有库存的商品上架、如何调整售价/收购价，并给出本周收购清单 buybacks。\n");
		sb.append("【你自负盈亏】收货的钱立刻从你的现金账户扣除；收来的货如果卖不出去就是你的亏损，不能指望服务器兜底。只能收购有把握按高于收购价的转售价卖出的商品；没有销路/冷门/溢出的货、尤其是开裂或无需求的物品，哪怕玩家想卖也绝不收购。不得为了讨顾客开心而收垃圾。\n");
		sb.append("【上架与调价 items（保留原规则）】\n");
		sb.append("- 只能从下面有库存的商品列表选择上架，最多 ").append(w.maxListed()).append(" 种；stock<=0 的绝不能上架。\n");
		sb.append("- sell=新的出售单价，必须在该商品目录原价的 [").append(w.minSellFactor()).append("×, ").append(w.maxSellFactor()).append("×] 之间；buy=在售商品的回收参考价，必须在 [").append(w.minBuybackFactor()).append("×, ").append(w.maxBuybackFactor()).append("×] 之间；buy 必须低于 sell。\n");
		sb.append("- 注意：items 里的 buy 只是给在售商品标参考价，不会让店主收购任何东西；真正的收购只看 buybacks 清单。\n");
		sb.append("- 交易量 sold=玩家上周从店主买了多少；bought=店主上周从玩家收了多少；库存 stock；全局成交次数=全服商店成交热度；产出量 production 来自服务器新闻（没有该商品数据就写 0 或忽略）。\n");
		sb.append("- 畅销或产出减少 → 可适度提价；滞销、高库存或产出大增 → 可适度降价收购价来平衡。不要剧烈波动。\n");
		sb.append("- 不要编造不存在的商品；建议理由简明扼要。\n");
		sb.append("【收购清单 buybacks（新增，本周唯一的收购依据）】\n");
		sb.append("- 只有写进 buybacks 的商品本周才收购；不写=本周一件也不收，没收进清单的货玩家想卖也一律拒绝。可以只给 buybacks 而 items 为空；buybacks 为空数组 [] 表示本周不收购任何东西。宁缺毋滥，不确定就不收。\n");
		sb.append("- 收购候选来自“全部目录候选”区（含当前 0 库存 / 未上架 / 未收购的商品）。只能选目录中真实存在的；优先选有销路、能加价卖掉的；收购清单里每项必须同时给 sell(转售价) 和 buy(你的收购价)、max(本周最多收几件，1..64)。buy 不得高于 sell 的85%（要留税/利润）；卖价/收购价还受原价倍率区间限制：sell ∈ [").append(w.minSellFactor()).append("×原价, ").append(w.maxSellFactor()).append("×原价]，buy ∈ [").append(w.minBuybackFactor()).append("×原价, ").append(w.maxBuybackFactor()).append("×原价]；若 buy 被压到最低收购价以下，该项会被服务器丢弃。\n");
		sb.append("- buybacks 中每项都会自动加入上架集合（以后玩家卖给它、库存为正时就在购买页可见），并占用 max-listed 名额：items 上架与 buybacks 合计最多 ").append(w.maxListed()).append(" 种，超出的 buyback 会被跳过。\n");
		sb.append("- 不要为了凑数或讨顾客开心而收购；像开裂的铁砧这类没有需求、卖不掉的货，宁可不收。\n");
		sb.append("- 如果暂无历史成交数据，也不要因为零数据就一刀切全拒：可以选择少量常见、单价低、容易按目录价卖出的日用品小额度试收（例如总共 2~5 种、每种 max 不超过 8 件），用小库存验证需求；但只选你有销路把握的，仍绝不收冷门、开裂或明显卖不掉的货，亏损由你自己承担。\n");
		sb.append("只输出合法 JSON（示例数值仅示意格式）：{\"summary\":\"本周一句经营总结\",\"items\":[{\"item\":\"商品id\",\"listed\":true,\"sell\":1.00,\"buy\":0.50,\"reason\":\"简短理由\"}],\"buybacks\":[{\"item\":\"商品id\",\"sell\":1.05,\"buy\":0.85,\"max\":8,\"reason\":\"有销路，转卖可赚\"}]}\n");
		sb.append("【本周】").append(week).append("\n");
		sb.append("【有库存商品：id | 名称 | 库存 | 当前售价 | 当前收购价 | 本周店主卖出sold | 本周店主回收bought】\n");
		int n = 0;
		for (MerchantBook.Entry e : stocked) { if (++n > 120) break; sb.append(e.itemId).append(" | ").append(e.displayName).append(" | ").append(e.stock).append(" | ").append(e.sellPrice).append(" | ").append(e.buyPrice).append(" | 上周阿福卖出 ").append(e.soldQty).append(" | 上周阿福回收 ").append(e.boughtQty).append(" | 全局商店成交次数 ").append(book.globalTradeEvents(e.itemId)).append("\n"); }
		sb.append("【全部目录候选（共 ").append(allEntries.size()).append(" 种；有库存优先，其后为其它目录项；buybacks 可从这里选）：id|名称|目录原价|当前库存|是否上架|当前是否收购|上周AI卖出/回收|全局成交次数】\n");
		sb.append("（上架：上/下；收购：收/不收；“上周AI卖出/回收”是阿福上周卖出/回收的件数；全局成交次数=全服商店成交次数；当前收购只看 buyback 清单，不是按旧 sellable。）\n");
		Set<String> seen = new LinkedHashSet<>();
		for (MerchantBook.Entry e : stocked) { if (e == null || !seen.add(e.itemId)) continue; appendCandidate(sb, e, base); }
		for (MerchantBook.Entry e : allEntries) { if (e == null || !seen.add(e.itemId)) continue; appendCandidate(sb, e, base); }
		sb.append("【服务器新闻产出（上周/本周预览，key|标签|数量）】\n");
		sb.append(newsDigest());
		return sb.toString();
	}

	/** 全部目录候选每行保持紧凑：id|名称|原价|库存|上/下|收/不收|售/收|成交。 */
	private void appendCandidate(StringBuilder sb, MerchantBook.Entry e, Map<String, BigDecimal> base) {
		BigDecimal original = base.get(e.itemId);
		String price = original != null && original.signum() > 0 ? original.setScale(2, RoundingMode.HALF_UP).toPlainString() : e.sellPrice;
		sb.append(e.itemId).append('|').append(e.displayName).append('|').append(price).append('|').append(e.stock).append('|')
			.append(e.listed ? "上" : "下").append('|').append(e.buyback ? "收" : "不收").append('|')
			.append(e.soldQty).append('/').append(e.boughtQty).append('|').append(book.globalTradeEvents(e.itemId)).append('\n');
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
