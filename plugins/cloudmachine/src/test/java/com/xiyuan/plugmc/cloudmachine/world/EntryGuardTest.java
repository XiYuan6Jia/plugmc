package com.xiyuan.plugmc.cloudmachine.world;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 入口守卫：/hub back 之类外部传送进入 ws/archive 必须拒绝；插件自己的合法切换与主服恢复放行。 */
class EntryGuardTest {
	private static final String WS = "cloudmachine_ws_workshop_7";
	private static final String ARCHIVE = "cloudmachine_archive_workshop_7";
	private static final String MAIN = "world";

	private final EntryGuard guard = new EntryGuard("cloudmachine_ws_", "cloudmachine_archive_");
	private final UUID alice = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
	private final UUID bob = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

	@Test
	void unmanagedTeleportIsAlwaysAllowed() {
		assertEquals(EntryGuard.Decision.ALLOW_UNMANAGED, guard.checkTeleport(alice, MAIN));
		assertEquals(EntryGuard.Decision.ALLOW_UNMANAGED, guard.checkTeleport(alice, "hub"));
		assertEquals(EntryGuard.Decision.ALLOW_UNMANAGED, guard.checkTeleport(alice, null));
		assertFalse(guard.isManagedWorld(MAIN));
		assertTrue(guard.isManagedWorld(WS));
		assertTrue(guard.isManagedWorld(ARCHIVE));
	}

