package com.xiyuan.plugmc.cloudmachine.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 工坊维度的唯一几何来源：每边 chunkSide 个区块，共 chunkSide×chunkSide 个区块。
 * <p>边界/区块范围/生成门控/票据/扫描全部从这里推导，禁止再各自用 floorDiv(±radius,16) 估算。
 * 以 chunkSide=4 为例：区块坐标 -2..1（每轴 4 个），方块坐标 -32..31，
 * 世界边界 center=(0,0)、size=64，边界为 [-32,32)（min 含，max 不含），
 * 恰好覆盖 4×4 个区块、64×64 格。</p>
 */
public final class WorkshopGeometry {
	public static final int CHUNK_BLOCKS = 16;
	public static final int DEFAULT_CHUNK_SIDE = 4;
	public static final int MIN_CHUNK_SIDE = 1;
	public static final int MAX_CHUNK_SIDE = 64;

	/** 一个区块坐标（与 Bukkit/World 无依赖，可纯 Java 单测）。 */
	public record ChunkPos(int x, int z) {}

	private final int chunkSide;
	private final int minChunkX;
	private final int maxChunkX;
	private final int minBlockX;
	private final int maxBlockX;
	private final int blockSide;
	private final double borderCenterX;
	private final double borderSize;
	private final List<ChunkPos> chunks;

	private WorkshopGeometry(int chunkSide) {
		this.chunkSide = chunkSide;
		// floorDiv(-side, 2)：4→-2，3→-2（取含端点的对称区间 -2..0），5→-3。
		this.minChunkX = Math.floorDiv(-chunkSide, 2);
		this.maxChunkX = minChunkX + chunkSide - 1;
		this.minBlockX = minChunkX * CHUNK_BLOCKS;
		this.maxBlockX = maxChunkX * CHUNK_BLOCKS + (CHUNK_BLOCKS - 1);
		this.blockSide = Math.multiplyExact(chunkSide, CHUNK_BLOCKS);
		// 世界边界半开区间 [minBlock, maxBlockExclusive)，center=(min+maxExclusive)/2。
		// 偶数边长时为整数区块边界；4×4 即 center=0、size=64、范围 [-32,32)。
		this.borderCenterX = (minBlockX + (maxBlockX + 1)) / 2.0;
		this.borderSize = blockSide;
		List<ChunkPos> list = new ArrayList<>(chunkSide * chunkSide);
		for (int cx = minChunkX; cx <= maxChunkX; cx++) {
			for (int cz = minChunkX; cz <= maxChunkX; cz++) list.add(new ChunkPos(cx, cz));
		}
		this.chunks = Collections.unmodifiableList(list);
	}

	public static WorkshopGeometry ofChunkSide(int chunkSide) {
		validateChunkSide(chunkSide);
		return new WorkshopGeometry(chunkSide);
	}

	public static WorkshopGeometry defaults() { return ofChunkSide(DEFAULT_CHUNK_SIDE); }

	/** 严格解析配置里的每边区块数：必须是合理范围内的正整数（或数字字符串），不接受旧 size 的半径语义。 */
	public static int parseChunkSide(Object raw) {
		if (raw == null || raw instanceof Boolean) throw new IllegalArgumentException("workshop.flat.chunk-side 必须是正整数");
		String text = String.valueOf(raw).trim();
		int value;
		try { value = Integer.parseInt(text); } catch (NumberFormatException e) { throw new IllegalArgumentException("workshop.flat.chunk-side 必须是正整数：" + raw); }
		validateChunkSide(value);
		return value;
	}

	public static WorkshopGeometry fromConfig(Object raw) { return ofChunkSide(parseChunkSide(raw)); }

	public static void validateChunkSide(int chunkSide) {
		if (chunkSide < MIN_CHUNK_SIDE || chunkSide > MAX_CHUNK_SIDE) {
			throw new IllegalArgumentException("workshop.flat.chunk-side 必须在 " + MIN_CHUNK_SIDE + ".." + MAX_CHUNK_SIDE + " 之间：" + chunkSide);
		}
	}

	public int chunkSide() { return chunkSide; }
	public int blockSide() { return blockSide; }
	public int chunkCount() { return chunkSide * chunkSide; }
	public int minChunkX() { return minChunkX; }
	public int maxChunkX() { return maxChunkX; }
	public int minChunkZ() { return minChunkX; }
	public int maxChunkZ() { return maxChunkX; }
	public int minBlockX() { return minBlockX; }
	public int maxBlockX() { return maxBlockX; }
	public int minBlockZ() { return minBlockX; }
	public int maxBlockZ() { return maxBlockX; }
	/** 世界边界中心（X 与 Z 相同）。偶数边长时落在区块边界上；4×4 为 0。 */
	public double borderCenterX() { return borderCenterX; }
	public double borderCenterZ() { return borderCenterX; }
	/** WorldBorder#setSize 用的边长（格）。 */
	public double borderSize() { return borderSize; }
	/** 世界边界 min（含）。 */
	public double borderMinX() { return borderCenterX - borderSize / 2.0; }
	public double borderMinZ() { return borderCenterX - borderSize / 2.0; }
	/** 世界边界 max（不含）：边界覆盖 [min, maxExclusive)。 */
	public double borderMaxExclusiveX() { return borderCenterX + borderSize / 2.0; }
	public double borderMaxExclusiveZ() { return borderCenterX + borderSize / 2.0; }

	public List<ChunkPos> chunks() { return chunks; }

	public boolean containsChunk(int chunkX, int chunkZ) {
		return chunkX >= minChunkX && chunkX <= maxChunkX && chunkZ >= minChunkX && chunkZ <= maxChunkX;
	}

	/** 方块坐标（含端点）；注意 x=maxBlockX 在界内，x=maxBlockX+1 在界外。 */
	public boolean containsBlock(int blockX, int blockZ) {
		return blockX >= minBlockX && blockX <= maxBlockX && blockZ >= minBlockX && blockZ <= maxBlockX;
	}

	/** 与 Bukkit WorldBorder#isWithinBounds 一致：min <= x < maxExclusive。 */
	public boolean containsBorderPoint(double x, double z) {
		return x >= borderMinX() && x < borderMaxExclusiveX() && z >= borderMinZ() && z < borderMaxExclusiveZ();
	}

	@Override public boolean equals(Object o) { return o instanceof WorkshopGeometry other && other.chunkSide == chunkSide; }
	@Override public int hashCode() { return Integer.hashCode(chunkSide); }
	@Override public String toString() { return "WorkshopGeometry[" + chunkSide + "x" + chunkSide + " chunks, " + blockSide + "x" + blockSide + " blocks, chunks " + minChunkX + ".." + maxChunkX + "]"; }
}
