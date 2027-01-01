package com.xiyuan.plugmc.dimensiondash;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class DimensionDash extends JavaPlugin {
	private ReturnButton back;
	private HttpServer http;
	private Process child;
	private volatile boolean ready;
	private String host;
	private int port;

	@Override
	public void onEnable() {
		String mainHost = System.getProperty("plugmc.dash.mainHost");
		if (mainHost != null) {
			back = new ReturnButton(mainHost, Integer.parseInt(System.getProperty("plugmc.dash.mainPort")));
			getServer().getPluginManager().registerEvents(back, this);
			registerCommand("back", "返回生存主服", (source, args) -> back.send(source.getSender()));
			getLogger().info("跑酷返回主服已启用 " + back.address());
			return;
		}
		Path root = Path.of("").toAbsolutePath();
		Path dir = root.resolve("dimension-dash");
		if (!Files.isRegularFile(dir.resolve("paper.path"))) {
			getLogger().info("未配置独立跑酷服，入口关闭");
			return;
		}
		try {
			var props = new Properties();
			try (var input = Files.newInputStream(dir.resolve("server.properties"))) {
				props.load(input);
			}
			URI url = URI.create(props.getProperty("resource-pack"));
			host = url.getHost();
			port = Integer.parseInt(props.getProperty("server-port"));
			String jar = Files.readString(dir.resolve("paper.path")).strip();
			if (!jar.matches("paper-[0-9.-]+[.]jar") || !Files.isRegularFile(root.resolve(jar))
					|| !Files.isRegularFile(dir.resolve("world/level.dat"))
					|| !Files.isRegularFile(dir.resolve("world/datapacks/parkour.zip"))
					|| !"true".equals(props.getProperty("online-mode"))
					|| !"true".equals(props.getProperty("accepts-transfers")) || host == null) {
				throw new IOException("请检查跑酷地图、核心及正版验证配置");
			}
			ReturnButton.install(dir.resolve("world/datapacks"));
			byte[] pack = Files.readAllBytes(dir.resolve("pack.zip"));
			http = HttpServer.create(new InetSocketAddress(url.getPort()), 8);
			http.createContext(url.getPath(), exchange -> {
				try (exchange) {
					if (!"GET".equals(exchange.getRequestMethod()) || !url.getPath().equals(exchange.getRequestURI().getPath())) {
						exchange.sendResponseHeaders(404, -1);
						return;
					}
					exchange.getResponseHeaders().set("Content-Type", "application/zip");
					exchange.sendResponseHeaders(200, pack.length);
					exchange.getResponseBody().write(pack);
				}
			});
			http.start();
			String java = ProcessHandle.current().info().command().orElse("java");
			child = new ProcessBuilder(java, "-Xms256M", "-Xmx1800M", "-XX:ActiveProcessorCount=2",
					"-Dplugmc.dash.mainHost=" + host, "-Dplugmc.dash.mainPort=" + getServer().getPort(),
					"-DbundlerRepoDir=" + root, "-jar", root.resolve(jar).toString(), "--nogui",
					"--add-plugin", getFile().getAbsolutePath())
					.directory(dir.toFile()).redirectErrorStream(true).start();
			Thread.ofVirtual().start(this::monitor);
			getLogger().info("Dimension Dash 已启用，正在启动独立跑酷服");
		} catch (IOException | RuntimeException e) {
			getLogger().severe("无法启动跑酷服：" + e);
			getServer().getPluginManager().disablePlugin(this);
		}
	}

	private void monitor() {
		try (var lines = child.inputReader()) {
			for (String line; (line = lines.readLine()) != null;) {
				if (!ready && line.contains("Done (") && line.contains("For help")) {
					ready = true;
					getLogger().info("跑酷服已就绪 " + host + ":" + port);
				}
				if (!ready && (line.contains("ERROR") || line.contains("Exception") || line.contains("Failed"))) {
					getLogger().warning(line);
				}
			}
		} catch (IOException e) {
			getLogger().warning(e.toString());
		} finally {
			ready = false;
			getLogger().info("跑酷服控制台已关闭");
		}
	}

	@Override
	public void onDisable() {
		ready = false;
		if (http != null) http.stop(0);
		if (child == null || !child.isAlive()) return;
		try {
			var writer = child.outputWriter();
			writer.write("stop\n");
			writer.flush();
			if (!child.waitFor(25, TimeUnit.SECONDS)) child.destroy();
		} catch (IOException e) {
			getLogger().warning(e.toString());
			child.destroy();
		} catch (InterruptedException e) {
			child.destroy();
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (back != null) {
			back.send(sender);
		} else if (!ready || !child.isAlive()) {
			sender.sendMessage("跑酷服尚未就绪，请稍后再试。");
		} else if (!(sender instanceof Player player)) {
			sender.sendMessage("Dimension Dash 已就绪 " + host + ":" + port);
		} else if (args.length == 1 && args[0].equalsIgnoreCase("join")) {
			player.transfer(host, port);
		} else {
			player.sendMessage("Dimension Dash · Quillmark｜六条赛道各自计时。将切换到独立服，请接受资源包。右键第九格下界之星返回主服。");
			player.sendMessage(Component.text("[前往跑酷大厅]", NamedTextColor.GREEN)
					.clickEvent(ClickEvent.runCommand("/dash join"))
					.append(Component.text("  [复制跑酷服地址]", NamedTextColor.AQUA)
							.clickEvent(ClickEvent.copyToClipboard(host + ":" + port))));
		}
		return true;
	}
}
