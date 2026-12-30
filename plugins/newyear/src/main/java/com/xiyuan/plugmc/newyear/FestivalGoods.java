package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static com.xiyuan.plugmc.newyear.EventCurrency.*;
import static com.xiyuan.plugmc.newyear.EventCurrency.Kind.*;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.persistence.PersistentDataType.*;

record FestivalGoods(String id, String shop, String name, String model, String line, Kind kind, String quality,
                     int price, Period period, int limit, int stock) {
	static final EventCurrency COINS = new EventCurrency("suihua_newyear", 2027, "suihua_tongbao", "2026—2027 跨年盛典", "岁华通宝", "gold_nugget");
	static final List<String> SHOPS = List.of("flowers", "tea", "cake", "candy");
	static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm");
	enum Period { EVENT, DAILY, UNLIMITED }

	static String title(String shop) {
		return switch (shop) {
			case "flowers" -> "迎春花市";
			case "tea" -> "梅影茶楼";
			case "cake" -> "桂花糕铺";
			case "candy" -> "糖葫芦摊";
			default -> "四店共售";
		};
	}

	boolean collectible() {
		return kind == SOUVENIR || kind == COLLECTIBLE;
	}

	int quantity() {
		return kind == TOY ? 16 : 1;
	}

	NamedTextColor color() {
		return switch (quality) {
			case "特殊限定" -> RED;
			case "传说" -> GOLD;
			case "史诗" -> LIGHT_PURPLE;
			case "稀有" -> AQUA;
			default -> WHITE;
		};
	}

	ItemStack icon() {
		var item = new ItemStack(kind == TOY ? Material.SNOWBALL : Material.ECHO_SHARD, quantity());
		item.editMeta(meta -> {
			meta.itemName(text(collectible() ? "✦ 岁华限定 · " + name + " ✦" : name, color()));
			meta.setItemModel(NamespacedKey.minecraft(model));
			if (collectible()) {
				meta.setMaxStackSize(1);
				meta.setRarity(kind == COLLECTIBLE ? ItemRarity.EPIC : ItemRarity.RARE);
				meta.setEnchantmentGlintOverride(true);
			}
		});
		return item;
	}

	ItemStack issue(Player p, String order, long now, boolean sample) {
		var item = icon();
		item.editMeta(meta -> {
			var data = meta.getPersistentDataContainer();
			COINS.tag(data, kind, id, quality, title(shop), collectible() ? "display" : kind == TOY ? "hub_throw" : "consume",
				collectible() ? "never" : "event_end");
			var lore = new ArrayList<net.kyori.adventure.text.Component>();
			lore.add(text("「" + line + "」", color()));
			lore.add(text(COINS.title(), GOLD));
			lore.add(text("品质  " + quality + "    来源  " + title(shop), AQUA));
			if (collectible()) {
				String serial = (sample ? "TEST-" : "NY2027-") + order;
				data.set(key("serial"), STRING, serial);
				data.set(key("first_uuid"), STRING, p.getUniqueId().toString());
				data.set(key("first_name"), STRING, p.getName());
				data.set(key("issued_at"), LONG, now);
				data.set(key("sample"), BOOLEAN, sample);
				lore.add(text("首藏  " + p.getName(), WHITE));
				lore.add(text("编号  " + serial, GRAY));
				lore.add(text("获得  " + DATE.format(Instant.ofEpochMilli(now).atZone(FestivalClock.ZONE)), GRAY));
				lore.add(text(sample ? "管理样品 · 不计收藏" : "◆ 活动限定   ◆ 永久收藏", YELLOW));
			} else {
				lore.add(text(kind == TOY ? "主城右键投掷 · 无伤害" : "手持右键使用 · 消耗一件", WHITE));
				lore.add(text("活动期间可用 · 休市后留念", GRAY));
			}
			meta.lore(lore);
		});
		return item;
	}
}
