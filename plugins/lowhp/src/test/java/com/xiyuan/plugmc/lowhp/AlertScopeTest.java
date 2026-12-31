package com.xiyuan.plugmc.lowhp;

import org.bukkit.GameMode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AlertScopeTest {
	@Test void onlyVanillaSurvivalWithoutGameSession() {
		for (String key : new String[]{"minecraft:overworld","minecraft:the_nether","minecraft:the_end"}) {
			assertTrue(AlertService.eligible(GameMode.SURVIVAL, key, false));
			assertFalse(AlertService.eligible(GameMode.SURVIVAL, key, true));
			for (var mode : GameMode.values()) if (mode != GameMode.SURVIVAL)
				assertFalse(AlertService.eligible(mode, key, false));
		}
		for (String key : new String[]{"plugmc:mega","minecraft:hub","minecraft:arcade_1","minecraft:cloud"})
			assertFalse(AlertService.eligible(GameMode.SURVIVAL, key, false));
	}
}
