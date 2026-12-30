package com.xiyuan.plugmc.bulletin;

import java.util.UUID;

/** 主线程调用。后续玩法在确认玩家实际参与后调用 recordParticipation。 */
public interface BulletinService {
	int unread(UUID player);
	int active();
	boolean recordParticipation(UUID player, String topic, String guide);
}
