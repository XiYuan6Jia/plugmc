package com.xiyuan.plugmc.cloudmachine.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 删除工坊不得用进入前的旧 mainSnapshot 覆盖玩家回主服后的 live 状态；规则与 deleteWorkshop 在线分支一致。 */
class WorkshopDeletionPolicyTest {
	private static final String WS = "cloudmachine_ws_workshop_2";
	private static final String OTHER_WS = "cloudmachine_ws_workshop_9";
	private static final String ARCHIVE = "cloudmachine_archive_workshop_1";

	@Test
	void ownerBackInMainOrHubOnlyLosesStaleEntryNeverRestoresOldMainSnapshot() {
		for (String current : new String[] { "world", "world_nether", "hub", "custom_survival" }) {
			WorkshopDeletionPolicy.Action action = WorkshopDeletionPolicy.decide(current, WS, true);
			assertEquals(WorkshopDeletionPolicy.Action.DROP_STALE_ENTRY_ONLY, action, current);
			assertFalse(action.restoresMainSnapshot(), "在非受管世界删旧设计不得 restoreMain：" + current);
		}
		assertTrue(WorkshopDeletionPolicy.Action.RESTORE_MAIN_THEN_DROP.restoresMainSnapshot());
	}

	@Test
	void onlyOwnerActuallyInsideDeletedWorkshopWorldRestoresAuthoritativeMainThenDrops() {
		WorkshopDeletionPolicy.Action action = WorkshopDeletionPolicy.decide(WS, WS, true);
		assertEquals(WorkshopDeletionPolicy.Action.RESTORE_MAIN_THEN_DROP, action);
		assertTrue(action.restoresMainSnapshot());
		// 精确匹配 w.worldName：别的 ws 世界、档案世界都只清陈旧 Entry、不恢复旧 mainSnapshot。
		WorkshopDeletionPolicy.Action other = WorkshopDeletionPolicy.decide(OTHER_WS, WS, true);
		assertEquals(WorkshopDeletionPolicy.Action.DROP_STALE_ENTRY_ONLY, other);
		assertFalse(other.restoresMainSnapshot());
		WorkshopDeletionPolicy.Action archive = WorkshopDeletionPolicy.decide(ARCHIVE, WS, true);
		assertEquals(WorkshopDeletionPolicy.Action.DROP_STALE_ENTRY_ONLY, archive);
		assertFalse(archive.restoresMainSnapshot());
	}

	@Test
	void noEntryMeansNoRestoreAndLegacyFallbackOnlyInsideDeletedWorld() {
		assertEquals(WorkshopDeletionPolicy.Action.NONE, WorkshopDeletionPolicy.decide("world", WS, false));
		assertEquals(WorkshopDeletionPolicy.Action.NONE, WorkshopDeletionPolicy.decide("hub", WS, false));
		assertEquals(WorkshopDeletionPolicy.Action.NONE, WorkshopDeletionPolicy.decide(OTHER_WS, WS, false));
		assertEquals(WorkshopDeletionPolicy.Action.TELEPORT_FALLBACK_TO_MAIN, WorkshopDeletionPolicy.decide(WS, WS, false));
		assertEquals(WorkshopDeletionPolicy.Action.NONE, WorkshopDeletionPolicy.decide(null, WS, false));
	}

	@Test
	void nullOrMissingDeletedWorldTitleNeverRestores() {
		assertEquals(WorkshopDeletionPolicy.Action.DROP_STALE_ENTRY_ONLY, WorkshopDeletionPolicy.decide("world", null, true));
		assertEquals(WorkshopDeletionPolicy.Action.DROP_STALE_ENTRY_ONLY, WorkshopDeletionPolicy.decide(null, WS, true));
		assertEquals(WorkshopDeletionPolicy.Action.DROP_STALE_ENTRY_ONLY, WorkshopDeletionPolicy.decide(null, null, true));
		assertEquals(WorkshopDeletionPolicy.Action.NONE, WorkshopDeletionPolicy.decide(null, null, false));
	}
}
