package com.xiyuan.plugmc.newyear;

import java.time.LocalDate;
import java.time.ZoneId;

final class FestivalClock {
	static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	static final long MIDNIGHT = LocalDate.of(2027, 1, 1).atStartOfDay(ZONE).toInstant().toEpochMilli();
	static final long COUNTDOWN = 600_000;
	static final long END = 65_000;

	static long now() { return System.currentTimeMillis(); }

	static boolean closingCue(long now) {
		return now >= MIDNIGHT - COUNTDOWN && now < MIDNIGHT - 32_000;
	}

	static boolean live(long now) {
		long elapsed = now - MIDNIGHT;
		return elapsed >= -COUNTDOWN && elapsed < END;
	}

	static int beat(long elapsed) {
		return Math.toIntExact(Math.floorDiv(elapsed, 250));
	}

	static boolean canRehearse(long now) {
		return now < MIDNIGHT - COUNTDOWN - END - 12_000 || now >= MIDNIGHT + END;
	}
}
