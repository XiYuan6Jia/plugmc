package com.xiyuan.plugmc.cloudmachine.core;

import java.math.BigInteger;

/** 精确的有理数每小时速率（分子/分母），用于避免浮点和向上取整造成凭空增产。 */
public final class Rate {
	public final long numerator;
	public final long denominator;

	public Rate(long numerator, long denominator) {
		if (denominator <= 0) throw new IllegalArgumentException("分母必须为正");
		if (numerator < 0) throw new IllegalArgumentException("速率不能为负");
		long g = BigInteger.valueOf(numerator).gcd(BigInteger.valueOf(denominator)).longValue();
		this.numerator = numerator / g;
		this.denominator = denominator / g;
	}

	public static Rate of(long perHour) { return new Rate(perHour, 1); }
	public static Rate perHours(long amount, long hours) { return new Rate(amount, hours); }

	/**
	 * 解析非负有理数速率：整数（如 {@code "5"}）或 分子/分母（如 {@code "10/3"}）。
	 * 忽略首尾空白以及斜杠两侧的空白，结果按最简分数保存；toString 可被本方法原样解析。
	 *
	 * @throws IllegalArgumentException 文本为 null/空、格式错误、含非数字字符或分母为 0
	 */
	public static Rate parse(String text) {
		if (text == null) throw new IllegalArgumentException("速率文本不能为空");
		String s = text.trim();
		if (s.isEmpty()) throw new IllegalArgumentException("速率文本不能为空");
		int slash = s.indexOf('/');
		if (slash < 0) return new Rate(parseNonNegativeLong(s), 1);
		if (slash != s.lastIndexOf('/')) throw new IllegalArgumentException("速率格式应为整数或 分子/分母: " + text);
		String numerator = s.substring(0, slash).trim();
		String denominator = s.substring(slash + 1).trim();
		if (numerator.isEmpty() || denominator.isEmpty()) throw new IllegalArgumentException("速率格式应为整数或 分子/分母: " + text);
		return new Rate(parseNonNegativeLong(numerator), parseNonNegativeLong(denominator));
	}

	private static long parseNonNegativeLong(String s) {
		if (s.isEmpty()) throw new IllegalArgumentException("不是非负整数: " + s);
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c < '0' || c > '9') throw new IllegalArgumentException("不是非负整数: " + s);
		}
		try {
			return Long.parseLong(s);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("整数超出 long 范围: " + s, e);
		}
	}

	public boolean isZero() { return numerator == 0; }

	/** 直接按每个全局小时向下取整结算的基础整数部分。 */
	public long integerPart() { return numerator / denominator; }

	/** 加上本速率一小时的小数部分后，遗留的余数分子（同分母下已归约，0 <= 返回值 < denominator）。 */
	public long remainderAfterOneHour(long currentRemainder) {
		if (currentRemainder < 0) throw new IllegalArgumentException("余数不能为负");
		return BigInteger.valueOf(currentRemainder)
				.add(BigInteger.valueOf(numerator % denominator))
				.remainder(BigInteger.valueOf(denominator))
				.longValueExact();
	}

	public Rate multiply(long n) {
		return new Rate(Math.multiplyExact(numerator, n), denominator);
	}

	@Override public String toString() { return denominator == 1 ? Long.toString(numerator) : numerator + "/" + denominator; }

	@Override public boolean equals(Object o) {
		return o instanceof Rate r && numerator == r.numerator && denominator == r.denominator;
	}

	@Override public int hashCode() { return 31 * Long.hashCode(numerator) + Long.hashCode(denominator); }
}
