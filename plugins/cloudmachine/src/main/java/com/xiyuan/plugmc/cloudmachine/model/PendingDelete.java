package com.xiyuan.plugmc.cloudmachine.model;

import java.util.UUID;

/** 先落盘的删除意图；崩溃后启动对账可继续删除，防止留下孤儿维度或玩家带着工坊状态回来。 */
public final class PendingDelete {
	public String workshopId;
	public UUID owner;
	public String worldName;
	/** true=已通过并结案的档案；false=设计/验证中的工坊。 */
	public boolean archive;
	public long requestedAt;
}
