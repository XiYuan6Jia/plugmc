package com.xiyuan.plugmc.cloudmachine.verify;

import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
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

	/** 使用统一工坊几何扫描：恰好 geometry.chunkCount() 个区块、方块范围 [minBlock, maxBlock] 含端点。 */
	public static Scan scan(World world, WorkshopGeometry geometry) {
		Map<String, Long> items = new LinkedHashMap<>();
		Map<String, Long> entities = new LinkedHashMap<>();
		int containers = 0;
		int entitiesScanned = 0;
		int sampledChunks = 0;
		if (world == null) return new Scan(items, entities, 0, 0, 0);
		if (geometry == null) throw new IllegalArgumentException("geometry 不能为空");
		// 按几何枚举区块坐标，每个区块只扫一次（绝不跨出 4×4 范围，也不重复计数）。
		for (WorkshopGeometry.ChunkPos pos : geometry.chunks()) {
			Chunk chunk = world.getChunkAt(pos.x(), pos.z());
			sampledChunks++;
			for (BlockState state : chunk.getTileEntities()) {
				int x = state.getX(), z = state.getZ();
				if (!geometry.containsBlock(x, z)) continue;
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
				if (!geometry.containsBlock(loc.getBlockX(), loc.getBlockZ())) continue;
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
