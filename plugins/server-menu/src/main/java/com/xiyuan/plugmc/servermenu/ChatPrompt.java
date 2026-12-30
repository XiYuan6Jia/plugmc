package com.xiyuan.plugmc.servermenu;

import com.xiyuan.plugmc.ui.MenuSound;
import io.papermc.paper.event.player.AsyncChatEvent;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 菜单内的聊天栏输入：菜单按钮可先让玩家输入一段文本，再执行命令。
 */
public final class ChatPrompt implements Listener {
	private static final long TIMEOUT_MILLIS = 30_000L;

	private final ServerMenuPlugin plugin;
	private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

	public ChatPrompt(ServerMenuPlugin plugin) {
		this.plugin = plugin;
	}

	public void request(Player player, String prompt, Consumer<String> callback) {
		pending.put(player.getUniqueId(), new Pending(callback, System.currentTimeMillis() + TIMEOUT_MILLIS));
		MenuSound.PROMPT.play(player);
		player.closeInventory();
		player.sendMessage(MenuText.component(prompt));
		player.sendMessage(MenuText.component("&7请在 30 秒内输入，或输入 cancel 取消。")
			.append(MenuText.component(" &e[取消并返回主菜单]")
				.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/server-menu:menu"))));
	}

	public void cancel(Player player) {
		if (pending.remove(player.getUniqueId()) != null) {
			player.sendMessage(MenuText.component("&7已取消输入。"));
		}
	}

	public boolean awaiting(Player player) {
		return pending.containsKey(player.getUniqueId());
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onChat(AsyncChatEvent event) {
		Pending current = pending.remove(event.getPlayer().getUniqueId());
		if (current == null) {
			return;
		}
		event.setCancelled(true);
		String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
		Player player = event.getPlayer();
		if (current.expired()) {
			player.sendMessage(MenuText.component("&c输入已超时，请重新操作。"));
			return;
		}
		if (text.equalsIgnoreCase("cancel")) {
			player.sendMessage(MenuText.component("&7已取消输入。"));
			return;
		}
		Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) current.callback().accept(text); });
	}

	// 重新进入箱子菜单即离开文本输入，避免下次聊天提交到旧表单。
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
		pending.remove(event.getPlayer().getUniqueId());
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		pending.remove(event.getPlayer().getUniqueId());
	}

	private record Pending(Consumer<String> callback, long expiresAt) {
		boolean expired() {
			return System.currentTimeMillis() > expiresAt;
		}
	}
}
