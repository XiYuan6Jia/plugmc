package com.xiyuan.plugmc.newyear;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WishTreeTest {
	@Test void acceptsOnlyShortSingleLines() {
		assertFalse(WishTree.valid(null));
		assertFalse(WishTree.valid(" 　 "));
		assertFalse(WishTree.valid("a\nb"));
		assertFalse(WishTree.valid("§c"));
		assertFalse(WishTree.valid("a".repeat(81)));
		assertTrue(WishTree.valid("年".repeat(80)));
	}
}
