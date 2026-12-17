package com.xiyuan.plugmc.news;

import org.bukkit.Material;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 新闻统计的矿物 / 农作物口径。
 * 矿物按被玩家挖掉的矿石方块种类计数；农作物按实际收获的产物计数。
 */
public final class NewsCatalog {
	private static final Map<Material, String> MINERALS = new EnumMap<>(Material.class);
	private static final Map<Material, String> CROPS = new EnumMap<>(Material.class);
	private static final Set<Material> CROP_BLOCKS = EnumSet.of(
		Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS,
		Material.PUMPKIN, Material.MELON, Material.SUGAR_CANE, Material.BAMBOO,
		Material.KELP, Material.KELP_PLANT, Material.COCOA, Material.NETHER_WART,
		Material.CHORUS_PLANT, Material.CHORUS_FLOWER, Material.SWEET_BERRY_BUSH,
		Material.CAVE_VINES, Material.CAVE_VINES_PLANT, Material.TORCHFLOWER,
		Material.TORCHFLOWER_CROP, Material.PITCHER_CROP, Material.PITCHER_PLANT,
		Material.CACTUS, Material.CACTUS_FLOWER
	);

	static {
		mineral(Material.COAL_ORE, "煤矿石");
		mineral(Material.DEEPSLATE_COAL_ORE, "深层煤矿石");
		mineral(Material.COPPER_ORE, "铜矿石");
		mineral(Material.DEEPSLATE_COPPER_ORE, "深层铜矿石");
		mineral(Material.IRON_ORE, "铁矿石");
		mineral(Material.DEEPSLATE_IRON_ORE, "深层铁矿石");
		mineral(Material.GOLD_ORE, "金矿石");
		mineral(Material.DEEPSLATE_GOLD_ORE, "深层金矿石");
		mineral(Material.NETHER_GOLD_ORE, "下界金矿石");
		mineral(Material.REDSTONE_ORE, "红石矿石");
		mineral(Material.DEEPSLATE_REDSTONE_ORE, "深层红石矿石");
		mineral(Material.LAPIS_ORE, "青金石矿石");
		mineral(Material.DEEPSLATE_LAPIS_ORE, "深层青金石矿石");
		mineral(Material.DIAMOND_ORE, "钻石矿石");
		mineral(Material.DEEPSLATE_DIAMOND_ORE, "深层钻石矿石");
		mineral(Material.EMERALD_ORE, "绿宝石矿石");
		mineral(Material.DEEPSLATE_EMERALD_ORE, "深层绿宝石矿石");
		mineral(Material.NETHER_QUARTZ_ORE, "下界石英矿石");
		mineral(Material.ANCIENT_DEBRIS, "远古残骸");
		// 26.3 硫磺洞穴的新矿物方块。
		mineral(Material.SULFUR, "硫磺");
		mineral(Material.CINNABAR, "朱砂");
		mineral(Material.POTENT_SULFUR, "烈性硫磺");

		crop(Material.WHEAT, "小麦");
		crop(Material.CARROT, "胡萝卜");
		crop(Material.POTATO, "马铃薯");
		crop(Material.BEETROOT, "甜菜根");
		crop(Material.MELON_SLICE, "西瓜片");
		crop(Material.PUMPKIN, "南瓜");
		crop(Material.SUGAR_CANE, "甘蔗");
		crop(Material.BAMBOO, "竹子");
		crop(Material.KELP, "海带");
		crop(Material.COCOA_BEANS, "可可豆");
		crop(Material.NETHER_WART, "下界疣");
		crop(Material.CHORUS_FRUIT, "紫颂果");
		crop(Material.SWEET_BERRIES, "甜浆果");
		crop(Material.GLOW_BERRIES, "发光浆果");
		crop(Material.TORCHFLOWER, "火把花");
		crop(Material.PITCHER_PLANT, "瓶子草");
		crop(Material.PITCHER_POD, "瓶子草荚果");
		crop(Material.CACTUS, "仙人掌");
		crop(Material.CACTUS_FLOWER, "仙人掌花");
	}

	private NewsCatalog() {
	}

	private static void mineral(Material material, String label) {
		MINERALS.put(material, label);
	}

	private static void crop(Material material, String label) {
		CROPS.put(material, label);
	}

	public static boolean isMineral(Material material) {
		return material != null && MINERALS.containsKey(material);
	}

	public static boolean isCropProduce(Material material) {
		return material != null && CROPS.containsKey(material);
	}

	/** 收获后可能掉落 {@link #crops()} 中产物的作物方块。 */
	public static boolean isCropBlock(Material material) {
		return material != null && CROP_BLOCKS.contains(material);
	}

	public static String mineralLabel(Material material) {
		return MINERALS.get(material);
	}

	public static String cropLabel(Material material) {
		return CROPS.get(material);
	}

	public static Set<Material> minerals() {
		return Collections.unmodifiableSet(MINERALS.keySet());
	}

	public static Set<Material> crops() {
		return Collections.unmodifiableSet(CROPS.keySet());
	}
}
