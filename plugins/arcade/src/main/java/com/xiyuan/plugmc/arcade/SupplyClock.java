package com.xiyuan.plugmc.arcade;

/** 所有物品只在补给时刻结算，中央奖励和奇遇也不能提前发物资。 */
record SupplyClock(int interval) {
	boolean due(int tick) {
		return tick > 0 && tick % interval == 0;
	}

	boolean central(int tick) {
		return due(tick) && tick / 200 > (tick - interval) / 200;
	}

	int seconds(int tick) {
		return (interval - tick % interval + 19) / 20;
	}
}
