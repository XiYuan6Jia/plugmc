package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;

/** 经营快报的一条：哪个公司、因为什么真实活动、收入多少。 */
public final class FeedEntry {
	public long ts;
	public String code = "";
	/** 展示文案，例如「收获 小麦 ×12」。 */
	public String text = "";
	/** 计入公司的经营收入（内部估值）。 */
	public BigDecimal amount = BigDecimal.ZERO;

	public FeedEntry() {
	}

	public FeedEntry(long ts, String code, String text, BigDecimal amount) {
		this.ts = ts;
		this.code = code;
		this.text = text;
		this.amount = amount;
	}
}
