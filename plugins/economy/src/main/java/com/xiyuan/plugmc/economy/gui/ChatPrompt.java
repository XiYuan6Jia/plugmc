package com.xiyuan.plugmc.economy.gui;

import com.xiyuan.plugmc.ui.MenuSound;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 聊天栏输入：借用下一条聊天消息作为 GUI 的文本输入，取消广播并回到主线程处理。
 */
public final class ChatPrompt implements Listener {
	private final JavaPlugin plugin;
	private final Map<UUID, Consumer<String>> pending = new ConcurrentHashMap<>();

	public ChatPrompt(JavaPlugin plugin) {
		this.plugin = plugin;
	}

	public void request(Player player, String prompt, Consumer<String> onInput) {
		pending.put(player.getUniqueId(), onInput);
		Bukkit.getScheduler().runTaskLater(plugin, () -> {
			if (pending.remove(player.getUniqueId(), onInput) && player.isOnline()) {
				player.sendMessage(MenuText.component("&7输入已超时，按 Shift + F 可重新打开菜单。"));
			}
		}, 1200L);
		MenuSound.PROMPT.play(player);
		player.closeInventory();
		player.sendMessage(MenuText.component("&e" + prompt));
		player.sendMessage(MenuText.component("&7请在 60 秒内输入，或输入 cancel 取消。"));
		if (GuiNavigation.hasParentMenu()) {
			player.sendMessage(MenuText.component("&e[取消并返回交易与经济]")
				.clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/server-menu:menu economy")));
		}
	}

	public boolean isWaiting(Player player) {
		return pending.containsKey(player.getUniqueId());
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onChat(AsyncChatEvent event) {
		Consumer<String> consumer = pending.remove(event.getPlayer().getUniqueId());
		if (consumer == null) {
			return;
		}
		event.setCancelled(true);
		String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
		Bukkit.getScheduler().runTask(plugin, () -> {
			if (!event.getPlayer().isOnline() || com.xiyuan.plugmc.ui.ArcadeGuard.active(event.getPlayer())) return;
			if (text.isBlank() || text.equalsIgnoreCase("cancel")) {
				event.getPlayer().sendMessage(MenuText.component("&7已取消输入。"));
				return;
			}
			consumer.accept(text);
		});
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
}
