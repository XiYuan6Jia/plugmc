package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 验证排程：默认总 30 分钟、每 10 分钟采样一次（3 间隔 × 3 样本）；负时间不回退为负数。 */
class VerificationScheduleTest {
	@Test
	void defaultsAreThirtyMinutesWithThreeTenMinuteSamples() {
		VerificationSchedule s = VerificationSchedule.defaults();
		assertEquals(30, s.totalMinutes());
		assertEquals(10, s.intervalMinutes());
		assertEquals(3, s.sampleCount());
		assertEquals(1_800_000L, s.totalMillis());
		assertEquals(600_000L, s.intervalMillis());
		assertEquals(30, VerificationSchedule.DEFAULT_TOTAL_MINUTES);
		assertEquals(10, VerificationSchedule.DEFAULT_INTERVAL_MINUTES);
		assertTrue(s.matches(30, 10));
		assertFalse(s.matches(0, 0), "旧记录没有排程时不能误判为已匹配");
		assertFalse(s.matches(60, 20), "历史 60/20 排程不匹配，需重新提交");
		assertFalse(s.matches(30, 9));
	}

	@Test
	void samplesBecomeDueAtTenTwentyAndThirtyMinutes() {
		VerificationSchedule s = VerificationSchedule.defaults();
		long start = 10_000_000L;
		VerificationSchedule.Progress p0 = s.progress(start, start, 0);
		assertEquals(0, p0.elapsedMillis());
		assertEquals(1_800_000L, p0.remainingMillis());
		assertEquals(0, p0.samplesDue());
		assertFalse(p0.sampleDue());
		assertFalse(p0.complete());

		VerificationSchedule.Progress p9 = s.progress(start, start + 599_999L, 0);
		assertEquals(0, p9.samplesDue());
		assertFalse(p9.sampleDue());

		VerificationSchedule.Progress p10 = s.progress(start, start + 600_000L, 0);
		assertEquals(1, p10.samplesDue());
		assertTrue(p10.sampleDue());
		assertEquals(1_200_000L, p10.remainingMillis());
		assertFalse(s.progress(start, start + 600_000L, 1).sampleDue());

		assertTrue(s.progress(start, start + 1_200_000L, 1).sampleDue());
		assertFalse(s.progress(start, start + 1_200_000L, 2).sampleDue());
		assertTrue(s.progress(start, start + 1_800_000L, 2).sampleDue());

		VerificationSchedule.Progress complete = s.progress(start, start + 1_800_000L, 3);
		assertEquals(3, complete.samplesDue());
		assertEquals(3, complete.samplesTaken());
		assertEquals(0L, complete.remainingMillis());
		assertFalse(complete.sampleDue());
		assertTrue(complete.complete());
		assertFalse(s.progress(start, start + 1_800_000L, 2).complete(), "样本不足不可结案");
		assertFalse(s.progress(start, start + 1_799_999L, 3).complete(), "差一毫秒也不算满窗");
		assertFalse(s.progress(start, start + 1_200_000L, 3).complete(), "只有 20 分钟不够 30 分钟窗口");
	}

	@Test
	void clockBehindStartNeverShowsNegativeElapsedOrRemaining() {
		VerificationSchedule s = VerificationSchedule.defaults();
		long start = 14_400_000L;
		VerificationSchedule.Progress p = s.progress(start, 11_633_674L, 0);
		assertEquals(0L, p.elapsedMillis(), "旧版未来整点起点也不得显示负时长");
		assertEquals(1_800_000L, p.remainingMillis());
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
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(0, 10));
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(30, 0));
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(30, 20));
		assertThrows(IllegalArgumentException.class, () -> VerificationSchedule.of(20, 30));
		VerificationSchedule s = VerificationSchedule.of(90, 30);
		assertEquals(3, s.sampleCount());
		assertEquals(5_400_000L, s.totalMillis());
		VerificationSchedule old = VerificationSchedule.of(60, 20);
		assertEquals(3, old.sampleCount(), "已结案专利的历史 60/20 排程仍可表示");
	}
}
