package com.xiyuan.plugmc.bulletin;

import com.xiyuan.plugmc.newyear.FestivalInfo;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 可选依赖隔离到此类。未安装跨年插件时，公告和其他专题仍可工作。 */
final class FestivalLink {
	private static FestivalInfo api() { return Bukkit.getServicesManager().load(FestivalInfo.class); }

	static long time(boolean start, long fallback) {
		var info = api();
		return info == null ? fallback : start ? info.start() : info.end();
	}

	static long midnightEnd() {
		var info = api();
		return info == null ? Long.MAX_VALUE : info.midnightEnd();
	}

	static boolean available(String route) {
		var info = api();
		return info != null && (!"koi".equals(route) || info.koiAvailable()) && (!"music".equals(route) || info.musicAvailable());
	}

	static Map<String, String> details(Player p) {
		var info = api();
		return info == null ? Map.of() : info.details(p);
	}

	static Set<UUID> players() {
		var info = api();
		return info == null ? Set.of() : info.participants();
	}
}
