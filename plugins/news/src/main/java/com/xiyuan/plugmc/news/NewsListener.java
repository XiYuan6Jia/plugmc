package com.xiyuan.plugmc.news;

import org.bukkit.GameMode;
import org.bukkit.block.BlockState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.inventory.ItemStack;

/**
 * 只读统计监听器：不修改、不取消任何事件，即使统计代码出错也不影响玩家正常挖掘与收获。
 *
 * <p>矿物：玩家用生存模式挖掉矿石方块，按矿石方块本身计数（精准采集也算，破坏附属方块不算）。</p>
 * <p>农作物：右键收获（甜浆果丛、发光浆果藤）由 PlayerHarvestBlockEvent 的实际收获产物计数；
 * 直接破坏作物方块（包括成熟的甜浆果丛）由 BlockDropItemEvent 的实际掉落计数。
 * Paper 不会为破坏方块额外触发 PlayerHarvestBlockEvent，两个事件不会对同一次收获重复计数。</p>
 */
final class NewsListener implements Listener {
	private final NewsPlugin plugin;

	NewsListener(NewsPlugin plugin) {
		this.plugin = plugin;
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBreak(BlockBreakEvent event) {
		if (!eligible(event.getPlayer())) {
			return;
		}
		try {
			var material = event.getBlock().getType();
			if (NewsCatalog.isMineral(material)) {
				plugin.recordMineral(material.name(), 1);
			}
		} catch (RuntimeException exception) {
			plugin.reportListenerError("BlockBreakEvent", exception);
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onHarvest(PlayerHarvestBlockEvent event) {
		if (!eligible(event.getPlayer())) {
			return;
		}
		try {
			recordDrops(event.getItemsHarvested());
		} catch (RuntimeException exception) {
			plugin.reportListenerError("PlayerHarvestBlockEvent", exception);
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onDrops(BlockDropItemEvent event) {
		if (!eligible(event.getPlayer())) {
			return;
		}
		try {
			BlockState state = event.getBlockState();
			if (state == null || !NewsCatalog.isCropBlock(state.getType())) {
				return;
			}
			for (var item : event.getItems()) {
				recordDrop(item.getItemStack());
			}
		} catch (RuntimeException exception) {
			plugin.reportListenerError("BlockDropItemEvent", exception);
		}
	}

	private static boolean eligible(org.bukkit.entity.Player player) {
		return !com.xiyuan.plugmc.ui.ArcadeGuard.active(player) && player.getGameMode() == GameMode.SURVIVAL;
	}

	private void recordDrops(java.util.List<ItemStack> drops) {
		for (ItemStack item : drops) {
			recordDrop(item);
		}
	}

	private void recordDrop(ItemStack item) {
		if (item == null || item.getType().isAir() || !NewsCatalog.isCropProduce(item.getType())) {
			return;
		}
		plugin.recordCrop(item.getType().name(), item.getAmount());
	}
}
