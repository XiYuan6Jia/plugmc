package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BargainRulesTest {
	private ShopkeeperConfig.Bargain rules() {
		return new ShopkeeperConfig.Bargain(0.15, new BigDecimal("1200.00"), 4, 120, 256);
	}

	@Test
	void floorAndClampNeverLeaveSafeRange() {
		ShopkeeperConfig.Bargain rules = rules();
		assertEquals(new BigDecimal("10.20"), rules.floorFor(new BigDecimal("12.00")));
		assertEquals(new BigDecimal("10.20"), rules.clampOffer(new BigDecimal("1.00"), new BigDecimal("12.00")));
		assertEquals(new BigDecimal("12.00"), rules.clampOffer(new BigDecimal("999.00"), new BigDecimal("12.00")));
		assertNull(rules.clampOffer(BigDecimal.ZERO, new BigDecimal("12.00")));
		assertEquals(new BigDecimal("0.85"), rules.floorFor(new BigDecimal("1.00")));
	}

	@Test
	void parsesOfferAndClampsModelPrice() {
		ShopCatalogService.CatalogItem item = new ShopCatalogService.CatalogItem(
			"torch", "火把", "TORCH", new BigDecimal("1.00"), 256, List.of("火把"));
		ShopCatalogService catalog = new ShopCatalogService() {
			public List<CatalogItem> catalog() { return List.of(item); }
			public Optional<CatalogItem> find(String q) { return "火把".equals(q) ? Optional.of(item) : Optional.empty(); }
			public BargainResult bargainBuy(org.bukkit.entity.Player p, String id, int q, BigDecimal price) { throw new UnsupportedOperationException(); }
			public BigDecimal taxFor(BigDecimal subtotal) { return subtotal.multiply(new BigDecimal("0.03")); }
		};
		Brain.Parsed parsed = Brain.parse(
			"```json\n{\"reply\":\"好嘞\",\"offer\":{\"item\":\"火把\",\"quantity\":12,\"unitPrice\":0.01},\"memory\":[\"喜欢便宜货\"]}\n```",
			ShopkeeperConfigProbe.config(), catalog);
		assertNotNull(parsed);
		assertEquals("好嘞", parsed.reply());
		assertEquals("torch", parsed.offer().itemId());
		assertEquals(12, parsed.offer().quantity());
		assertEquals(new BigDecimal("0.85"), parsed.offer().unitPrice());
		assertEquals(List.of("喜欢便宜货"), Brain.memory(parsed.raw(), 3, 160));
	}

	@Test
	void parsesSellSideUsingBuyerPriceBounds() {
		ShopCatalogService.CatalogItem item = new ShopCatalogService.CatalogItem(
			"coal", "煤炭", "COAL", new BigDecimal("8.00"), 256, List.of("煤"));
		ShopCatalogService catalog = new ShopCatalogService() {
			public List<CatalogItem> catalog() { return List.of(item); }
			public Optional<CatalogItem> find(String q) { return "coal".equals(q) ? Optional.of(item) : Optional.empty(); }
			public BargainResult bargainBuy(org.bukkit.entity.Player p, String id, int q, BigDecimal price) { throw new UnsupportedOperationException(); }
			public BigDecimal taxFor(BigDecimal subtotal) { return subtotal.multiply(new BigDecimal("0.03")); }
		};
		Brain.Parsed parsed = Brain.parse(
			"{\"reply\":\"可以\",\"offer\":{\"side\":\"sell\",\"item\":\"coal\",\"quantity\":8,\"unitPrice\":99}}",
			ShopkeeperConfigProbe.config(), catalog, offer -> new BigDecimal[]{new BigDecimal("2.00"), new BigDecimal("4.00")});
		assertNotNull(parsed.offer());
		assertTrue(parsed.offer().playerSells());
		assertEquals(new BigDecimal("4.00"), parsed.offer().unitPrice());
		assertEquals(8, parsed.offer().quantity());
	}

	@Test
	void plainTextFallbackRecoversAgreedPriceAndQuantity() {
		ShopCatalogService.CatalogItem item = new ShopCatalogService.CatalogItem(
			"stone", "石头", "STONE", new BigDecimal("2.00"), 0, List.of("石头"));
		ShopCatalogService catalog = new ShopCatalogService() {
			public List<CatalogItem> catalog() { return List.of(item); }
			public Optional<CatalogItem> find(String q) { return "石头".equals(q) ? Optional.of(item) : Optional.empty(); }
			public BargainResult bargainBuy(org.bukkit.entity.Player p, String id, int q, BigDecimal price) { throw new UnsupportedOperationException(); }
			public BigDecimal taxFor(BigDecimal subtotal) { return subtotal.multiply(new BigDecimal("0.03")); }
		};
		Brain.Parsed p = Brain.plainFallback("好嘞，10个石头，单价1.62，另加3%税，你确认一下。", "行,我要10个石头", ShopkeeperConfigProbe.config(), catalog, offer -> new BigDecimal[]{new BigDecimal("1.62"), new BigDecimal("2.00")});
		assertNotNull(p); assertNotNull(p.offer()); assertEquals("stone", p.offer().itemId()); assertEquals(10, p.offer().quantity());
		assertEquals(new BigDecimal("1.62"), p.offer().unitPrice()); assertFalse(p.offer().playerSells());
		assertTrue(p.reply().contains("1.62"));
	}

	@Test
	void invalidJsonAndEmptyReplyRejected() {
		assertNull(Brain.parse("oops", ShopkeeperConfigProbe.config(), null));
		assertNull(Brain.parse("{\"reply\":\" \"}", ShopkeeperConfigProbe.config(), null));
	}

	@Test
	void mergedChatTriggersKeepLegacyEntry() {
		assertTrue(ShopkeeperPlugin.isTriggered("@npc 你好", "@npc"));
		assertTrue(ShopkeeperPlugin.isTriggered("@NPC", "@npc"));
		assertFalse(ShopkeeperPlugin.isTriggered("@npcabc 你好", "@npc"));
		assertTrue(ShopkeeperPlugin.isTriggered("@npc\t你好", "@npc"));
	}

	@Test
	void banterCleansLegacyJsonAndMarkdown() {
		assertEquals("你好呀", BanterText.clean("{\"reply\":\"你好呀\",\"offer\":null}"));
		assertEquals("一句吐槽", BanterText.clean("```\n一句吐槽\n```"));
		assertEquals("老板在呢", BanterText.clean("阿福：老板在呢"));
	}
}

