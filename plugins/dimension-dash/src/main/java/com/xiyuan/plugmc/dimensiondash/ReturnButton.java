package com.xiyuan.plugmc.dimensiondash;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;

record ReturnButton(String host, int port, boolean spiral) implements Listener {
	private static final String SLOT = "item replace entity @s hotbar.8 with ";
	private static final String STAR = """
			item replace entity @s hotbar.8 with minecraft:nether_star[custom_name={text:"返回主服 · 右键",color:"aqua",italic:false}] 1
			""";

	// The map regenerates the hotbar on every inventory change. Give the button
	// in its own inventory functions so that no Bukkit refresh loop is needed.
	static void install(Path packs) throws IOException {
		Path out = packs.resolve("plugmc-dash-return");
		String lobby = "data/park/function/lobby/give.mcfunction";
		String course = "data/park/function/game/hotbar_utilities/give.mcfunction";
		try (var zip = new ZipFile(packs.resolve("parkour.zip").toFile())) {
			String empty = read(zip, lobby);
			String tools = read(zip, course);
			if (!empty.contains(SLOT + "air") || !tools.contains(SLOT + "carrot_on_a_stick")
					|| !tools.contains("lobby:1")) {
				throw new IOException("跑酷地图的快捷栏布局已变化");
			}
			var meta = new JsonObject();
			var pack = JsonParser.parseString(read(zip, "pack.mcmeta")).getAsJsonObject().getAsJsonObject("pack");
			pack.addProperty("description", "Dimension Dash · 返回主服");
			meta.add("pack", pack);
			Files.createDirectories(out.resolve(lobby).getParent());
			Files.createDirectories(out.resolve(course).getParent());
			Files.writeString(out.resolve(lobby), empty.replace(SLOT + "air", STAR.strip()));
			Files.writeString(out.resolve(course), tools.replace(SLOT, SLOT.replace("hotbar.8", "hotbar.4")) + "\n" + STAR);
			Files.writeString(out.resolve("LICENSE"), read(zip, "LICENSE"));
			Files.writeString(out.resolve("pack.mcmeta"), meta.toString());
		}
	}

	private static String read(ZipFile zip, String name) throws IOException {
		var entry = zip.getEntry(name);
		if (entry == null) throw new IOException("跑酷数据包缺少 " + name);
		try (var in = zip.getInputStream(entry)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	String address() {
		return host + ":" + port;
	}

	void send(CommandSender sender) {
		if (sender instanceof Player player) {
			player.transfer(host, port);
		} else {
			sender.sendMessage("返回主服 " + address());
		}
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		event.getPlayer().sendMessage(Component.text(spiral ? "螺旋高塔 3 · 点击返回生存服，或输入 /back。" : "右键第九格下界之星回主服，赛道中右键第五格回跑酷大厅。", NamedTextColor.YELLOW)
				.append(Component.text(" [返回主服]", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/back"))));
	}

	@EventHandler
	public void onUse(PlayerInteractEvent event) {
		if (spiral || event.getHand() != EquipmentSlot.HAND || !event.getAction().isRightClick()
				|| event.getMaterial() != Material.NETHER_STAR
				|| event.getPlayer().getInventory().getHeldItemSlot() != 8) return;
		event.setCancelled(true);
		send(event.getPlayer());
	}
}
