package com.xiyuan.plugmc.economy.shop;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopPricingTest {
	private static final ShopConfig CONFIG = new ShopConfig(true, 256, 128, false, 0.03);

	@Test
	void quoteMultipliesUnitPriceAndRoundsTaxUp() {
		ShopPricing.Quote quote = ShopPricing.quote(new BigDecimal("7.50"), 3, CONFIG, 2);
		assertEquals(new BigDecimal("22.50"), quote.goodsTotal());
		assertEquals(new BigDecimal("0.68"), quote.tax());
		assertEquals(new BigDecimal("23.18"), quote.charge());
		assertEquals(quote.charge(), quote.goodsTotal().add(quote.tax()));
	}

	@Test
	void zeroTaxRateStillProducesScaledAmounts() {
		ShopConfig taxFree = new ShopConfig(true, 256, 128, false, 0.0);
		ShopPricing.Quote quote = ShopPricing.quote(new BigDecimal("2"), 4, taxFree, 0);
		assertEquals(new BigDecimal("8"), quote.goodsTotal());
		assertEquals(new BigDecimal("0"), quote.tax());
		assertEquals(new BigDecimal("8"), quote.charge());
	}

	@Test
	void quoteRejectsOutOfRangeQuantities() {
		assertTrue(ShopPricing.isValidQuantity(1));
		assertTrue(ShopPricing.isValidQuantity(ShopPricing.MAX_TRANSACTION_AMOUNT));
		assertFalse(ShopPricing.isValidQuantity(0));
		assertFalse(ShopPricing.isValidQuantity(-1));
		assertFalse(ShopPricing.isValidQuantity(ShopPricing.MAX_TRANSACTION_AMOUNT + 1));
		for (int quantity : new int[] {0, -3, 2305}) {
			assertThrows(IllegalArgumentException.class,
				() -> ShopPricing.quote(new BigDecimal("1.00"), quantity, CONFIG, 2));
		}
	}

	@Test
	void unitPriceMustBePositiveAndRespectCurrencyScale() {
		assertEquals(new BigDecimal("2.50"), ShopPricing.normalizeUnitPrice(new BigDecimal("2.5"), 2));
		assertThrows(IllegalArgumentException.class, () -> ShopPricing.normalizeUnitPrice(null, 2));
		assertThrows(IllegalArgumentException.class,
			() -> ShopPricing.normalizeUnitPrice(BigDecimal.ZERO, 2));
		assertThrows(IllegalArgumentException.class,
			() -> ShopPricing.normalizeUnitPrice(new BigDecimal("-0.01"), 2));
		assertThrows(IllegalArgumentException.class,
			() -> ShopPricing.normalizeUnitPrice(new BigDecimal("1.234"), 2));
		assertThrows(IllegalArgumentException.class,
			() -> ShopPricing.quote(new BigDecimal("1.234"), 1, CONFIG, 2));
	}

	@Test
	void quoteRejectsAmountsBeyondSafeUnits() {
		assertThrows(IllegalArgumentException.class,
			() -> ShopPricing.quote(new BigDecimal("1E15"), 2304, CONFIG, 2));
	}

	@Test
	void walletSplitPreservesChargeAndGoodsRatio() {
		BigDecimal charge = new BigDecimal("23.18");
		BigDecimal goods = new BigDecimal("22.50");
		ShopPricing.WalletSplit full = ShopPricing.splitWallet(charge, goods, charge, 2);
		assertEquals(new BigDecimal("22.50"), full.walletGoods());
		assertEquals(new BigDecimal("0.68"), full.walletTax());

		ShopPricing.WalletSplit mixed = ShopPricing.splitWallet(charge, goods, new BigDecimal("10.00"), 2);
		assertEquals(new BigDecimal("9.70"), mixed.walletGoods());
		assertEquals(new BigDecimal("0.30"), mixed.walletTax());
		assertEquals(new BigDecimal("10.00"), mixed.walletGoods().add(mixed.walletTax()));
		assertTrue(mixed.walletGoods().compareTo(new BigDecimal("10.00")) <= 0);

		ShopPricing.WalletSplit bankOnly = ShopPricing.splitWallet(charge, goods, BigDecimal.ZERO, 2);
		assertEquals(new BigDecimal("0.00"), bankOnly.walletGoods());
		assertEquals(new BigDecimal("0.00"), bankOnly.walletTax());
	}

	@Test
	void partialRefundRefillsBankFirstThenWallet() {
		ShopPricing.Quote delivered = ShopPricing.quote(new BigDecimal("7.50"), 2, CONFIG, 2);
		assertEquals(new BigDecimal("15.00"), delivered.goodsTotal());
		assertEquals(new BigDecimal("0.45"), delivered.tax());
		ShopPricing.PartialRefund refund = ShopPricing.partialRefund(
			new BigDecimal("23.18"), delivered, new BigDecimal("5.00"));
		assertEquals(new BigDecimal("7.73"), refund.totalRefund());
		assertEquals(new BigDecimal("5.00"), refund.bankRefund());
		assertEquals(new BigDecimal("2.73"), refund.moneyRefund());
		assertEquals(
			new BigDecimal("23.18"),
			delivered.charge().add(refund.totalRefund()));

		ShopPricing.PartialRefund bankHeavy = ShopPricing.partialRefund(
			new BigDecimal("23.18"), delivered, new BigDecimal("10.00"));
		assertEquals(new BigDecimal("7.73"), bankHeavy.bankRefund());
		assertEquals(new BigDecimal("0.00"), bankHeavy.moneyRefund());

		ShopPricing.Quote none = new ShopPricing.Quote(
			new BigDecimal("0.00"), new BigDecimal("0.00"), new BigDecimal("0.00"));
		ShopPricing.PartialRefund all = ShopPricing.partialRefund(
			new BigDecimal("23.18"), none, new BigDecimal("5.00"));
		assertEquals(new BigDecimal("23.18"), all.totalRefund());
		assertEquals(new BigDecimal("5.00"), all.bankRefund());
		assertEquals(new BigDecimal("18.18"), all.moneyRefund());
	}

	@Test
	void quoteIsScaledToCurrencyPrecision() {
		ShopPricing.Quote quote = ShopPricing.quote(new BigDecimal("0.33"), 3, CONFIG, 2);
		assertEquals(new BigDecimal("0.99"), quote.goodsTotal());
		assertEquals(new BigDecimal("0.03"), quote.tax());
		assertEquals(2, quote.charge().scale());
		assertTrue(List.of(quote.goodsTotal(), quote.tax()).stream().allMatch(v -> v.signum() >= 0));
	}
}