/** 测试用默认配置（避免 Bukkit 运行时）。 */
class ShopkeeperConfigProbe {
	static ShopkeeperConfig config() {
		return new ShopkeeperConfig(
			new ShopkeeperConfig.Api("https://example/v2", "model", "", 0.5, 420, 30),
			new ShopkeeperConfig.Shopkeeper("阿福", "&e[阿福] &r", 6, 30, 20, 180, true, "", true, 16),
			new ShopkeeperConfig.Bargain(0.15, new BigDecimal("1200.00"), 4, 120, 256),
			new ShopkeeperConfig.Limits(3, 80, 20),
			new ShopkeeperConfig.Events(true),
			new ShopkeeperConfig.Chat("@npc", true, true),
			new ShopkeeperConfig.Welcome(true, "欢迎 {player}！我是「{name}」", false),
			new ShopkeeperConfig.Banter(true, true, true, 0.12, 45, 3, 300, 3, 80, true, "你是「{name}」，简短回应。") ,
			new ShopkeeperConfig.Shop(true, "shopkeeper:afu", true, new BigDecimal("800.00"), java.util.List.of("torch:64", "coal:32")),
			new ShopkeeperConfig.Weekly(true, 24, 1.15, 0.85, 0.55, 0.30, 1600)
		);
	}
}
