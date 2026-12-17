package com.xiyuan.plugmc.economy.internal;

import com.xiyuan.plugmc.economy.api.MerchantAccountService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MerchantAccountServiceTest {
	private static final EconomyConfig CONFIG = new EconomyConfig("金币", "$", 2, new BigDecimal("100.00"), 300, 14, 0.03);
	private static final String ACCOUNT = "shopkeeper:afu";

	private record Fixture(FakeStore store, LedgerService ledger, MerchantAccountServiceImpl merchant) {}

	private static Fixture fixture() {
		FakeStore store = new FakeStore();
		LedgerService ledger = new LedgerService(store, CONFIG);
		return new Fixture(store, ledger, new MerchantAccountServiceImpl(ledger, 2, 0.03));
	}

	@Test void openingCapitalIsARealLedgerTransferAndIdempotent() {
		Fixture f = fixture();
		MerchantAccountService.Setup first = f.merchant().setup(ACCOUNT, new BigDecimal("500.00"), "TEST_OPEN");
		assertTrue(first.created()); assertTrue(first.granted());
		assertEquals(new BigDecimal("500.00"), f.merchant().balance(ACCOUNT));
		assertEquals(new BigDecimal("-500.00"), f.store().balance(LedgerService.MINT));
		assertEquals(0, f.ledger().total().signum());
		MerchantAccountService.Setup second = f.merchant().setup(ACCOUNT, new BigDecimal("999.00"), "TEST_OPEN");
		assertFalse(second.created()); assertFalse(second.granted());
		assertEquals(new BigDecimal("500.00"), f.merchant().balance(ACCOUNT));
		assertEquals(0, f.ledger().total().signum());
	}

	@Test void playerPaysMovesGoodsAndTaxToMerchantAndTaxAccounts() {
		Fixture f = fixture(); f.merchant().setup(ACCOUNT, new BigDecimal("500.00"), "TEST_OPEN");
		UUID buyer = UUID.randomUUID(); f.ledger().createAccount(buyer);
		MerchantAccountService.TransferResult result = f.merchant().playerPays(ACCOUNT, buyer, new BigDecimal("20.00"), new BigDecimal("0.60"), "SHOPKEEPER_BUY", "torch");
		assertTrue(result.success());
		assertEquals(new BigDecimal("79.40"), f.ledger().balance(buyer));
		assertEquals(new BigDecimal("520.00"), f.merchant().balance(ACCOUNT));
		assertEquals(new BigDecimal("0.60"), f.store().balance(LedgerService.TAX));
		assertEquals(0, f.ledger().total().signum());
	}

	@Test void playerPaysRejectsInsufficientFundsWithoutChangingBalances() {
		Fixture f = fixture(); f.merchant().setup(ACCOUNT, new BigDecimal("500.00"), "TEST_OPEN");
		UUID buyer = UUID.randomUUID(); f.ledger().createAccount(buyer);
		MerchantAccountService.TransferResult result = f.merchant().playerPays(ACCOUNT, buyer, new BigDecimal("120.00"), new BigDecimal("3.60"), "SHOPKEEPER_BUY", "diamond");
		assertFalse(result.success()); assertEquals(MerchantAccountService.Code.INSUFFICIENT_FUNDS, result.code());
		assertEquals(new BigDecimal("100.00"), f.ledger().balance(buyer));
		assertEquals(new BigDecimal("500.00"), f.merchant().balance(ACCOUNT));
		assertEquals(0, f.ledger().total().signum());
	}

	@Test void shopPaysFailsWithoutShopCashAndSucceedsWhenFunded() {
		Fixture f = fixture(); f.merchant().setup(ACCOUNT, new BigDecimal("5.00"), "TEST_OPEN");
		UUID seller = UUID.randomUUID(); f.ledger().createAccount(seller);
		MerchantAccountService.TransferResult tooMuch = f.merchant().shopPays(ACCOUNT, seller, new BigDecimal("10.00"), new BigDecimal("0.30"), "SHOPKEEPER_SELL", "coal");
		assertFalse(tooMuch.success()); assertEquals(MerchantAccountService.Code.INSUFFICIENT_FUNDS, tooMuch.code());
		assertEquals(new BigDecimal("100.00"), f.ledger().balance(seller));
		assertTrue(f.merchant().adminFund(ACCOUNT, new BigDecimal("20.00"), "TEST_FUND"));
		MerchantAccountService.TransferResult ok = f.merchant().shopPays(ACCOUNT, seller, new BigDecimal("10.00"), new BigDecimal("0.30"), "SHOPKEEPER_SELL", "coal");
		assertTrue(ok.success());
		assertEquals(new BigDecimal("109.70"), f.ledger().balance(seller));
		assertEquals(new BigDecimal("15.00"), f.merchant().balance(ACCOUNT));
		assertEquals(new BigDecimal("0.30"), f.store().balance(LedgerService.TAX));
		assertEquals(0, f.ledger().total().signum());
	}

	@Test void merchantCannotUsePlayerSystemOrEscrowKeys() {
		Fixture f = fixture();
		assertThrows(IllegalArgumentException.class, () -> f.merchant().setup("player:" + UUID.randomUUID(), new BigDecimal("1.00"), "BAD"));
		assertThrows(IllegalArgumentException.class, () -> f.merchant().setup("system:MINT", new BigDecimal("1.00"), "BAD"));
		assertEquals(0, f.ledger().total().signum());
	}

	private static final class FakeStore implements LedgerStore {
		private final Map<String, BigDecimal> accounts = new HashMap<>();
		private long seq;
		@Override public boolean hasAccount(String account) { return accounts.containsKey(account); }
		@Override public BigDecimal balance(String account) { return accounts.get(account); }
		@Override public void createAccount(String account) { accounts.putIfAbsent(account, new BigDecimal("0.00")); }
		@Override public long nextSeq() { return ++seq; }
		@Override public void commit(JournalRecord record) { for (JournalRecord.Entry e : record.entries()) accounts.merge(e.account(), e.delta(), BigDecimal::add); }
		@Override public Map<String, BigDecimal> balances() { return Map.copyOf(accounts); }
	}
}
