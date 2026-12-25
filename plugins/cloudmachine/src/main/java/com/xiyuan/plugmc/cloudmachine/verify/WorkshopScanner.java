package com.xiyuan.plugmc.cloudmachine.verify;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 只读封闭系统扫描器：统计工坊边界内所有容器/实体携带的物品、实体计数和容器数。
 * 初始和最终扫描使用同一套口径，交给 VerificationLedger 做差，预藏物品不会被计成产出。
 */
public final class WorkshopScanner {
	public record Scan(Map<String, Long> items, Map<String, Long> entities, int containers, int entitiesScanned, int sampledChunks) {}

	private WorkshopScanner() {}

	public static Scan scan(World world, int centerX, int centerZ, int radiusBlocks) {
		Map<String, Long> items = new LinkedHashMap<>();
		Map<String, Long> entities = new LinkedHashMap<>();
		int containers = 0;
		int entitiesScanned = 0;
		int sampledChunks = 0;
		if (world == null || radiusBlocks < 0) return new Scan(items, entities, 0, 0, 0);
		int minChunkX = Math.floorDiv(centerX - radiusBlocks, 16);
		int maxChunkX = Math.floorDiv(centerX + radiusBlocks, 16);
		int minChunkZ = Math.floorDiv(centerZ - radiusBlocks, 16);
		int maxChunkZ = Math.floorDiv(centerZ + radiusBlocks, 16);
		for (int cx = minChunkX; cx <= maxChunkX; cx++) {
			for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
				Chunk chunk = world.getChunkAt(cx, cz);
				sampledChunks++;
				for (BlockState state : chunk.getTileEntities()) {
					int x = state.getX(), z = state.getZ();
					if (Math.abs(x - centerX) > radiusBlocks || Math.abs(z - centerZ) > radiusBlocks) continue;
					if (!(state instanceof InventoryHolder holder)) continue;
					if (state instanceof org.bukkit.block.Chest chest && chest.getBlockData() instanceof org.bukkit.block.data.type.Chest data && data.getType() == org.bukkit.block.data.type.Chest.Type.RIGHT) continue;
					Inventory inv = inventory(holder);
					if (inv == null) continue;
					containers++;
					addInventory(items, inv);
				}
				for (Entity entity : chunk.getEntities()) {
					if (entity instanceof Player || !entity.isValid()) continue;
					Location loc = entity.getLocation();
					if (loc.getWorld() == null || !loc.getWorld().equals(world)) continue;
					if (Math.abs(loc.getBlockX() - centerX) > radiusBlocks || Math.abs(loc.getBlockZ() - centerZ) > radiusBlocks) continue;
					entitiesScanned++;
					entities.merge(entity.getType().name(), 1L, Long::sum);
					if (entity instanceof Item item) addStack(items, item.getItemStack());
					if (entity instanceof InventoryHolder holder) {
						Inventory inv = inventory(holder);
						if (inv != null) { containers++; addInventory(items, inv); }
					}
					if (entity instanceof ItemFrame frame) addStack(items, frame.getItem());
					if (entity instanceof LivingEntity living) {
						for (ItemStack stack : living.getEquipment().getArmorContents()) addStack(items, stack);
						addStack(items, living.getEquipment().getItemInMainHand());
						addStack(items, living.getEquipment().getItemInOffHand());
					}
				}
			}
		}
		return new Scan(items, entities, containers, entitiesScanned, sampledChunks);
	}

	private static Inventory inventory(InventoryHolder holder) {
		try { return holder.getInventory(); } catch (RuntimeException e) { return null; }
	}

	private static void addInventory(Map<String, Long> items, Inventory inv) {
		ItemStack[] contents;
		try { contents = inv.getContents(); } catch (RuntimeException e) { return; }
		if (contents == null) return;
		for (ItemStack stack : contents) addStack(items, stack);
	}

	private static void addStack(Map<String, Long> items, ItemStack stack) {
		if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) return;
		items.merge(stack.getType().name(), (long) stack.getAmount(), Long::sum);
	}
}
