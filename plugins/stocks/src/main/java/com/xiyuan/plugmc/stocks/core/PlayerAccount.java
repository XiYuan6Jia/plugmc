package com.xiyuan.plugmc.stocks.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 玩家账户：在某公司的持仓、成交历史、待领分红。 */
public final class PlayerAccount {
	public String playerId = "";
	public String name = "";
	/** 每家公司一份持仓：code -> Stake。 */
	public Map<String, Stake> stakes = new LinkedHashMap<>();
	/** 最近成交（新→旧）。 */
	public List<TradeRecord> trades = new ArrayList<>();

	public PlayerAccount() {
	}

	public Stake stake(String code) {
		return stakes.computeIfAbsent(code, k -> {
			Stake s = new Stake(k);
			return s;
		});
	}
}
