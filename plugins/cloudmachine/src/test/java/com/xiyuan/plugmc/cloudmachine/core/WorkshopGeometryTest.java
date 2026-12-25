package com.xiyuan.plugmc.cloudmachine.core;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 4×4 区块几何：16 区块、64×64 格、边界 [-32,32)、区块 -2..1，以及半开边界 off-by-one。 */
class WorkshopGeometryTest {
	@Test
	void defaultIsExactlyFourByFourChunksAnd16Chunks() {
		WorkshopGeometry g = WorkshopGeometry.defaults();
		assertEquals(4, WorkshopGeometry.DEFAULT_CHUNK_SIDE);
		assertEquals(4, g.chunkSide());
		assertEquals(16, g.chunkCount());
		assertEquals(64, g.blockSide());
		assertEquals(16, g.chunks().size());
		assertEquals(16, new HashSet<>(g.chunks()).size(), "几何给出的区块不能重复");
	}

	@Test
	void chunkRangeIsFourColumnsEachAxis() {
		WorkshopGeometry g = WorkshopGeometry.defaults();
		assertEquals(-2, g.minChunkX());
		assertEquals(1, g.maxChunkX());
		assertEquals(-2, g.minChunkZ());
		assertEquals(1, g.maxChunkZ());
		assertEquals(4, g.maxChunkX() - g.minChunkX() + 1);
		assertEquals(4, g.maxChunkZ() - g.minChunkZ() + 1);
		Set<WorkshopGeometry.ChunkPos> expected = new HashSet<>();
		for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 1; cz++) expected.add(new WorkshopGeometry.ChunkPos(cx, cz));
		assertEquals(expected, new HashSet<>(g.chunks()));
	}

	@Test
	void blockRangeAndBorderAlignToTheSame64By64Square() {
		WorkshopGeometry g = WorkshopGeometry.defaults();
		assertEquals(-32, g.minBlockX());
		assertEquals(31, g.maxBlockX());
		assertEquals(-32, g.minBlockZ());
		assertEquals(31, g.maxBlockZ());
		assertEquals(64, g.maxBlockX() - g.minBlockX() + 1);
		assertEquals(64, g.maxBlockZ() - g.minBlockZ() + 1);
		assertEquals(0.0, g.borderCenterX());
		assertEquals(0.0, g.borderCenterZ());
		assertEquals(64.0, g.borderSize());
		assertEquals(-32.0, g.borderMinX());
		assertEquals(32.0, g.borderMaxExclusiveX());
		assertEquals(-32.0, g.borderMinZ());
		assertEquals(32.0, g.borderMaxExclusiveZ());
		// 每个区块的外接范围都落在世界边界的 [min,max) 内，恰好 4×4 列。
		for (WorkshopGeometry.ChunkPos pos : g.chunks()) {
			double chunkMinX = pos.x() * 16.0;
			double chunkMaxX = chunkMinX + 16.0;
			assertTrue(chunkMinX >= g.borderMinX() && chunkMaxX <= g.borderMaxExclusiveX(), pos.toString());
			assertTrue(pos.z() * 16.0 >= g.borderMinZ() && pos.z() * 16.0 + 16.0 <= g.borderMaxExclusiveZ(), pos.toString());
		}
	}

	@Test
	void borderAndChunkBoundsRejectTheTwentyFifthAndTwentySixthChunk() {
		WorkshopGeometry g = WorkshopGeometry.defaults();
		assertTrue(g.containsChunk(-2, -2));
		assertTrue(g.containsChunk(1, 1));
		assertTrue(g.containsChunk(-2, 1));
		assertTrue(g.containsChunk(1, -2));
		assertFalse(g.containsChunk(2, 0), "+x 第 5 列不能在界内");
		assertFalse(g.containsChunk(0, 2), "+z 第 5 行不能在界内");
		assertFalse(g.containsChunk(-3, 0), "-x 第 5 列不能在界内");
		assertFalse(g.containsChunk(0, -3), "-z 第 5 行不能在界内");
		assertTrue(g.containsBlock(-32, -32));
		assertTrue(g.containsBlock(31, 31));
		assertFalse(g.containsBlock(32, 0), "32 格（x=32）属于下一区块，必须拒绝");
		assertFalse(g.containsBlock(0, 32));
		assertFalse(g.containsBlock(-33, 0), "-33 在界外");
		assertTrue(g.containsBorderPoint(-32.0, -32.0), "WorldBorder 最小边界含");
		assertTrue(g.containsBorderPoint(31.999, 31.999));
		assertFalse(g.containsBorderPoint(32.0, 0.0), "WorldBorder 最大边界不含：32 已在第 5 区块");
		assertFalse(g.containsBorderPoint(0.0, 32.0));
		assertFalse(g.containsBorderPoint(-32.001, 0.0));
	}

	@Test
	void oldCenterHalfAndRadiusSemanticsWouldCoverExtraChunks() {
		// 审计复核：若错误使用 center=0.5 + size=64，边界为 [-31.5,32.5)，覆盖 5 个区块列；新几何必须是整数边界。
		double wrongMin = 0.5 - 64 / 2.0;
		double wrongMaxExclusive = 0.5 + 64 / 2.0;
		assertEquals(-31.5, wrongMin);
		assertEquals(32.5, wrongMaxExclusive);
		assertTrue(wrongMin > -32.0, "center 0.5 会漏掉 -32 那半格并跨入 -3 区块一侧的边界外");
		assertTrue(wrongMaxExclusive > 32.0, "center 0.5 会进入 chunk 2");
		WorkshopGeometry g = WorkshopGeometry.defaults();
		assertEquals(0.0, g.borderMinX() - g.minBlockX());
		assertEquals(g.maxBlockX() + 1, (int) g.borderMaxExclusiveX());
	}

	@Test
	void nonFourExplicitSidesStillDeriveConsistentChunkBounds() {
		for (int side : new int[] {1, 2, 3, 5, 7, 8, 16, 64}) {
			WorkshopGeometry g = WorkshopGeometry.ofChunkSide(side);
			assertEquals(side, g.chunkSide());
			assertEquals(side * side, g.chunkCount());
			assertEquals(side * side, g.chunks().size());
			assertEquals(side * 16, g.blockSide());
			assertEquals(side, g.maxChunkX() - g.minChunkX() + 1);
			assertEquals(side, g.maxChunkZ() - g.minChunkZ() + 1);
			assertEquals(g.chunkSide() * 16, g.borderSize());
			assertEquals(side * side * 16 * 16, (int) (g.borderSize() * g.borderSize()));
			assertEquals(g.borderMinX() + g.borderSize(), g.borderMaxExclusiveX());
			assertEquals(g.borderMinX() / 16.0, Math.rint(g.borderMinX() / 16.0), "边界必须对齐区块边界");
			assertEquals(g.borderMaxExclusiveX() / 16.0, Math.rint(g.borderMaxExclusiveX() / 16.0), "边界必须对齐区块边界");
			for (WorkshopGeometry.ChunkPos pos : g.chunks()) {
				assertTrue(g.containsChunk(pos.x(), pos.z()));
				assertTrue(g.containsBorderPoint(pos.x() * 16.0, pos.z() * 16.0));
				assertTrue(g.containsBorderPoint(pos.x() * 16.0 + 15.999, pos.z() * 16.0 + 15.999));
			}
			assertFalse(g.containsChunk(g.maxChunkX() + 1, g.minChunkZ()));
			assertFalse(g.containsChunk(g.minChunkX(), g.maxChunkZ() + 1));
		}
		assertEquals(-2, WorkshopGeometry.ofChunkSide(3).minChunkX());
		assertEquals(0, WorkshopGeometry.ofChunkSide(3).maxChunkX());
		assertEquals(-3, WorkshopGeometry.ofChunkSide(5).minChunkX());
		assertEquals(1, WorkshopGeometry.ofChunkSide(5).maxChunkX());
	}

	@Test
	void rejectsOutOfRangeNonPositiveAndNonIntegerSides() {
		for (int invalid : new int[] {0, -1, -4, 65, 128, 1000, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
			assertThrows(IllegalArgumentException.class, () -> WorkshopGeometry.ofChunkSide(invalid), String.valueOf(invalid));
		}
		for (Object invalid : new Object[] {null, true, "", "  ", "4.0", "abc", "-4", "0", "65", "1e2", 4.5, -2, 128}) {
			assertThrows(IllegalArgumentException.class, () -> WorkshopGeometry.parseChunkSide(invalid), String.valueOf(invalid));
		}
		assertEquals(4, WorkshopGeometry.parseChunkSide(4));
		assertEquals(4, WorkshopGeometry.parseChunkSide("4"));
		assertEquals(8, WorkshopGeometry.parseChunkSide(" 8 "));
		assertEquals(64, WorkshopGeometry.parseChunkSide(64));
		assertEquals(1, WorkshopGeometry.parseChunkSide(1));
	}
}
