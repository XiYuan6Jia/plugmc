package com.xiyuan.plugmc.newyear;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;

import java.util.List;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.ITALIC;
import static org.bukkit.persistence.PersistentDataType.*;

/** 新活动使用新的 eventId / issueYear / currencyId，不改变旧版币的元数据。 */
public record EventCurrency(String eventId, int issueYear, String currencyId, String title, String name, String model) {
	public enum Kind { CURRENCY, SOUVENIR, CONSUMABLE, TOY, REWARD, COLLECTIBLE }

	public EventCurrency {
		if (!eventId.matches("[a-z0-9_]+") || !currencyId.matches("[a-z0-9_]+") || issueYear < 1)
			throw new IllegalArgumentException("活动或货币 ID 无效");
	}

	static NamespacedKey key(String field) {
		return new NamespacedKey("newyear", field);
	}

	static Component text(String label, net.kyori.adventure.text.format.NamedTextColor color) {
		return Component.text(label, color).decoration(ITALIC, false);
	}

	public void tag(PersistentDataContainer data, Kind kind, String id, String quality, String source, String use, String expiry) {
		data.set(key("version"), INTEGER, 1);
		data.set(key("event"), STRING, eventId);
		data.set(key("year"), INTEGER, issueYear);
		data.set(key("edition"), STRING, title);
		data.set(key("kind"), STRING, kind.name());
		data.set(key("item_id"), STRING, id);
		data.set(key("quality"), STRING, quality);
		data.set(key("source"), STRING, source);
		data.set(key("limited"), BOOLEAN, true);
		data.set(key("tradable"), BOOLEAN, true);
		data.set(key("craftable"), BOOLEAN, false);
		data.set(key("placeable"), BOOLEAN, false);
		data.set(key("use"), STRING, use);
		data.set(key("expiry"), STRING, expiry);
	}

	public boolean owns(ItemStack item, Kind kind) {
		if (!tagged(item)) return false;
		var data = item.getPersistentDataContainer();
		return eventId.equals(data.get(key("event"), STRING)) && data.getOrDefault(key("year"), INTEGER, 0) == issueYear
			&& kind.name().equals(data.get(key("kind"), STRING));
	}

	static boolean tagged(ItemStack item) {
		return item != null && item.hasItemMeta() && item.getPersistentDataContainer().has(key("event"), STRING);
	}

	// 使用无右键用途、普通商店不回收的回响碎片作为载体。金色外观由原版模型提供。
	public ItemStack coin() {
		var coin = new ItemStack(Material.ECHO_SHARD);
		coin.editMeta(meta -> {
			meta.itemName(text("✦ " + name + " ✦", GOLD));
			meta.setItemModel(NamespacedKey.minecraft(model));
			meta.setEnchantmentGlintOverride(true);
			var data = meta.getPersistentDataContainer();
			tag(data, Kind.CURRENCY, currencyId, "活动限定", title, "payment", "event_end");
			data.set(key("currency_id"), STRING, currencyId);
			meta.lore(List.of(text(title, YELLOW), text("节庆通宝 · " + issueYear + " 年发行", GOLD),
				text("四店通用 · 可交易 · 不兑换金币", AQUA), text("休市后停止支付，永久留念", GRAY)));
		});
		return coin;
	}
}
