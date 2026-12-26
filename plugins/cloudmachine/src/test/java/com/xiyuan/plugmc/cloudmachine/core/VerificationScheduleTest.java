package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 验证排程：默认总 60 分钟、每 20 分钟采样一次；负时间不回退为负数。 */
class VerificationScheduleTest {
	@Test
	void defaultsAreSixtyMinutesWithThreeTwentyMinuteSamples() {
		VerificationSchedule s = VerificationSchedule.defaults();
		assertEquals(60, s.totalMinutes());
		assertEquals(20, s.intervalMinutes());
		assertEquals(3, s.sampleCount());
		assertEquals(3_600_000L, s.totalMillis());
		assertEquals(1_200_000L, s.intervalMillis());
		assertTrue(s.matches(60, 20));
		assertFalse(s.matches(0, 0));
		assertFalse(s.matches(60, 19));
	}

	@Test
	void samplesBecomeDueAtTwentyFortyAndSixtyMinutes() {
		VerificationSchedule s = VerificationSchedule.defaults();
		long start = 10_000_000L;
		VerificationSchedule.Progress p0 = s.progress(start, start, 0);
		assertEquals(0, p0.elapsedMillis());
		assertEquals(3_600_000L, p0.remainingMillis());
		assertEquals(0, p0.samplesDue());
		assertFalse(p0.sampleDue());
		assertFalse(p0.complete());

		VerificationSchedule.Progress p19 = s.progress(start, start + 1_199_999L, 0);
		assertEquals(0, p19.samplesDue());
		assertFalse(p19.sampleDue());

		VerificationSchedule.Progress p20 = s.progress(start, start + 1_200_000L, 0);
		assertEquals(1, p20.samplesDue());
		assertTrue(p20.sampleDue());
		assertEquals(2_400_000L, p20.remainingMillis());
		assertFalse(s.progress(start, start + 1_200_000L, 1).sampleDue());

		assertTrue(s.progress(start, start + 2_400_000L, 1).sampleDue());
		assertFalse(s.progress(start, start + 2_400_000L, 2).sampleDue());
		assertTrue(s.progress(start, start + 3_600_000L, 2).sampleDue());

		VerificationSchedule.Progress complete = s.progress(start, start + 3_600_000L, 3);
		assertEquals(3, complete.samplesDue());
		assertEquals(3, complete.samplesTaken());
		assertEquals(0L, complete.remainingMillis());
		assertFalse(complete.sampleDue());
		assertTrue(complete.complete());
		assertFalse(s.progress(start, start + 3_600_000L, 2).complete(), "样本不足不可结案");
		assertFalse(s.progress(start, start + 3_599_999L, 3).complete(), "差一毫秒也不算满窗");
	}

	@Test
	void clockBehindStartNeverShowsNegativeElapsedOrRemaining() {
		VerificationSchedule s = VerificationSchedule.defaults();
		long start = 14_400_000L;
		VerificationSchedule.Progress p = s.progress(start, 11_633_674L, 0);
		assertEquals(0L, p.elapsedMillis(), "旧版未来整点起点也不得显示负时长");
		assertEquals(3_600_000L, p.remainingMillis());
		assertEquals(0, p.samplesDue());
		assertFalse(p.complete());
		VerificationSchedule.Progress late = s.progress(start, start + 7_200_000L, 9);
		assertEquals(0L, late.remainingMillis());
		assertEquals(3, late.samplesDue());
		assertEquals(3, late.samplesTaken());
		assertTrue(late.complete());
	}

	@Test
	void invalidScheduleCombinationsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(0, 20));
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(60, 0));
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(60, 25));
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(20, 30));
		VerificationSchedule s = VerificationSchedule.of(90, 30);
		assertEquals(3, s.sampleCount());
		assertEquals(5_400_000L, s.totalMillis());
	}
}
