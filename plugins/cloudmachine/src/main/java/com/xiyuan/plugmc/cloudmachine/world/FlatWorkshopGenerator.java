package com.xiyuan.plugmc.cloudmachine.world;

import com.xiyuan.plugmc.cloudmachine.core.WorkshopGeometry;
import org.bukkit.block.Biome;
import org.bukkit.Material;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;

import java.util.List;
import java.util.Random;

/**
 * 纯平坦工坊：只有 y=surfaceY 草地和下方基岩/石头平台，没有天然矿脉、结构、装饰或洞穴。
 * 只对 WorkshopGeometry 允许的 chunk 生成平台；其余 chunk 完全不写方块，保持空气。
 */
public final class FlatWorkshopGenerator extends ChunkGenerator {
	private final int surfaceY;
	private final WorkshopGeometry geometry;

	public FlatWorkshopGenerator(int surfaceY, WorkshopGeometry geometry) {
		if (geometry == null) throw new IllegalArgumentException("geometry 不能为空");
		this.surfaceY = surfaceY;
		this.geometry = geometry;
	}
	public int surfaceY() { return surfaceY; }
	public WorkshopGeometry geometry() { return geometry; }

	@Override
	public void generateNoise(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
		// 边界外不生成平台（空气/void）；平台严格限制在 geometry 的区块范围内。
		if (!geometry.containsChunk(chunkX, chunkZ)) return;
		int minY = Math.max(data.getMinHeight(), surfaceY - 8);
		for (int y = minY; y <= surfaceY; y++) {
			Material m = y == surfaceY ? Material.GRASS_BLOCK : (y == minY ? Material.BEDROCK : Material.STONE);
			data.setRegion(0, y, 0, 16, y + 1, 16, m);
		}
	}

	@Override public void generateSurface(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {}
	@Override public void generateCaves(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {}
	@Override public boolean shouldGenerateNoise() { return true; }
	@Override public boolean shouldGenerateSurface() { return false; }
	@Override public boolean shouldGenerateCaves() { return false; }
	@Override public boolean shouldGenerateDecorations() { return false; }
	@Override public boolean shouldGenerateMobs() { return false; }
	@Override public boolean shouldGenerateStructures() { return false; }

	@Override
	public BiomeProvider getDefaultBiomeProvider(WorldInfo info) {
		return new FixedBiomeProvider();
	}

	public static final class FixedBiomeProvider extends BiomeProvider {
		@Override public Biome getBiome(WorldInfo info, int x, int y, int z) { return Biome.PLAINS; }
		@Override public List<Biome> getBiomes(WorldInfo info) { return List.of(Biome.PLAINS); }
	}
}
