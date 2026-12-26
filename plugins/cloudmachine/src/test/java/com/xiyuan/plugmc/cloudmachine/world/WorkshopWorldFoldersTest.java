package com.xiyuan.plugmc.cloudmachine.world;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Paper 26.3 维度目录解析：存档在 <level>/dimensions/minecraft/<world>，不是 world container 直接子目录。 */
class WorkshopWorldFoldersTest {
	private static final String WS = "cloudmachine_ws_workshop_4";
	private static final String ARCHIVE = "cloudmachine_archive_workshop_4";

	@Test
	void paperDimensionLayoutIsThePrimaryLocation(@TempDir Path root) throws IOException {
		Path level = root.resolve("world");
		WorkshopWorldFolders folders = new WorkshopWorldFolders(root, level);
		Path dir = folders.dimensionDir(WS);
		assertEquals(level.resolve("dimensions/minecraft").resolve(WS), dir);
		assertEquals(dir, folders.targetDir(WS));
		assertTrue(folders.existing(WS).isEmpty(), "还没有存档时不能误判存在");
		Files.createDirectories(dir.resolve("region"));
		assertEquals(dir, folders.existing(WS).orElseThrow(), "必须找到 Paper 26.3 实际维度目录");
		assertFalse(Files.exists(root.resolve(WS)), "旧直接子目录不是当前 Paper 布局");
	}

	@Test
	void legacyDirectChildIsStillFoundAfterPaperLocation(@TempDir Path root) throws IOException {
		Path level = root.resolve("world");
		WorkshopWorldFolders folders = new WorkshopWorldFolders(root, level);
		Path legacy = root.resolve(WS);
		Files.createDirectories(legacy);
		assertEquals(legacy, folders.existing(WS).orElseThrow());
		assertEquals(List.of(folders.dimensionDir(WS), legacy), folders.candidates(WS));
		Files.createDirectories(folders.dimensionDir(WS));
		assertEquals(folders.dimensionDir(WS), folders.existing(WS).orElseThrow(), "两种都存在时优先当前布局");
	}

	@Test
	void archiveTargetIsInsidePaperDimensionsMinecraft(@TempDir Path root) {
		WorkshopWorldFolders folders = new WorkshopWorldFolders(root, root.resolve("world"));
		Path target = folders.targetDir(ARCHIVE);
		assertEquals(root.resolve("world/dimensions/minecraft").resolve(ARCHIVE), target);
		assertEquals(root.resolve("world/dimensions/minecraft"), target.getParent());
	}

	@Test
	void unsafeOrPrefixConfusedNamesHaveNoCandidatePath(@TempDir Path root) {
		WorkshopWorldFolders folders = new WorkshopWorldFolders(root, root.resolve("world"));
		for (String bad : new String[] { null, "", "../world", "cloudmachine_ws_../../x", "abc", "UPPER_CASE", "has space", "a/b" }) {
			assertFalse(folders.isSafeName(bad), String.valueOf(bad));
			assertTrue(folders.candidates(bad).isEmpty(), String.valueOf(bad));
		}
		assertThrows(IllegalArgumentException.class, () -> folders.dimensionDir("../escape"));
		assertThrows(IllegalArgumentException.class, () -> folders.legacyDir("x/y"));
	}
}
