package com.xiyuan.plugmc.stocks;

import com.xiyuan.plugmc.economy.api.MerchantAccountService;
import com.xiyuan.plugmc.stocks.core.MarketEngine;

import java.math.BigDecimal;
import java.util.UUID;

/** 把 MarketEngine.Clearing 适配到 economy 的 MerchantAccountService（真实复式账本）。 */
final class EconomyClearing implements MarketEngine.Clearing {
	private final MerchantAccountService merchant;

	EconomyClearing(MerchantAccountService merchant) {
		this.merchant = merchant;
	}

	@Override
	public SetupResult setup(String accountKey, BigDecimal openingBalance, String reason) {
		try {
			MerchantAccountService.Setup setup = merchant.setup(accountKey, openingBalance, reason);
			return new SetupResult(true, setup.created(), setup.granted(), setup.balance(), "");
		} catch (RuntimeException exception) {
			return new SetupResult(false, false, false, BigDecimal.ZERO, exception.getMessage());
		}
	}

	@Override
	public boolean hasAccount(String accountKey) {
		return merchant.hasAccount(accountKey);
	}

	@Override
	public void ensureAccount(String accountKey) {
		merchant.ensureAccount(accountKey);
	}

	@Override
	public BigDecimal balance(String accountKey) {
		return merchant.balance(accountKey);
	}

	@Override
	public boolean fund(String accountKey, BigDecimal amount, String reason) {
		return merchant.adminFund(accountKey, amount, reason);
	}

	@Override
	public PayResult playerPays(String accountKey, UUID playerId, BigDecimal goods, BigDecimal tax, String reason, String ref) {
		MerchantAccountService.TransferResult result = merchant.playerPays(accountKey, playerId, goods, tax, reason, ref);
		return new PayResult(result.success(), result.code() == null ? "" : result.code().name(), result.message());
	}

	@Override
	public PayResult accountPays(String accountKey, UUID playerId, BigDecimal gross, BigDecimal tax, String reason, String ref) {
		MerchantAccountService.TransferResult result = merchant.shopPays(accountKey, playerId, gross, tax, reason, ref);
		return new PayResult(result.success(), result.code() == null ? "" : result.code().name(), result.message());
	}
}
