package com.xiyuan.plugmc.arcade;

import java.util.UUID;
import org.bukkit.World;

/** Main thread only. Waiting rooms do not replace a survival profile. */
public interface ArcadeService {
	boolean playing(UUID id);
	boolean isInstance(World world);
	void register(Game game);
}