	@Test
	void hubBackIntoOldWorkshopAfterRestoreIsDenied() {
		// 玩家回到主服 MAIN 角色后 Entry/快照仍在，但没有任何活跃 frame → 不可进入旧工坊/档案。
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, ARCHIVE));
		assertFalse(guard.isSwitching(alice));
	}

	@Test
	void authorizedDesignAndVerifySwitchIsAllowedOnlyDuringApply() {
		EntryGuard.Frame design = guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_DESIGN, WS, WS);
		assertNotNull(design);
		assertEquals(EntryGuard.Decision.ALLOW_AUTHORIZED_SWITCH, guard.checkTeleport(alice, WS));
		guard.endSwitch(design);
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));

		EntryGuard.Frame verify = guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_VERIFY, WS, WS);
		assertNotNull(verify);
		assertEquals(EntryGuard.Decision.ALLOW_AUTHORIZED_SWITCH, guard.checkTeleport(alice, WS));
		guard.endSwitch(verify);
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
	}

	@Test
	void archiveViewingIsAllowedOnlyDuringItsOwnSwitchAndRestoresDoNotOpenManagedEntries() {
		EntryGuard.Frame view = guard.beginArchiveSwitch(alice, ARCHIVE, ARCHIVE);
		assertNotNull(view);
		assertEquals(EntryGuard.Decision.ALLOW_AUTHORIZED_SWITCH, guard.checkTeleport(alice, ARCHIVE));
		// 档案查看帧只授权档案，不同目标世界（工坊）仍拒绝。
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		guard.endSwitch(view);

		// 恢复主服（从工坊或档案）期间传送到非受管主服世界：不是必须拦截的受管目标。
		EntryGuard.Frame restore = guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_MAIN, MAIN);
		assertNotNull(restore);
		assertEquals(EntryGuard.Decision.ALLOW_UNMANAGED, guard.checkTeleport(alice, MAIN));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		guard.endSwitch(restore);
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, ARCHIVE));

		EntryGuard.Frame restoreArchive = guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_ARCHIVE, MAIN);
		assertNotNull(restoreArchive);
		assertEquals(EntryGuard.Decision.ALLOW_UNMANAGED, guard.checkTeleport(alice, MAIN));
		guard.endSwitch(restoreArchive);

		// 被污染成“主服快照指向工坊/档案”的记录不得开启恢复授权。
		assertNull(guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_MAIN, WS));
		assertNull(guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_ARCHIVE, ARCHIVE));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, ARCHIVE));
	}

	@Test
	void missingOrMismatchedEntrySnapshotCannotAuthorizeEntry() {
		// 没有 Entry（snapshotWorld=null）。
		assertNull(guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_DESIGN, WS, null));
		assertNull(guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_VERIFY, WS, null));
		// 快照属于另一个世界：不能进 ws。
		assertNull(guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_DESIGN, WS, "cloudmachine_ws_other"));
		assertNull(guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_VERIFY, WS, ARCHIVE));
		// 档案快照必须属于该档案世界。
		assertNull(guard.beginArchiveSwitch(alice, ARCHIVE, WS));
		assertNull(guard.beginArchiveSwitch(alice, ARCHIVE, null));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		assertNull(guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_MAIN, "cloudmachine_ws_other"));
		assertNull(guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_ARCHIVE, "cloudmachine_archive_other"));
	}

	@Test
	void authorizationIsPerPlayerAndPerTargetNotGlobalBoolean() {
		EntryGuard.Frame aliceDesign = guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_DESIGN, WS, WS);
		assertNotNull(aliceDesign);
		// 同一时刻另一名玩家不在切换中：不能蹭 Alice 的 frame 被放行。
		assertFalse(guard.isSwitching(bob));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(bob, WS));
		assertNull(guard.beginWorkshopSwitch(bob, EntryGuard.SwitchKind.ENTER_DESIGN, WS, "cloudmachine_ws_other"));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(bob, WS));
		// Alice 的 frame 没被 Bob 的失败开启污染；Alice 自身仍只授权 WS，不授权别的受管世界。
		assertEquals(EntryGuard.Decision.ALLOW_AUTHORIZED_SWITCH, guard.checkTeleport(alice, WS));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, "cloudmachine_ws_other"));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, ARCHIVE));
		guard.endSwitch(aliceDesign);
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
	}

	@Test
	void endingAnotherPlayersFrameDoesNotEndMineAndNestedFramesUnwindLifo() {
		EntryGuard.Frame aliceFirst = guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_DESIGN, WS, WS);
		EntryGuard.Frame bobFrame = guard.beginWorkshopSwitch(bob, EntryGuard.SwitchKind.ENTER_DESIGN, WS, WS);
		assertNotNull(aliceFirst); assertNotNull(bobFrame);
		guard.endSwitch(bobFrame);
		assertEquals(EntryGuard.Decision.ALLOW_AUTHORIZED_SWITCH, guard.checkTeleport(alice, WS));
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(bob, WS));

		// 嵌套（如恢复主服过程中再次触发内层切换）：内层结束后恢复外层授权。
		EntryGuard.Frame nested = guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_VERIFY, WS, WS);
		assertNotNull(nested);
		guard.endSwitch(nested);
		assertEquals(EntryGuard.Decision.ALLOW_AUTHORIZED_SWITCH, guard.checkTeleport(alice, WS));
		guard.endSwitch(aliceFirst);
		assertEquals(EntryGuard.Decision.DENY_UNAUTHORIZED, guard.checkTeleport(alice, WS));
		guard.endSwitch(aliceFirst); // 重复结束幂等，不影响任何人
		assertFalse(guard.isSwitching(alice));
	}

	@Test
	void generationsArePerPlayerSoAnotherPlayersSwitchCannotCancelDelayedRecovery() {
		long aliceGen = guard.generation(alice);
		EntryGuard.Frame bobFrame = guard.beginWorkshopSwitch(bob, EntryGuard.SwitchKind.ENTER_DESIGN, WS, WS);
		assertNotNull(bobFrame);
		assertEquals(aliceGen, guard.generation(alice), "别的玩家切换不得改变 Alice 的恢复代次");
		EntryGuard.Frame aliceEnter = guard.beginWorkshopSwitch(alice, EntryGuard.SwitchKind.ENTER_DESIGN, WS, WS);
		long afterAliceEnter = guard.generation(alice);
		assertTrue(afterAliceEnter > aliceGen);
		EntryGuard.Frame aliceRestore = guard.beginRestoreSwitch(alice, EntryGuard.SwitchKind.RESTORE_MAIN, MAIN);
		assertNotNull(aliceRestore);
		assertTrue(guard.generation(alice) > afterAliceEnter, "自己的新切换让旧的延迟恢复失效");
		guard.endSwitch(aliceRestore); guard.endSwitch(aliceEnter); guard.endSwitch(bobFrame);
		assertEquals(0L, guard.generation(UUID.randomUUID()));
		assertEquals(0L, guard.generation(new UUID(9, 9)));
	}

	@Test
	void prefixesAreRequiredAndConfiguredNotHardcoded() {
		assertThrows(IllegalArgumentException.class, () -> new EntryGuard(null, "a_"));
		assertThrows(IllegalArgumentException.class, () -> new EntryGuard("a_", ""));
		EntryGuard custom = new EntryGuard("ws_", "arch_");
		assertTrue(custom.isManagedWorld("ws_1"));
		assertFalse(custom.isManagedWorld("cloudmachine_ws_1"));
		assertEquals(EntryGuard.Decision.ALLOW_UNMANAGED, custom.checkTeleport(alice, "cloudmachine_ws_1"));
	}
}
