package com.xiyuan.plugmc.news.api;

import java.time.LocalDate;
import java.util.List;

/**
 * 财经新闻的数据源端口：由提供真实行情/经营数据的插件（当前是 {@code stocks} 虚拟公司交易所）
 * 实现并注册到 Bukkit {@code ServicesManager}，{@code news} 只读调用，不反向依赖具体插件。
 *
 * <p>调用发生在服务器主线程；实现方必须只读、不修改任何行情或账本状态。</p>
 */
public interface FinanceNewsSource {
	/**
	 * 生成一段日期范围内的财经新闻。日期按服务器日 K 线的自然日（Asia/Shanghai）解释，起止均包含。
	 * 返回不可变列表，按展示顺序排列（通常市场综述在前、公司新闻随后、分红公告在后）。
	 *
	 * @param fromDate 起始自然日（含）
	 * @param toDate   结束自然日（含）
	 * @return 财经新闻条目；没有数据时返回空列表而不是 null
	 */
	List<FinanceItem> financeNews(LocalDate fromDate, LocalDate toDate);
}
