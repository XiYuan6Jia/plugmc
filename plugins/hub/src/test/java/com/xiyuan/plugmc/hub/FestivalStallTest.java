package com.xiyuan.plugmc.hub;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;

import static com.xiyuan.plugmc.hub.FestivalStall.*;
import static org.junit.jupiter.api.Assertions.*;

class FestivalStallTest {
	@Test
	void onlyShopkeepersOpenStoresAndBothCountersMatch() {
		var counts = new EnumMap<FestivalStall, Integer>(FestivalStall.class);
		for (var guest : FestivalCrowd.layout()) {
			var shop = vendor(guest.x(), guest.z());
			if (shop == null) continue;
			assertEquals(0, guest.height());
			assertEquals(0, guest.range());
			counts.merge(shop, 1, Integer::sum);
			if (guest.x() > 38) continue;
			for (int side : new int[]{-2, 2})
				assertSame(shop, counter(guest.x(), 1, guest.z() + side));
		}
		assertEquals(java.util.Map.of(FLOWERS, 3, TEA, 3, CAKE, 2, CANDY, 2), counts);
		assertSame(TEA, counter(53, 2, 18));
		assertSame(FLOWERS, counter(101, 1, 20));
		assertNull(counter(25, 0, -12));
		assertNull(counter(25, 4, -12));
		assertNull(counter(0, 1, 0));
	}
}
