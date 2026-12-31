package com.xiyuan.plugmc.arcade;

import java.util.EnumMap;

/** One shared core per round. No connection to persistent player balances. */
final class PumpkinCore {
	enum Upgrade {
		YIELD("铸币量", 45), SPEED("铸币提速", 60), HASTE("全塔攻速", 110), LIFE("核心扩容", 90);
		final String title;
		final int price;
		Upgrade(String title, int price) { this.title = title; this.price = price; }
		String effect(int level) {
			return switch (this) {
				case YIELD -> "每次 " + amount(level) + " 金币";
				case SPEED -> "每 " + seconds(level) + " 秒一次";
				case HASTE -> "攻速 +" + level * 20 + "%";
				case LIFE -> "额外生命 +" + level * HEALTH;
			};
		}
	}
	static final int LIMIT = 3, HEALTH = 200;
	private static final int[] INTERVAL = {10, 8, 6, 5};
	private final EnumMap<Upgrade, Integer> levels = new EnumMap<>(Upgrade.class);
	private int lastPayment;
	private static int amount(int level) { return 2 + 2 * level; }
	private static int seconds(int level) { return INTERVAL[level]; }
	int level(Upgrade key) { return levels.getOrDefault(key, 0); }
	int amount() { return amount(level(Upgrade.YIELD)); }
	int seconds() { return seconds(level(Upgrade.SPEED)); }
	int pay(int tick) {
		if (tick - lastPayment < seconds() * 20) return 0;
		lastPayment = tick;
		return amount();
	}
	double interval(int ticks) { return ticks * 100.0 / (100 + 20 * level(Upgrade.HASTE)); }
	boolean upgrade(Upgrade key, int expected, java.util.function.IntPredicate buy) {
		if (level(key) != expected || expected >= LIMIT || !buy.test(key.price * (expected + 1))) return false;
		levels.put(key, expected + 1);
		return true;
	}
}
