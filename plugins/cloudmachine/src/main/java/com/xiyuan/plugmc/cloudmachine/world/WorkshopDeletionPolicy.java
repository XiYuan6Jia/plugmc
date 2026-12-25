package com.xiyuan.plugmc.cloudmachine.world;

/**
 * 删除工坊时如何处理在线 owner 的角色记录（纯 Java，不依赖 Bukkit，单测可直接驱动）。
 *
 * <p>删设计不等于“现在离开工坊”。玩家可能早已 /hub 回主服并正常生存，live 背包/状态是新进度，
 * Entry.mainSnapshot 只是当初进入工坊前的旧快照；此时绝不能把旧快照套回。只有玩家此刻真的站在
 * 被删除的 w.worldName 工坊世界上，才需要先恢复权威 mainSnapshot 再把旧 Entry 丢掉。
 * 在其它世界只清理陈旧 Entry，保留 live 状态；这与 CloudMachinePlugin.deleteWorkshop 的在线处理分支一致。</p>
 */
public final class WorkshopDeletionPolicy {
	public enum Action {
		NONE(false),
		DROP_STALE_ENTRY_ONLY(false),
		RESTORE_MAIN_THEN_DROP(true),
		TELEPORT_FALLBACK_TO_MAIN(false);

		private final boolean restoresMainSnapshot;
		Action(boolean restoresMainSnapshot) { this.restoresMainSnapshot = restoresMainSnapshot; }
		public boolean restoresMainSnapshot() { return restoresMainSnapshot; }
	}

	private WorkshopDeletionPolicy() {}

	/**
	 * @param currentWorld 在线玩家当前世界名（可为 null）
	 * @param deletedWorkshopWorld 本次被删除设计的 w.worldName
	 * @param hasEntry 玩家当前是否有 roles Entry
	 */
	public static Action decide(String currentWorld, String deletedWorkshopWorld, boolean hasEntry) {
		// 必须与 w.worldName 精确相等：其它工坊/档案/主服/hub 都不算“仍在这个被删除的工坊里”。
		boolean inside = currentWorld != null && deletedWorkshopWorld != null && currentWorld.equals(deletedWorkshopWorld);
		if (inside) {
			// 玩家此刻确实在被删除的工坊世界：旧 Entry 的 mainSnapshot 就是唯一权威主服角色，先恢复再清理。
			return hasEntry ? Action.RESTORE_MAIN_THEN_DROP : Action.TELEPORT_FALLBACK_TO_MAIN;
		}
		// 已在主服/hub 等非被删工坊的世界：绝不 restoreMain，只丢陈旧 Entry，保留当前 live 角色。
		return hasEntry ? Action.DROP_STALE_ENTRY_ONLY : Action.NONE;
	}
}
