package com.xiyuan.plugmc.economy.api;

import java.math.BigDecimal;

/**
 * 非玩家商业账户（如 AI 店主）的受限结算 API。
 * 只能从其自有账户出款或向其入款；所有金额变更都是账本上的原子转账，不会凭空增发。
 * 调用方（店主插件）负责库存实物、限购与价格校验；本 API 只负责资金与账本。
 */
public interface MerchantAccountService {
	/** 管理员首次为店主开户并发放初始资金；balance 必须与账本一致。 */
	Setup setup(String accountKey, BigDecimal openingBalance, String reason);

	/** 只读真实账本余额，不存在时返回 zero。 */
	BigDecimal balance(String accountKey);

	boolean hasAccount(String accountKey);

	/** 保证账户存在但不发钱、不篡改已有余额。 */
	void ensureAccount(String accountKey);

	/** 玩家向店主账户支付货款（货款进店主账户），交易税进 TAX；从玩家钱包扣货款+税。 */
	TransferResult playerPays(String accountKey, java.util.UUID playerId, BigDecimal goodsTotal, BigDecimal tax, String reason, String ref);

	/** 店主向玩家支付货款并扣税：店主出货款 total，玩家收到 total-tax，税进 TAX。 */
	TransferResult shopPays(String accountKey, java.util.UUID playerId, BigDecimal grossTotal, BigDecimal tax, String reason, String ref);

	/** 原路退回一笔购买款：店主退回货款、TAX 退回税款，玩家收到全款（用于发货失败的补偿）。 */
	TransferResult refundPlayer(String accountKey, java.util.UUID playerId, BigDecimal goodsTotal, BigDecimal tax, String reason, String ref);

	/** 管理员对账补差（仅允许从 MINT 注入到店主账户，记录原因）；正常交易不使用。 */
	boolean adminFund(String accountKey, BigDecimal amount, String reason);

	record Setup(boolean created, BigDecimal balance, boolean granted) {}

	enum Code { SUCCESS, INVALID_ACCOUNT, INVALID_PLAYER, INVALID_AMOUNT, INSUFFICIENT_FUNDS, FROZEN, ACCOUNT_MISSING, FAILED }

	record TransferResult(boolean success, Code code, BigDecimal amount, BigDecimal tax, String message) {
		public static TransferResult fail(Code code, String message) {
			return new TransferResult(false, code, BigDecimal.ZERO, BigDecimal.ZERO, message);
		}
		public static TransferResult ok(BigDecimal amount, BigDecimal tax) {
			return new TransferResult(true, Code.SUCCESS, amount, tax, "");
		}
	}
}
