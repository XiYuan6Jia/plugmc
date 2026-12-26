package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 配置迁移：旧 workshop.flat.size:128 无论如何不能当成新边长；升级后自动落 4×4 默认并写回。 */
class WorkshopConfigTest {
	@Test
	void legacyConfigWithSize128MigratesToDefaultFourByFour() {
		WorkshopConfig.Resolution r = WorkshopConfig.resolve(false, null, 128);
		assertEquals(4, r.chunkSide());
		assertTrue(r.rewriteConfig(), "旧配置必须写回新的 chunk-side 键");
		assertTrue(r.legacyIgnored());
		assertEquals(16, WorkshopGeometry.ofChunkSide(r.chunkSide()).chunkCount());
		assertEquals(64, WorkshopGeometry.ofChunkSide(r.chunkSide()).blockSide());
	}

	@Test
	void missingNewKeyWithoutOldKeyAlsoGetsDefault() {
		WorkshopConfig.Resolution r = WorkshopConfig.resolve(false, null, null);
		assertEquals(4, r.chunkSide());
		assertTrue(r.rewriteConfig());
		assertFalse(r.legacyIgnored());
	}

	@Test
	void oldRadiusNeverInterpretsAsChunkCount() {
		for (Object legacy : new Object[] {128, 32, 64, 256, "128", 0, -5}) {
			WorkshopConfig.Resolution r = WorkshopConfig.resolve(false, null, legacy);
			assertEquals(4, r.chunkSide(), "旧 size=" + legacy + " 只能迁到默认，不是旧值/16");
			assertTrue(r.rewriteConfig());
			assertTrue(r.legacyIgnored());
		}
	}

	@Test
	void explicitChunkSideSupportsLargerAndSmallerValidSizes() {
		for (int side : new int[] {1, 2, 3, 4, 5, 8, 16, 64}) {
			WorkshopConfig.Resolution r = WorkshopConfig.resolve(true, side, 128);
			assertEquals(side, r.chunkSide());
			assertFalse(r.rewriteConfig(), "显式新键不被覆盖");
			assertNull(r.warning());
		}
		WorkshopConfig.Resolution str = WorkshopConfig.resolve(true, " 8 ", null);
		assertEquals(8, str.chunkSide());
		assertFalse(str.rewriteConfig());
	}

	@Test
	void invalidNewValueFallsBackToDefaultWithWarning() {
		for (Object invalid : new Object[] {0, -1, 65, 128, "abc", "", true, 4.5, "4.0"}) {
			WorkshopConfig.Resolution r = WorkshopConfig.resolve(true, invalid, 128);
			assertEquals(4, r.chunkSide(), "非法值 " + invalid + " 必须回退默认 4");
			assertTrue(r.rewriteConfig());
			assertNotNull(r.warning());
		}
	}

	@Test
	void legacyMinHoursMigratesToSixtyMinutesWithTwentyMinuteInterval() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(null, null, 3);
		assertTrue(r.rewriteConfig());
		assertTrue(r.legacyIgnored());
		assertNotNull(r.warning());
		assertEquals(60, r.schedule().totalMinutes());
		assertEquals(20, r.schedule().intervalMinutes());
		assertEquals(3, r.schedule().sampleCount());
	}

	@Test
	void missingScheduleKeysUseDefaultsWithoutWarning() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(null, null, null);
		assertTrue(r.rewriteConfig());
		assertFalse(r.legacyIgnored());
		assertNull(r.warning());
		assertEquals(VerificationSchedule.defaults().totalMinutes(), r.schedule().totalMinutes());
		assertEquals(VerificationSchedule.defaults().intervalMinutes(), r.schedule().intervalMinutes());
	}

	@Test
	void explicitValidScheduleIsPreserved() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(90, 30, 3);
		assertFalse(r.rewriteConfig());
		assertEquals(90, r.schedule().totalMinutes());
		assertEquals(30, r.schedule().intervalMinutes());
		assertEquals(3, r.schedule().sampleCount());
	}

	@Test
	void invalidScheduleFallsBackToDefaultWithWarning() {
		Object[][] invalid = { {0, 20}, {60, 0}, {60, 25}, {20, 30}, {"abc", 20}, {60, "bad"}, {true, 20}, {null, 20}, {60, null}, {-5, 20} };
		for (Object[] pair : invalid) {
			WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(pair[0], pair[1], null);
			assertTrue(r.rewriteConfig(), pair[0] + "/" + pair[1]);
			assertNotNull(r.warning(), pair[0] + "/" + pair[1]);
			assertEquals(60, r.schedule().totalMinutes());
			assertEquals(20, r.schedule().intervalMinutes());
		}
	}
}
