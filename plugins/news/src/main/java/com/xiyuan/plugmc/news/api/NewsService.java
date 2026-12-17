package com.xiyuan.plugmc.news.api;

import java.util.List;
import java.util.Optional;

/**
 * 服务器新闻的公开只读接口，从 Bukkit {@code ServicesManager} 获取：
 * {@code Bukkit.getServicesManager().load(NewsService.class)}。
 * 所有返回的对象都是不可变快照，调用不会修改新闻数据。
 */
public interface NewsService {
	/** 服务器当前所在的自然周（周一 00:00 至周日 24:00，服务器配置时区）。 */
	NewsWeek currentWeek();

	/** 当前周的实时预览，{@link NewsIssue#published()} 为 false。 */
	NewsIssue currentPreview();

	/** 最新一期已发布的周报；第一期尚未发布时为空。 */
	Optional<NewsIssue> latestPublished();

	/** 按 ISO 周标识（2026-W50）查询已发布的周报。 */
	Optional<NewsIssue> publishedFor(String weekKey);

	/** 最近已发布的周报，新的在前，最多 limit 条。 */
	List<NewsIssue> recentPublished(int limit);

	/** 开始采集数据的时刻（epoch 毫秒）。 */
	long trackedSince();
}
