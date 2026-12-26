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
	void legacyMinHoursMigratesToThirtyMinutesWithTenMinuteInterval() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(null, null, 3);
		assertTrue(r.rewriteConfig());
		assertTrue(r.legacyIgnored());
		assertNotNull(r.warning());
		assertEquals(30, r.schedule().totalMinutes());
		assertEquals(10, r.schedule().intervalMinutes());
		assertEquals(3, r.schedule().sampleCount());
		assertTrue(r.upgradeVersion());
	}

	@Test
	void missingScheduleKeysUseDefaultsWithoutWarning() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(null, null, null);
		assertTrue(r.rewriteConfig());
		assertFalse(r.legacyIgnored());
		assertNull(r.warning());
		assertEquals(30, r.schedule().totalMinutes());
		assertEquals(10, r.schedule().intervalMinutes());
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
		assertTrue(r.upgradeVersion(), "版本 3 的自定义排程只升版本");
		assertTrue(r.customPreserved(), "自定义排程不应被当成旧默认覆盖");
		assertNotNull(r.notice());
	}

	@Test
	void invalidScheduleFallsBackToDefaultWithWarning() {
		Object[][] invalid = { {0, 10}, {30, 0}, {30, 20}, {20, 30}, {"abc", 10}, {30, "bad"}, {true, 10}, {null, 10}, {30, null}, {-5, 10}, {60, null}, {null, 20} };
		for (Object[] pair : invalid) {
			WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(pair[0], pair[1], null, 3);
			assertTrue(r.rewriteConfig(), pair[0] + "/" + pair[1]);
			assertNotNull(r.warning(), pair[0] + "/" + pair[1]);
			assertEquals(30, r.schedule().totalMinutes());
			assertEquals(10, r.schedule().intervalMinutes());
		}
	}

	@Test
	void version3OldDefaultSixtyTwentyMigratesToThirtyTen() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(60, 20, null, 3);
		assertTrue(r.rewriteConfig(), "旧默认 60/20 必须写回");
		assertTrue(r.migratedOldDefault());
		assertTrue(r.upgradeVersion());
		assertEquals(30, r.schedule().totalMinutes());
		assertEquals(10, r.schedule().intervalMinutes());
		assertEquals(3, r.schedule().sampleCount());
		assertNotNull(r.notice());
		assertNull(r.warning(), "迁移不是错误");
		// 字符串形式的 YAML 数字也按旧默认迁移
		assertTrue(WorkshopConfig.resolveSchedule("60", "20", null, 3).migratedOldDefault());
		assertTrue(WorkshopConfig.resolveSchedule(60L, 20L, null, "3").migratedOldDefault());
	}

	@Test
	void version3AlreadyThirtyTenOnlyBumpsVersionWithoutRewrite() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(30, 10, null, 3);
		assertFalse(r.rewriteConfig());
		assertTrue(r.upgradeVersion());
		assertFalse(r.customPreserved(), "已是新默认不算自定义");
		assertFalse(r.migratedOldDefault());
		assertEquals(30, r.schedule().totalMinutes());
		assertEquals(10, r.schedule().intervalMinutes());
	}

	@Test
	void version3ExplicitCustomIsPreservedWhileOnlyBumpingVersion() {
		for (int[] pair : new int[][] { {60, 30}, {60, 15}, {90, 30}, {120, 30}, {40, 10}, {20, 10} }) {
			WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(pair[0], pair[1], null, 3);
			assertEquals(pair[0], r.schedule().totalMinutes(), "显式自定义总时长 " + pair[0] + "/" + pair[1] + " 不得被覆盖");
			assertEquals(pair[1], r.schedule().intervalMinutes());
			assertFalse(r.rewriteConfig(), "不重写排程值");
			assertTrue(r.upgradeVersion(), "只升级 config-version");
			assertTrue(r.customPreserved());
			assertNotNull(r.notice(), "保留自定义必须留日志");
		}
	}

	@Test
	void version4ExplicitSixtyTwentyIsRespectedAndNotMigratedAgain() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(60, 20, null, 4);
		assertFalse(r.rewriteConfig(), "版本 4 后显式 60/20 是运维意图，不能再自动迁移");
		assertFalse(r.upgradeVersion());
		assertFalse(r.migratedOldDefault());
		assertFalse(r.customPreserved());
		assertEquals(60, r.schedule().totalMinutes());
		assertEquals(20, r.schedule().intervalMinutes());
		// 再次加载同一份配置结果稳定（幂等）
		WorkshopConfig.ScheduleResolution again = WorkshopConfig.resolveSchedule(60, 20, null, WorkshopConfig.CONFIG_VERSION);
		assertEquals(60, again.schedule().totalMinutes());
		assertEquals(20, again.schedule().intervalMinutes());
	}

	@Test
	void olderMissingOrInvalidVersionIsTreatedAsLegacyAndVersion4IsCurrent() {
		assertEquals(4, WorkshopConfig.CONFIG_VERSION);
		for (Object missing : new Object[] { null, "", "bad", 0, 1, 2, 3, "3" }) {
			WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(60, 20, null, missing);
			assertTrue(r.migratedOldDefault(), "version=" + missing);
			assertEquals(30, r.schedule().totalMinutes());
		}
		for (Object current : new Object[] { 4, "4", 5, "5", 99L }) {
			WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(60, 20, null, current);
			assertFalse(r.migratedOldDefault(), "version=" + current);
			assertEquals(60, r.schedule().totalMinutes());
		}
	}

	@Test
	void version3InvalidStillFallsBackToNewDefault() {
		WorkshopConfig.ScheduleResolution r = WorkshopConfig.resolveSchedule(60, 25, null, 3);
		assertTrue(r.rewriteConfig());
		assertNotNull(r.warning());
		assertEquals(30, r.schedule().totalMinutes());
		assertEquals(10, r.schedule().intervalMinutes());
	}
	@Test
	void bundledConfigResourceDeclaresNewDefaultsAndConfigVersionFour() throws Exception {
		try (java.io.InputStream in = WorkshopConfigTest.class.getResourceAsStream("/config.yml")) {
			assertNotNull(in, "打包资源 config.yml 必须可读");
			String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			assertTrue(text.contains("config-version: 4"), "默认配置版本号应为 4");
			assertTrue(text.contains("total-minutes: 30"), "默认验证总时长应为 30 分钟");
			assertTrue(text.contains("sample-interval-minutes: 10"), "默认采样间隔应为 10 分钟");
			assertFalse(text.contains("total-minutes: 60"), "内置默认值不能残留 60/20");
			assertFalse(text.contains("sample-interval-minutes: 20"), "内置默认值不能残留 60/20");
			assertTrue(text.contains("旧默认 60/20"), "迁移策略需在配置注释中说明");
		}
	}

}