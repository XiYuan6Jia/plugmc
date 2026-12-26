package com.xiyuan.plugmc.cloudmachine;

import com.xiyuan.plugmc.cloudmachine.model.Workshop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.UUID;

/**
 * 云端机器聊天栏引导：关键操作给可点击按钮（Paper Adventure Component + ClickEvent），
 * 同时保留原有 /cloudmachine 命令兼容入口。确认删除按钮用服务端 callback 携带 workshopId，
 * 不解析任何聊天文本；回调在下一个主线程任务重新校验玩家身份与最新设计状态。
 */
public final class CloudPrompts {
	/** 点击确认删除时执行的服务端逻辑（CloudCommand#abandonConfirmed），便于测试替换。 */
	public interface AbandonHandler { boolean abandon(Player player, String workshopId); }

	private final CloudMachinePlugin plugin;
	private final AbandonHandler abandonHandler;

	public CloudPrompts(CloudMachinePlugin plugin, AbandonHandler abandonHandler) {
		this.plugin = plugin;
		this.abandonHandler = abandonHandler;
	}

	/** 纯构造：带悬停提示的 [文字] 可点击按钮。 */
	public static Component button(String label, NamedTextColor color, String hover, ClickEvent<?> click) {
		Component c = Component.text("[" + label + "]", color).decoration(TextDecoration.BOLD, true).clickEvent(click);
		if (hover != null && !hover.isEmpty()) c = c.hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
		return c;
	}

	/** 兼容命令的按钮：点击等价于执行 /cloudmachine ...；保留旧命令入口。 */
	public static Component commandButton(String label, NamedTextColor color, String hover, String command) {
		return button(label, color, hover, ClickEvent.runCommand(command));
	}

	private static Component join(Component... parts) {
		Component out = Component.empty();
		for (int i = 0; i < parts.length; i++) {
			if (i > 0) out = out.append(Component.text("  ", NamedTextColor.DARK_GRAY));
			out = out.append(parts[i]);
		}
		return out;
	}

	private static Component line(String text, NamedTextColor color) { return Component.text(text, color); }

	/** new 成功后的引导：确认完工 / 离开工坊保留设计 / 放弃设计（再点一次确认删除）。 */
	public void afterNew(Player p, Workshop w) {
		if (p == null || w == null) return;
		p.sendMessage(join(
			commandButton("确认完工并验证", NamedTextColor.GREEN, "封存当前工坊并开始验证（/cloudmachine confirm）", "/cloudmachine confirm"),
			commandButton("离开工坊，保留设计", NamedTextColor.YELLOW, "恢复主服角色；稍后输入 /cloudmachine continue 或从菜单继续（/cloudmachine leave）", "/cloudmachine leave"),
			commandButton("放弃设计…", NamedTextColor.RED, "先打开确认删除按钮，不会立即删除（/cloudmachine abandon）", "/cloudmachine abandon")));
	}

	/** confirm 成功后的引导：离开返回主服 / 查看验证状态。 */
	public void afterConfirm(Player p, Workshop w) {
		if (p == null || w == null) return;
		p.sendMessage(join(
			commandButton("离开工坊，返回主服", NamedTextColor.YELLOW, "恢复主服角色；验证仍在后台进行（/cloudmachine leave）", "/cloudmachine leave"),
			commandButton("查看验证状态", NamedTextColor.AQUA, "查看已运行时间、剩余时间与采样进度（/cloudmachine verify）", "/cloudmachine verify")));
	}

	/** 进入专利档案后的引导：一键返回主服。 */
	public void afterArchiveEnter(Player p) {
		if (p == null) return;
		p.sendMessage(join(commandButton("返回主服", NamedTextColor.YELLOW, "退出只读档案并恢复主服角色（/cloudmachine leave）", "/cloudmachine leave")));
	}

	/** 离开工坊后的引导：仍有进行中设计时显示继续当前设计，另有开始新设计。 */
	public void afterLeave(Player p) {
		if (p == null) return;
		Component start = commandButton("开始新设计", NamedTextColor.GREEN, "分配新的独立工坊维度（/cloudmachine new）", "/cloudmachine new");
		if (plugin.service() != null && plugin.service().activeWorkshop(p.getUniqueId()) != null) {
			p.sendMessage(join(
				commandButton("继续当前设计", NamedTextColor.AQUA, "回到原来的工坊设计（/cloudmachine continue）", "/cloudmachine continue"),
				start));
		} else {
			p.sendMessage(start);
		}
	}

	/**
	 * 放弃设计：发送需要点击一次的确认删除按钮；按钮 callback 携带 workshopId 且一次使用、5 分钟过期。
	 * 只有点击该按钮才会调用服务端删除逻辑，不依赖玩家再手动输入 /cloudmachine abandon confirm。
	 */
	public void askAbandon(Player p, Workshop w) {
		if (p == null || w == null) return;
		UUID playerId = p.getUniqueId();
		String workshopId = w.id;
		ClickEvent<?> confirm = ClickEvent.callback(audience -> {
			if (!(audience instanceof Player clicker) || !clicker.getUniqueId().equals(playerId)) return;
			if (!plugin.isEnabled()) return;
			// Paper 的 callback 可能不在主线程：切回主线程并按最新状态重新校验所有权/状态。
			Bukkit.getScheduler().runTask(plugin, () -> {
				if (clicker.isOnline()) abandonHandler.abandon(clicker, workshopId);
			});
		}, options -> options.uses(1).lifetime(Duration.ofMinutes(5)));
		Component cancel = button("取消", NamedTextColor.GREEN, "不删除，保留当前工坊", ClickEvent.callback(audience -> {
			if (audience instanceof Player clicker && clicker.getUniqueId().equals(playerId)) clicker.sendMessage(line("已取消删除，工坊保留。", NamedTextColor.GRAY));
		}, options -> options.uses(1).lifetime(Duration.ofMinutes(5))));
		p.sendMessage(line("删除不可恢复：将卸载并删除工坊 " + w.id + " 的维度，界外旧存档也会一并删除。", NamedTextColor.RED));
		p.sendMessage(join(
			button("确认删除工坊", NamedTextColor.RED, "点击后立即删除并恢复主服角色（只能点击一次）", confirm),
			cancel));
	}
}
