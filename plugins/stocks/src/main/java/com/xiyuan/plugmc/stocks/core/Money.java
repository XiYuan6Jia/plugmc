package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 金额/价格精度工具：所有对外可入账的金额都缩放到经济系统的小数位（默认 2）。 */
public final class Money {
	private Money() {
	}

	public static BigDecimal zero(int decimals) {
		return BigDecimal.ZERO.setScale(decimals, RoundingMode.UNNECESSARY);
	}

	public static BigDecimal scale(BigDecimal value, int decimals) {
		if (value == null) {
			return zero(decimals);
		}
		return value.setScale(decimals, RoundingMode.HALF_UP);
	}

	public static BigDecimal ceil(BigDecimal value, int decimals) {
		return value.setScale(decimals, RoundingMode.CEILING);
	}

	public static BigDecimal floor(BigDecimal value, int decimals) {
		return value.setScale(decimals, RoundingMode.FLOOR);
	}

	public static String plain(BigDecimal value, int decimals) {
		return scale(value, decimals).toPlainString();
	}

	public static String fixed2(BigDecimal value) {
		if (value == null) {
			return "0.00";
		}
		return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
	}
}
