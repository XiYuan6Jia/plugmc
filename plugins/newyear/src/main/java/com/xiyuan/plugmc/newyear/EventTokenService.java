package com.xiyuan.plugmc.newyear;

import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** 在服务器主线程调用。reference 为调用方稳定的业务单号，重复单号不重复发放或扣除。 */
public interface EventTokenService {
	enum Action { REWARD, ISSUE, DEBIT, REFUND, PURCHASE, RESET, SAMPLE, VISIT, TOUR, FIRST_THROW, FIRST_USE, EXPERIENCE, KEEPSAKE, ANGLING, RELEASE, ROD }
	record Entry(long number, long time, UUID player, String name, Action action, String source,
	             String shop, int amount, int balance, String reference) {}
	record Result(boolean success, String message, Entry entry) {
		static Result fail(String message) { return new Result(false, message, null); }
	}

	EventCurrency currency();
	int balance(Player player);
	List<Entry> history(UUID player);
	Result reward(Player player, String source, String reference);
	Result grant(Player player, int amount, String source, String reference);
	Result debit(Player player, int amount, String source, String reference);
	Result refund(Player player, long debitNumber);
}
