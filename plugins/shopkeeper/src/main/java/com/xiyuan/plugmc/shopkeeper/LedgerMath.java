package com.xiyuan.plugmc.shopkeeper;

/** 可纯 JVM 单元测试的金钱计算（分/厘整数化为 long 后计算）。 */
final class LedgerMath {
	private LedgerMath() {
	}

	/** 把金额按给定小数位转为最小货币单位，要求无精度损失、非负、范围安全。 */
	static long units(java.math.BigDecimal amount, int decimals) {
		if (amount == null || amount.signum() < 0 || decimals < 0 || decimals > 6) {
			throw new IllegalArgumentException("金额无效");
		}
		return amount.movePointRight(decimals).longValueExact();
	}

	static java.math.BigDecimal money(long units, int decimals) {
		return java.math.BigDecimal.valueOf(units).movePointLeft(decimals);
	}

	/** 向上取整的百分比税，与 economy 的 ShopConfig.tax 规则一致。 */
	static long taxUnits(long goodsUnits, double taxRate) {
		if (goodsUnits <= 0) return 0;
		double raw = goodsUnits * Math.max(0.0, Math.min(1.0, taxRate));
		return (long) Math.ceil(raw - 1e-9);
	}

	/** 玩家从店主库存买：goods 是货款，tax 另计，total=goods+tax。 */
	static Settlement quoteBuy(long unitUnits, int quantity, double taxRate) {
		if (unitUnits <= 0 || quantity <= 0) throw new IllegalArgumentException("价格/数量无效");
		long goods = Math.multiplyExact(unitUnits, (long) quantity);
		long tax = taxUnits(goods, taxRate);
		return new Settlement(goods, tax, Math.addExact(goods, tax));
	}

	/** 店主从玩家回收：默认价出价，卖出方缴税（从货款中扣）。 */
	static Settlement quoteSell(long unitUnits, int quantity, double taxRate) {
		if (unitUnits <= 0 || quantity <= 0) throw new IllegalArgumentException("价格/数量无效");
		long gross = Math.multiplyExact(unitUnits, (long) quantity);
		long tax = taxUnits(gross, taxRate);
		return new Settlement(gross, tax, gross - tax);
	}

	/** 对回收报价让价：在默认回收价上让 0~maxDiscount 比例，向下取整到分。 */
	static java.math.BigDecimal sellFloor(java.math.BigDecimal defaultSellPrice, double maxDiscount, int decimals) {
		if (defaultSellPrice == null || defaultSellPrice.signum() <= 0) return java.math.BigDecimal.ZERO;
		java.math.BigDecimal floor = defaultSellPrice.multiply(java.math.BigDecimal.ONE.subtract(java.math.BigDecimal.valueOf(maxDiscount)));
		return floor.setScale(decimals, java.math.RoundingMode.FLOOR).max(java.math.BigDecimal.ZERO);
	}

	/** 对出售价让价：在默认零售价上让 0~maxDiscount 比例，向上保留到分（不越底）。 */
	static java.math.BigDecimal buyFloor(java.math.BigDecimal defaultBuyPrice, double maxDiscount, int decimals) {
		if (defaultBuyPrice == null || defaultBuyPrice.signum() <= 0) return java.math.BigDecimal.ZERO;
		java.math.BigDecimal floor = defaultBuyPrice.multiply(java.math.BigDecimal.ONE.subtract(java.math.BigDecimal.valueOf(maxDiscount)));
		return floor.setScale(decimals, java.math.RoundingMode.HALF_UP).max(java.math.BigDecimal.ZERO);
	}

	record Settlement(long goods, long tax, long total) {
	}
}
