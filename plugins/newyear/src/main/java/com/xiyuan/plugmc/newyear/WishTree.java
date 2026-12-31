package com.xiyuan.plugmc.newyear;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;

import static com.xiyuan.plugmc.newyear.EventTokenService.Action.REWARD;
import static com.xiyuan.plugmc.newyear.FestivalGoods.Period.EVENT;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;
import static org.bukkit.persistence.PersistentDataType.STRING;

/** 心愿只进本人档案和私人对话框，不走命令、聊天、公告或交易流水。 */
final class WishTree implements Listener {
	private static final NamespacedKey WISH = EventCurrency.key("wish_2027");
	private final NewYearPlugin plugin;
	private final FestivalTokens tokens;
	private final FestivalSpots spots;
	private final Map<UUID,Key> pending = new HashMap<>();

	WishTree(NewYearPlugin plugin, FestivalTokens tokens, FestivalSpots spots) {
		this.plugin = plugin;
		this.tokens = tokens;
		this.spots = spots;
		Bukkit.getPluginManager().registerEvents(this, plugin);
	}

	private static String read(Player p) {
		return p.getPersistentDataContainer().getOrDefault(WISH, STRING, "");
	}

	private static boolean received(Player p, FestivalTokens tokens) {
		return tokens.purchased(p.getUniqueId(), REWARD, "wish", EVENT) > 0;
	}

	static String progress(Player p, FestivalTokens tokens) {
		return (read(p).isEmpty() ? "暂无心愿" : "已保存私人心愿") + (received(p, tokens) ? " · 已领礼" : " · 未领礼");
	}

	static boolean valid(String value) {
		return value != null && value.length() <= 80 && !value.isBlank()
			&& value.codePoints().noneMatch(c -> c == '§' || Character.isISOControl(c) || c == 0x2028 || c == 0x2029
				|| Character.getType(c) == Character.FORMAT);
	}

	void open(Player p) {
		pending.remove(p.getUniqueId());
		var page = new FestivalPage(p, tokens.settings, false, "樱花树下 · 私人心愿");
		boolean empty = read(p).isEmpty();
		page.button(4, CHERRY_SAPLING, GOLD, progress(p, tokens), null, "只向自己展示 · 不公开、不发聊天", "请勿填写个人敏感信息");
		if (tokens.open()) page.button(20, WRITABLE_BOOK, GREEN, empty ? "写下心愿" : "修改心愿", () -> edit(p),
			"使用游戏内输入框 · 最多 80 字", "首愿 " + tokens.settings.rewards().get("wish").amount() + " 枚通宝，重写不重领");
		if (!empty) {
			page.button(22, PAPER, YELLOW, "回看我的心愿", () -> {
				p.closeInventory();
				p.showDialog(Dialog.create(b -> b.empty().base(DialogBase.builder(Component.text("只给自己的祝福"))
					.body(List.of(DialogBody.plainMessage(Component.text(read(p))))).build()).type(DialogType.notice())));
			});
			page.button(24, SHEARS, RED, "删除心愿", () -> confirm(p), "再次确认后删除，不重置奖励");
			if (!received(p, tokens) && tokens.open()) page.button(31, GOLD_NUGGET, GOLD, "补领许愿礼", () -> {
				if (!spots.ready(p, "wish")) return;
				redeem(p);
				open(p);
			}, "背包满了？清出空位再领。");
		}
		page.show(() -> FestivalSpots.back(p));
	}

	private void confirm(Player p) {
		var page = new FestivalPage(p, tokens.settings, false, "确认删除这条心愿？");
		page.button(20, RED_CONCRETE, RED, "确认删除", () -> {
			p.getPersistentDataContainer().remove(WISH);
			p.saveData();
			open(p);
		}, "删除后不可恢复 · 已领取的奖励不重置");
		page.button(24, LIME_CONCRETE, GREEN, "保留心愿", () -> open(p));
		page.show(() -> open(p));
	}

	private void edit(Player p) {
		if (!spots.ready(p, "wish")) return;
		p.closeInventory();
		UUID id = p.getUniqueId();
		Key key = Key.key("newyear", "wish/" + UUID.randomUUID());
		pending.put(id, key);
		Bukkit.getScheduler().runTaskLater(plugin, () -> pending.remove(id, key), 20L * 180);
		p.showDialog(Dialog.create(b -> b.empty().base(DialogBase.builder(Component.text("新年许愿树"))
			.body(List.of(DialogBody.plainMessage(Component.text("只向你展示。三分钟内在树下保存，不要填写敏感信息。"))))
			.inputs(List.of(DialogInput.text("wish", Component.text("心愿")).initial(read(p)).maxLength(80).build()))
			.build()).type(DialogType.confirmation(ActionButton.builder(Component.text("保存心愿", GREEN))
				.action(DialogAction.customClick(key, null)).build(), ActionButton.builder(Component.text("取消")).build()))));
	}

	@EventHandler
	public void quit(PlayerQuitEvent e) { pending.remove(e.getPlayer().getUniqueId()); }

	@EventHandler
	public void submit(PlayerCustomClickEvent event) {
		Key key = event.getIdentifier();
		if (!key.namespace().equals("newyear") || !key.value().startsWith("wish/")
			|| !(event.getCommonConnection() instanceof PlayerGameConnection game)) return;
		var view = event.getDialogResponseView();
		String value = view == null ? null : view.getText("wish");
		Bukkit.getScheduler().runTask(plugin, () -> {
			Player player = game.getPlayer();
			if (!player.isOnline() || !pending.remove(player.getUniqueId(), key)) return;
			if (!spots.ready(player, "wish")) return;
			if (valid(value)) {
				player.getPersistentDataContainer().set(WISH, STRING, value.strip());
				player.saveData();
				player.sendMessage("心愿已保存，只有你能在树下回看。");
				redeem(player);
			} else player.sendMessage("未保存，请填写 1～80 字的单行心愿。");
			open(player);
		});
	}

	private void redeem(Player p) {
		if (read(p).isEmpty() || received(p, tokens)) return;
		var result = tokens.earned(p, "wish", "tree", FestivalClock.now());
		FestivalShop.report(p, result, "许愿礼 · +" + tokens.settings.rewards().get("wish").amount() + " 枚");
	}
}
