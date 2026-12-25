package com.xiyuan.plugmc.cloudmachine.world;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 工坊/档案世界入口与角色切换守卫（纯 Java，不依赖 Bukkit，单测可直接驱动）。
 *
 * <p>受管世界（workshopPrefix / archivePrefix）不接受任何普通传送；只有本插件为<b>同一玩家</b>、
 * 以<b>同一目标世界</b>开启且尚未结束的同步角色切换才放行。授权是显式、逐玩家的：
 * 玩家在 MAIN 角色、仍留有工坊 Entry、workshopSnapshot 指向别的世界，都不构成授权；
 * 全局布尔或“快照存在”永远不能代替这里的 frame。切换结束立即失效，之后 /hub back 等
 * 外部传送指向旧工坊/档案世界一律拒绝。玩家另一个人的切换不会影响本玩家的授权或许可代次。</p>
 *
 * <p>所有方法只在服务器主线程的同步调用中使用（PlayerRoleService.apply 的 teleport 是同步的）。</p>
 */
public final class EntryGuard {
	public enum Decision { ALLOW_UNMANAGED, ALLOW_AUTHORIZED_SWITCH, DENY_UNAUTHORIZED }
	public enum SwitchKind { ENTER_DESIGN, ENTER_VERIFY, VIEW_ARCHIVE, RESTORE_MAIN, RESTORE_ARCHIVE }

	/** 一次角色切换的凭证；只有 begin* 能创建，必须配对 endSwitch。 */
	public static final class Frame {
		private final UUID playerId;
		private final SwitchKind kind;
		private final String targetWorld;
		private final long generation;

		private Frame(UUID playerId, SwitchKind kind, String targetWorld, long generation) {
			this.playerId = playerId; this.kind = kind; this.targetWorld = targetWorld; this.generation = generation;
		}
		public UUID playerId() { return playerId; }
		public SwitchKind kind() { return kind; }
		public String targetWorld() { return targetWorld; }
		public long generation() { return generation; }
	}

	private final String workshopPrefix;
	private final String archivePrefix;
	private final Map<UUID, Deque<Frame>> active = new HashMap<>();
	private final Map<UUID, Long> generations = new HashMap<>();

	public EntryGuard(String workshopPrefix, String archivePrefix) {
		if (workshopPrefix == null || workshopPrefix.isEmpty() || archivePrefix == null || archivePrefix.isEmpty()) {
			throw new IllegalArgumentException("工坊/档案世界前缀不能为空");
		}
		this.workshopPrefix = workshopPrefix; this.archivePrefix = archivePrefix;
	}

	public String workshopPrefix() { return workshopPrefix; }
	public String archivePrefix() { return archivePrefix; }
	public boolean isWorkshopWorld(String worldName) { return worldName != null && worldName.startsWith(workshopPrefix); }
	public boolean isArchiveWorld(String worldName) { return worldName != null && worldName.startsWith(archivePrefix); }
	public boolean isManagedWorld(String worldName) { return isWorkshopWorld(worldName) || isArchiveWorld(worldName); }

	/**
	 * 允许插件进入设计/验证工坊：目标必须是工坊世界，且 Entry 的工坊快照必须恰好属于该世界。
	 * 没有 Entry/快照（null）或快照指向另一个世界时不开启授权。
	 */
	public Frame beginWorkshopSwitch(UUID playerId, SwitchKind kind, String targetWorld, String entryWorkshopSnapshotWorld) {
		if (playerId == null || targetWorld == null || entryWorkshopSnapshotWorld == null) return null;
		if (kind != SwitchKind.ENTER_DESIGN && kind != SwitchKind.ENTER_VERIFY) return null;
		if (!isWorkshopWorld(targetWorld) || !targetWorld.equals(entryWorkshopSnapshotWorld)) return null;
		return begin(playerId, kind, targetWorld);
	}

	/** 允许插件查看档案：目标必须是档案世界，且本次临时档案快照必须恰好属于该世界。 */
	public Frame beginArchiveSwitch(UUID playerId, String targetArchiveWorld, String archiveSnapshotWorld) {
		if (playerId == null || targetArchiveWorld == null || archiveSnapshotWorld == null) return null;
		if (!isArchiveWorld(targetArchiveWorld) || !targetArchiveWorld.equals(archiveSnapshotWorld)) return null;
		return begin(playerId, SwitchKind.VIEW_ARCHIVE, targetArchiveWorld);
	}

	/** 允许插件把玩家恢复到主服：只接受不受管的目标世界；被污染的工坊/档案快照不能借此授权。 */
	public Frame beginRestoreSwitch(UUID playerId, SwitchKind kind, String targetWorld) {
		if (playerId == null || targetWorld == null) return null;
		if (kind != SwitchKind.RESTORE_MAIN && kind != SwitchKind.RESTORE_ARCHIVE) return null;
		if (isManagedWorld(targetWorld)) return null;
		return begin(playerId, kind, targetWorld);
	}

	private Frame begin(UUID playerId, SwitchKind kind, String targetWorld) {
		long generation = generations.getOrDefault(playerId, 0L) + 1L;
		generations.put(playerId, generation);
		Frame frame = new Frame(playerId, kind, targetWorld, generation);
		active.computeIfAbsent(playerId, ignored -> new ArrayDeque<>()).push(frame);
		return frame;
	}

	/** 必须放在 finally：结束本次授权只影响该玩家自己的栈顶，且不会重置其他人的栈。 */
	public void endSwitch(Frame frame) {
		if (frame == null) return;
		Deque<Frame> stack = active.get(frame.playerId);
		if (stack == null) return;
		if (!stack.isEmpty() && stack.peek() == frame) stack.pop(); else stack.remove(frame);
		if (stack.isEmpty()) active.remove(frame.playerId);
	}

	public boolean isSwitching(UUID playerId) {
		Deque<Frame> stack = playerId == null ? null : active.get(playerId);
		return stack != null && !stack.isEmpty();
	}

	/** 每个玩家独立的许可代次；延迟恢复只认同一次代次，别的玩家切换不会使它作废。 */
	public long generation(UUID playerId) {
		return playerId == null ? 0L : generations.getOrDefault(playerId, 0L);
	}

	/** 只有该玩家栈顶 frame 声明的目标世界才算插件授权；同玩家其它世界、其他玩家一律不是。 */
	public boolean isAuthorizedSwitch(UUID playerId, String targetWorld) {
		if (playerId == null || targetWorld == null) return false;
		Deque<Frame> stack = active.get(playerId);
		if (stack == null || stack.isEmpty()) return false;
		Frame frame = stack.peek();
		return targetWorld.equals(frame.targetWorld);
	}

	/** 传送事件入口的唯一判定：非受管目标直接放行；受管目标必须命中当前玩家的授权 frame。 */
	public Decision checkTeleport(UUID playerId, String targetWorld) {
		if (!isManagedWorld(targetWorld)) return Decision.ALLOW_UNMANAGED;
		return isAuthorizedSwitch(playerId, targetWorld) ? Decision.ALLOW_AUTHORIZED_SWITCH : Decision.DENY_UNAUTHORIZED;
	}
}
