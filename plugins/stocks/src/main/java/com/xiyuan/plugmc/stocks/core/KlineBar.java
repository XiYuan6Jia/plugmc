package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;

/** 一根日 K 线（自然日，按交易所时区）。价格是当日做市中间价/成交均价，保留 4 位小数。 */
public final class KlineBar {
	public long epochDay;
	public BigDecimal open = BigDecimal.ZERO;
	public BigDecimal high = BigDecimal.ZERO;
	public BigDecimal low = BigDecimal.ZERO;
	public BigDecimal close = BigDecimal.ZERO;
	public long volumeShares;
	public BigDecimal volumeValue = BigDecimal.ZERO;
	/** 当日该公司的经营收入（内部估值，用于展示基本面变化）。 */
	public BigDecimal revenue = BigDecimal.ZERO;

	public KlineBar() {
	}

	public KlineBar(long epochDay, BigDecimal open) {
		this.epochDay = epochDay;
		this.open = open;
		this.high = open;
		this.low = open;
		this.close = open;
	}

	public void include(BigDecimal price) {
		if (price == null || price.signum() <= 0) {
			return;
		}
		if (open == null || open.signum() == 0) {
			open = price;
		}
		if (high == null || high.signum() == 0) {
			high = price;
			low = price;
		} else {
			if (price.compareTo(high) > 0) high = price;
			if (low == null || low.signum() == 0 || price.compareTo(low) < 0) low = price;
		}
		close = price;
	}
}
