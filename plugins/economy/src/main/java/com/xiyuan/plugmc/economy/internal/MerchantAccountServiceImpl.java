package com.xiyuan.plugmc.economy.internal;

import com.xiyuan.plugmc.economy.api.MerchantAccountService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

/***
 * AI 店主等非玩家商业账户的账本结算。账户键如 {@code shopkeeper:afu}，不是玩家 UUID，
 * 因此不会继承 player: 的起始余额，也不会凭空生成货币；所有转账都走 LedgerService.commitEntries。
 */
public final class MerchantAccountServiceImpl implements MerchantAccountService {
	private final LedgerService ledger;
	private final int decimals;
	private final BigDecimal taxRate;

	public MerchantAccountServiceImpl(LedgerService ledger, int decimals, double taxRate) {
		this.ledger = ledger;
		this.decimals = decimals;
		this.taxRate = BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, taxRate)));
	}

	private static boolean validKey(String key) {
		return key != null && !key.isBlank() && !key.startsWith("player:") && !key.startsWith("system:") && !key.startsWith("escrow:");
	}

	@Override public BigDecimal balance(String accountKey) {
		return validKey(accountKey) ? ledger.accountBalance(accountKey) : BigDecimal.ZERO.setScale(decimals);
	}

	@Override public boolean hasAccount(String accountKey) {
		return validKey(accountKey) && ledger.hasNamedAccount(accountKey);
	}

	@Override public void ensureAccount(String accountKey) {
		if (!validKey(accountKey)) throw new IllegalArgumentException("无效店主账户键");
		synchronized (this) {
			if (!ledger.hasNamedAccount(accountKey)) ledger.createNamedAccount(accountKey);
		}
	}

	@Override public Setup setup(String accountKey, BigDecimal openingBalance, String reason) {
		if (!validKey(accountKey)) throw new IllegalArgumentException("无效店主账户键");
		BigDecimal amount = openingBalance == null ? BigDecimal.ZERO.setScale(decimals) : money(openingBalance);
		if (amount.signum() < 0) throw new IllegalArgumentException("初始资金不能为负");
		synchronized (this) {
			if (ledger.hasNamedAccount(accountKey)) {
				return new Setup(false, ledger.accountBalance(accountKey), false);
			}
			ledger.createNamedAccount(accountKey);
			if (amount.signum() > 0) {
				boolean committed = ledger.commitEntries(List.of(
					new JournalRecord.Entry(LedgerService.MINT, amount.negate()),
					new JournalRecord.Entry(accountKey, amount)
				), List.of(), reason == null || reason.isBlank() ? "SHOPKEEPER_OPENING_CAPITAL" : reason, accountKey);
				if (!committed) throw new IllegalStateException("开户资金账本提交失败");
			}
			return new Setup(true, ledger.accountBalance(accountKey), amount.signum() > 0);
		}
	}

	@Override public TransferResult refundPlayer(String accountKey, UUID playerId, BigDecimal goodsTotal, BigDecimal tax, String reason, String ref) {
		if (!validKey(accountKey) || playerId == null) return TransferResult.fail(Code.INVALID_ACCOUNT, "账户无效");
		try {
			BigDecimal goods = money(goodsTotal);
			BigDecimal taxAmount = tax == null ? BigDecimal.ZERO.setScale(decimals) : money(tax);
			if (goods.signum() < 0 || taxAmount.signum() < 0) return TransferResult.fail(Code.INVALID_AMOUNT, "金额无效");
			BigDecimal total = goods.add(taxAmount);
			if (total.signum() == 0) return TransferResult.ok(total, taxAmount);
			synchronized (this) {
				if (!ledger.hasNamedAccount(accountKey)) return TransferResult.fail(Code.ACCOUNT_MISSING, "店主账户未开户");
				if (ledger.accountBalance(accountKey).compareTo(goods) < 0) return TransferResult.fail(Code.INSUFFICIENT_FUNDS, "店主现金不足");
				if (ledger.accountBalance(LedgerService.TAX).compareTo(taxAmount) < 0) return TransferResult.fail(Code.INSUFFICIENT_FUNDS, "税款账户余额不足");
				java.util.List<JournalRecord.Entry> entries = new java.util.ArrayList<>();
				entries.add(new JournalRecord.Entry(LedgerService.playerKey(playerId), total));
				if (goods.signum() > 0) entries.add(new JournalRecord.Entry(accountKey, goods.negate()));
				if (taxAmount.signum() > 0) entries.add(new JournalRecord.Entry(LedgerService.TAX, taxAmount.negate()));
				boolean ok = ledger.commitEntries(entries, List.of(), reason == null ? "SHOPKEEPER_REFUND" : reason, ref);
				return ok ? TransferResult.ok(total, taxAmount) : TransferResult.fail(Code.FAILED, "账本提交失败");
			}
		} catch (RuntimeException exception) { return TransferResult.fail(Code.INVALID_AMOUNT, "金额无效"); }
	}

	@Override public boolean adminFund(String accountKey, BigDecimal amount, String reason) {
		if (!validKey(accountKey) || amount == null) return false;
		try {
			BigDecimal value = money(amount);
			if (value.signum() <= 0) return false;
			synchronized (this) {
				if (!ledger.hasNamedAccount(accountKey)) ledger.createNamedAccount(accountKey);
				return ledger.commitEntries(List.of(
					new JournalRecord.Entry(LedgerService.MINT, value.negate()),
					new JournalRecord.Entry(accountKey, value)
				), List.of(), reason == null || reason.isBlank() ? "SHOPKEEPER_ADMIN_FUND" : reason, accountKey);
			}
		} catch (RuntimeException ignored) { return false; }
	}

	private BigDecimal money(BigDecimal amount) {
		if (amount == null || amount.scale() > decimals) throw new IllegalArgumentException("金额精度过高");
		return amount.setScale(decimals, RoundingMode.UNNECESSARY);
	}

	@Override public TransferResult playerPays(String accountKey, UUID playerId, BigDecimal goodsTotal, BigDecimal tax, String reason, String ref) {
		if (!validKey(accountKey) || playerId == null) return TransferResult.fail(Code.INVALID_ACCOUNT, "账户无效");
		try {
			BigDecimal goods = money(goodsTotal);
			BigDecimal taxAmount = tax == null ? BigDecimal.ZERO.setScale(decimals) : money(tax);
			if (goods.signum() <= 0 || taxAmount.signum() < 0) return TransferResult.fail(Code.INVALID_AMOUNT, "金额无效");
			BigDecimal total = goods.add(taxAmount);
			synchronized (this) {
				if (!ledger.hasNamedAccount(accountKey)) return TransferResult.fail(Code.ACCOUNT_MISSING, "店主账户未开户");
				if (ledger.isFrozen(playerId)) return TransferResult.fail(Code.FROZEN, "你的账户支出已被冻结");
				if (ledger.balance(playerId).compareTo(total) < 0) return TransferResult.fail(Code.INSUFFICIENT_FUNDS, "余额不足");
				ledger.createAccount(playerId);
				boolean ok = ledger.commitEntries(List.of(
					new JournalRecord.Entry(LedgerService.playerKey(playerId), total.negate()),
					new JournalRecord.Entry(accountKey, goods),
					new JournalRecord.Entry(LedgerService.TAX, taxAmount)
				), List.of(), reason == null ? "SHOPKEEPER_BUY" : reason, ref);
				return ok ? TransferResult.ok(total, taxAmount) : TransferResult.fail(Code.FAILED, "账本提交失败");
			}
		} catch (RuntimeException exception) { return TransferResult.fail(Code.INVALID_AMOUNT, "金额无效"); }
	}

	@Override public TransferResult shopPays(String accountKey, UUID playerId, BigDecimal grossTotal, BigDecimal tax, String reason, String ref) {
		if (!validKey(accountKey) || playerId == null) return TransferResult.fail(Code.INVALID_ACCOUNT, "账户无效");
		try {
			BigDecimal gross = money(grossTotal);
			BigDecimal taxAmount = tax == null ? BigDecimal.ZERO.setScale(decimals) : money(tax);
			if (gross.signum() <= 0 || taxAmount.signum() < 0 || taxAmount.compareTo(gross) > 0) return TransferResult.fail(Code.INVALID_AMOUNT, "金额无效");
			synchronized (this) {
				if (!ledger.hasNamedAccount(accountKey)) return TransferResult.fail(Code.ACCOUNT_MISSING, "店主账户未开户");
				if (ledger.accountBalance(accountKey).compareTo(gross) < 0) return TransferResult.fail(Code.INSUFFICIENT_FUNDS, "店主现金不足");
				ledger.createAccount(playerId);
				boolean ok = ledger.commitEntries(List.of(
					new JournalRecord.Entry(accountKey, gross.negate()),
					new JournalRecord.Entry(LedgerService.playerKey(playerId), gross.subtract(taxAmount)),
					new JournalRecord.Entry(LedgerService.TAX, taxAmount)
				), List.of(), reason == null ? "SHOPKEEPER_SELL" : reason, ref);
				return ok ? TransferResult.ok(gross, taxAmount) : TransferResult.fail(Code.FAILED, "账本提交失败");
			}
		} catch (RuntimeException exception) { return TransferResult.fail(Code.INVALID_AMOUNT, "金额无效"); }
	}
}
