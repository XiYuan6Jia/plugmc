package com.xiyuan.plugmc.newyear;

import com.xiyuan.plugmc.hub.KoiPond;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.xiyuan.plugmc.newyear.EventCurrency.*;
import static com.xiyuan.plugmc.newyear.EventTokenService.*;
import static com.xiyuan.plugmc.newyear.FestivalGoods.COINS;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.persistence.PersistentDataType.*;

final class KoiItems {
	static final List<String> QUALITY = List.of("普通","普通","精良","稀有","史诗","传说","神话");
	static final List<Integer> VALUE = List.of(0,0,0,2,5,10,20);
	static final List<String> POEMS = List.of("樱影落鳞间，春风送好信。","金鳞映灯火，来岁满堂春。",
		"捧月过长桥，一路皆平安。","一尾青如玉，福满故人家。");
	static String serial(long n) { return String.format(Locale.ROOT,"KOI-2027-%06d",n); }
	static String title(KoiPond pool,int grade) {
		return switch (grade) {
			case 0 -> "小鱼归水";
			case 1 -> "新年福笺";
			case 2 -> "岁华莲瓣";
			case 5 -> "岁华龙锦";
			case 6 -> "2027·天命锦鲤";
			default -> (grade==4 ? "流光·" : "") + pool.fish + "锦鲤";
		};
	}

	static boolean rod(ItemStack i) {
		return COINS.owns(i,Kind.TOY) && i.getPersistentDataContainer().has(key("rod_order"),LONG);
	}

	static ItemStack rod(Entry e) {
		ItemStack rod = new ItemStack(Material.FISHING_ROD);
		rod.editMeta(m -> {
			m.itemName(text("岁华·迎春钓竿",GOLD));
			m.setUnbreakable(true);
			m.setEnchantmentGlintOverride(true);
			var d = m.getPersistentDataContainer();
			COINS.tag(d,Kind.TOY,"spring_rod","限定","锦鲤迎春","pond","event_end");
			d.set(key("tradable"),BOOLEAN,false);
			d.set(key("first_uuid"),STRING,e.player().toString());
			d.set(key("rod_order"),LONG,e.number());
			d.set(key("issued_at"),LONG,e.time());
			m.lore(List.of(text("以岁月为线，以好运为饵。",YELLOW),text("限定 · 岁华城四池专用 · 主手抛竿",AQUA),
				text(e.name()+" 专属 · 免费免饵 · 不损耐久",WHITE),text("补领后旧竿失效 · 休市后留念",GRAY)));
		});
		return rod;
	}

	// 使用不可食用、不可烹饪的载体，模型与物品用途分离。
	static ItemStack item(Entry e,boolean sample) {
		var c = KoiLog.Catch.read(e);
		int g = c.grade();
		KoiPond pond = KoiPond.valueOf(e.shop());
		ItemStack item = new ItemStack(Material.ECHO_SHARD);
		String name = title(pond,g);
		var color = switch (g) { case 2 -> LIGHT_PURPLE; case 3 -> AQUA; case 4 -> LIGHT_PURPLE; case 5 -> GOLD; default -> RED; };
		item.editMeta(m -> {
			m.itemName(text((sample ? "TEST · " : "")+"✦ "+name+" ✦",color));
			String model = switch (g) {
				case 2 -> "pink_petals";
				case 5 -> "salmon";
				case 6 -> "tropical_fish_bucket";
				default -> List.of("salmon","tropical_fish","cod","pufferfish").get(pond.ordinal());
			};
			m.setItemModel(NamespacedKey.minecraft(model));
			m.setEnchantmentGlintOverride(g>=4);
			var d = m.getPersistentDataContainer();
			COINS.tag(d,Kind.COLLECTIBLE,g==2 ? "lotus" : "koi_"+KoiLog.key(e.shop(),g).toLowerCase(Locale.ROOT),
				QUALITY.get(g),pond.title,"collect","never");
			d.set(key("sample"),BOOLEAN,sample);
			if (g==2) {
				m.lore(List.of(text(COINS.title()+" · "+pond.title,GOLD),text("一瓣岁华，夹进新一年的书页。",LIGHT_PURPLE),
					text("精良 · 永久留念 · 不可放生",GRAY)));
				return;
			}
			String id = sample ? "TEST" : serial(e.number());
			m.setMaxStackSize(1);
			d.set(key("serial"),STRING,id);
			d.set(key("koi_order"),LONG,sample ? -1L : e.number());
			d.set(key("species"),STRING,name);
			d.set(key("pond"),STRING,e.shop());
			d.set(key("grade"),INTEGER,g);
			d.set(key("length_mm"),INTEGER,c.mm());
			d.set(key("weight_g"),INTEGER,c.grams());
			d.set(key("blessed"),BOOLEAN,c.blessed());
			d.set(key("redeemed"),BOOLEAN,false);
			d.set(key("first_uuid"),STRING,e.player().toString());
			d.set(key("first_name"),STRING,e.name());
			d.set(key("issued_at"),LONG,e.time());
			List<Component> lore = new ArrayList<>();
			lore.add(text(COINS.title()+" · "+QUALITY.get(g),color));
			lore.add(text(KoiLog.Catch.size(c.mm(),c.grams()),WHITE));
			lore.add(text("垂钓者 "+e.name()+" · "+pond.title,AQUA));
			lore.add(text(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(e.time()).atZone(FestivalClock.ZONE)),GRAY));
			lore.add(text("编号 "+id,GRAY));
			lore.add(text("「"+(g==6 ? "岁末星河，独赠君一尾天光。" : g==5 ? "乘风越过龙门，天涯皆是归途。" : POEMS.get(pond.ordinal()))+"」",YELLOW));
			if(c.blessed()) lore.add(text("✦ 此鱼于 2026 年最后一个夜晚的锦鲤赐福时刻钓获。",GOLD));
			lore.add(text(sample ? "TEST · 样品不可放生" : "永久收藏 · 可赠送 · 期内放生 "+VALUE.get(g)+" 枚通宝",sample ? RED : GREEN));
			m.lore(lore);
		});
		return item;
	}
}
