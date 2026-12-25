package com.xiyuan.plugmc.cloudmachine.core;

/** 物品 ID + 整数数量（纯数据）。 */
public record ItemAmount(String item, long amount) {
	public ItemAmount {
		if (item == null || item.isBlank()) throw new IllegalArgumentException("item 不能为空");
		if (amount < 0) throw new IllegalArgumentException("数量不能为负");
	}
}
