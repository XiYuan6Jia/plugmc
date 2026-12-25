package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateTest {
	@Test
	void parsesPlainIntegersAndReducesFractions() {
		assertEquals(Rate.of(5), Rate.parse("5"));
		assertEquals("5", Rate.parse("5").toString());
		assertEquals(new Rate(10, 3), Rate.parse("10/3"));
		assertEquals("10/3", Rate.parse("10/3").toString());
		assertEquals(Rate.of(0), Rate.parse("0"));
		assertEquals(Rate.of(0), Rate.parse("0/999"));
		assertEquals("0", Rate.parse("0/999").toString());
		assertEquals(new Rate(3, 2), Rate.parse("6/4"));
		assertEquals("3/2", Rate.parse("6/4").toString());
		assertEquals(new Rate(3, 2), Rate.parse(" 6 / 4 "));
		assertEquals(Rate.of(7), Rate.parse("\t07\n"));
	}

	@Test
	void toStringRoundTripsThroughParseForCanonicalFractions() {
		List<Rate> rates = List.of(
				Rate.of(0), Rate.of(1), Rate.of(5), new Rate(100, 3),
				new Rate(1, 1_000_000_007L), new Rate(Long.MAX_VALUE, 1),
				new Rate(Long.MAX_VALUE, Long.MAX_VALUE - 1), new Rate(Long.MAX_VALUE - 1, Long.MAX_VALUE));
		for (Rate rate : rates) {
			assertEquals(rate, Rate.parse(rate.toString()), rate.toString());
			assertEquals(rate.toString(), Rate.parse(rate.toString()).toString());
		}
		assertEquals(Long.MAX_VALUE + "/" + (Long.MAX_VALUE - 1), new Rate(Long.MAX_VALUE, Long.MAX_VALUE - 1).toString());
	}

	@Test
	void rejectsMalformedRateText() {
		List<String> invalid = Arrays.asList(
				null, "", "   ", "/", "1/", "/2", "-1", "1/-2", "+1", "1.5", "1e3", "1/2/3",
				"abc", "1 2", "9223372036854775808", "1/9223372036854775808", "1/0", "0/0", "1//2", "  /  ");
		for (String text : invalid) {
			assertThrows(IllegalArgumentException.class, () -> Rate.parse(text), String.valueOf(text));
		}
	}

	@Test
	void preservesExistingArithmeticAndRemainderApi() {
		Rate rate = new Rate(10, 4);
		assertEquals(5, rate.numerator);
		assertEquals(2, rate.denominator);
		assertEquals(2, rate.integerPart());
		assertFalse(rate.isZero());
		assertEquals(new Rate(15, 2), rate.multiply(3));
		assertTrue(Rate.of(0).isZero());
		assertEquals(0, Rate.of(0).integerPart());
		assertEquals(Rate.of(100), Rate.perHours(100, 1));
		assertEquals(new Rate(100, 3), Rate.perHours(100, 3));

		Rate third = Rate.parse("100/3");
		assertEquals(33, third.integerPart());
		assertEquals(1, third.remainderAfterOneHour(0));
		assertEquals(2, third.remainderAfterOneHour(1));
		assertEquals(0, third.remainderAfterOneHour(2));
		assertEquals(0, Rate.of(5).remainderAfterOneHour(0));

		assertThrows(IllegalArgumentException.class, () -> new Rate(1, 0));
		assertThrows(IllegalArgumentException.class, () -> new Rate(-1, 2));
		assertThrows(IllegalArgumentException.class, () -> new Rate(1, -2));
		assertThrows(IllegalArgumentException.class, () -> rate.remainderAfterOneHour(-1));
		assertThrows(ArithmeticException.class, () -> Rate.of(Long.MAX_VALUE).multiply(2));
	}

	@Test
	void remainderAdditionDoesNotOverflowLong() {
		long max = Long.MAX_VALUE;
		Rate almostOne = new Rate(max - 1, max);
		assertEquals(max - 2, almostOne.remainderAfterOneHour(max - 1));
		assertEquals(1, almostOne.remainderAfterOneHour(2));
	}
}
