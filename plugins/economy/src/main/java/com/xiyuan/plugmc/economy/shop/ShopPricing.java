package com.xiyuan.plugmc.economy.shop;

import com.xiyuan.plugmc.economy.internal.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 系统商店购买的纯金额计算：单价校验、货款/税/总额报价、钱包与建材银行拆分、部分退款。
 * 不依赖 Bukkit，便于 JUnit 直接覆盖。
 */
public final class ShopPricing {
	public static final int MAX_TRANSACTION_AMOUNT = 2304;

	private ShopPricing() {
	}

	/** 一笔金额的组成：货款、交易税、应付总额。所有字段都按货币精度缩放。 */
	public record Quote(BigDecimal goodsTotal, BigDecimal tax, BigDecimal charge) {
	}

	/** 钱包实际承担的部分；建材银行抵扣后钱包的货款/税按原比例拆分。 */
	public record WalletSplit(BigDecimal walletGoods, BigDecimal walletTax) {
	}

	/** 部分交付时的退款拆分：总退款、退回建材银行额度、退回钱包。 */
	public record PartialRefund(BigDecimal totalRefund, BigDecimal bankRefund, BigDecimal moneyRefund) {
	}

	public static boolean isValidQuantity(int quantity) {
		return quantity >= 1 && quantity <= MAX_TRANSACTION_AMOUNT;
	}

	/**
	 * 校验并缩放商定单价：必须非空、大于 0、小数位不超过货币精度。
	 * 不符合时抛出 {@link IllegalArgumentException}。
	 */
	public static BigDecimal normalizeUnitPrice(BigDecimal unitPrice, int decimalPlaces) {
		BigDecimal normalized = Money.scale(unitPrice, decimalPlaces);
		if (normalized.signum() <= 0) {
			throw new IllegalArgumentException("议价单价必须大于 0");
		}
		return normalized;
	}

	/**
	 * 按商定单价和数量报价：货款 = 单价 × 数量，税 = {@link ShopConfig#tax} 的向上取整结果，
	 * 应付 = 货款 + 税。数量无效、价格无效或金额超出 long 最小单位可表示范围时抛出
	 * {@link IllegalArgumentException}。
	 */
	public static Quote quote(BigDecimal unitPrice, int quantity, ShopConfig settings, int decimalPlaces) {
		if (settings == null) {
			throw new IllegalArgumentException("商店配置缺失");
		}
		if (!isValidQuantity(quantity)) {
			throw new IllegalArgumentException("购买数量必须在 1 到 " + MAX_TRANSACTION_AMOUNT + " 之间");
		}
		BigDecimal normalized = normalizeUnitPrice(unitPrice, decimalPlaces);
		BigDecimal goodsTotal = Money.scale(
			normalized.multiply(BigDecimal.valueOf(quantity)),
			decimalPlaces
		);
		requireFitsUnits(goodsTotal, decimalPlaces);
		BigDecimal tax = settings.tax(goodsTotal, decimalPlaces);
		BigDecimal charge = goodsTotal.add(tax);
		requireFitsUnits(charge, decimalPlaces);
		return new Quote(goodsTotal, tax, charge);
	}

	/**
	 * 把应付总额拆成钱包的货款与税：与原有商店一致，按钱包实际应付占总额的比例向下取整货款，
	 * 余额归税，保证两者之和恰为钱包应付。
	 */
	public static WalletSplit splitWallet(
		BigDecimal charge,
		BigDecimal goodsTotal,
		BigDecimal moneyDue,
		int decimalPlaces
	) {
		BigDecimal zero = Money.zero(decimalPlaces);
		if (charge.signum() <= 0 || moneyDue.signum() <= 0) {
			return new WalletSplit(zero, zero);
		}
		BigDecimal walletGoods = moneyDue.multiply(goodsTotal)
			.divide(charge, decimalPlaces, RoundingMode.DOWN);
		return new WalletSplit(walletGoods, moneyDue.subtract(walletGoods));
	}

	/**
	 * 部分交付时的退款：总退款 = 原应付 - 实际交付应付；先退建材银行最多原抵扣额，其余退钱包。
	 */
	public static PartialRefund partialRefund(
		BigDecimal charge,
		Quote delivered,
		BigDecimal bankPaid
	) {
		BigDecimal refundTotal = charge.subtract(delivered.charge());
		BigDecimal bankRefund = bankPaid.min(refundTotal);
		BigDecimal moneyRefund = refundTotal.subtract(bankRefund);
		return new PartialRefund(refundTotal, bankRefund, moneyRefund);
	}

	private static void requireFitsUnits(BigDecimal amount, int decimalPlaces) {
		if (amount.movePointRight(decimalPlaces).compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {
			throw new IllegalArgumentException("金额过大");
		}
	}
}
