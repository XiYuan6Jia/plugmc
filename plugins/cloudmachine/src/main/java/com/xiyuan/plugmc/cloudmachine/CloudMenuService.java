package com.xiyuan.plugmc.cloudmachine;

import org.bukkit.entity.Player;

/** 供 server-menu 通过 ServicesManager 打开云端机器主界面。 */
public interface CloudMenuService {
	void openMain(Player player);
}
