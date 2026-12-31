package com.xiyuan.plugmc.newyear;

import com.sun.net.httpserver.HttpServer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 独立的可选叠加包。只发布启动时生成的 ZIP，不提供目录或文件浏览。 */
final class CityMusicPack {
	static final UUID ID = UUID.fromString("06cc0a14-f529-4c1a-82b9-9a8eefd99da3");
	record Track(String id, String title, int seconds, float volume) {
		String sound() {
			return "newyear:" + id;
		}
	}

	static final List<String> HONORS=List.of("intro","quiet","play","wait","gold","cheer","drum","clap");
	final List<Track> tracks;
	private final String url;
	private final byte[] hash;
	private final HttpServer server;

	CityMusicPack(NewYearPlugin plugin) throws IOException {
		var config = plugin.getConfig();
		url = config.getString("music.url");
		List<Track> items = new ArrayList<>();
		ConfigurationSection section = config.getConfigurationSection("music.tracks");
		if (section == null) throw new IOException("缺少 music.tracks 曲目表");
		for (String id : section.getKeys(false)) {
			int seconds = section.getInt(id + ".seconds");
			double volume = section.getDouble(id + ".volume", .4);
			if (!id.matches("[a-z0-9_]+") || seconds <= 0 || seconds > 3600 || !(volume > 0 && volume <= 1))
				throw new IOException("曲目配置无效 " + id);
			items.add(new Track(id, section.getString(id + ".title", id), seconds, (float) volume));
		}
		tracks = List.copyOf(items);
		byte[] bytes = build(plugin);
		try {
			hash = MessageDigest.getInstance("SHA-1").digest(bytes);
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
		server = HttpServer.create(new InetSocketAddress(config.getInt("music.port")), 8);
		server.createContext("/newyear.zip", exchange -> {
			try (exchange) {
				boolean head = "HEAD".equals(exchange.getRequestMethod());
				if (!exchange.getRequestURI().getPath().equals("/newyear.zip")) {
					exchange.sendResponseHeaders(404, -1);
				} else if (!head && !"GET".equals(exchange.getRequestMethod())) {
					exchange.sendResponseHeaders(405, -1);
				} else {
					exchange.getResponseHeaders().set("Content-Type", "application/zip");
					exchange.getResponseHeaders().set("Content-Length", Integer.toString(bytes.length));
					exchange.sendResponseHeaders(200, head ? -1 : bytes.length);
					if (!head) exchange.getResponseBody().write(bytes);
				}
			}
		});
		server.start();
		plugin.getLogger().info("主城音乐包 " + bytes.length + " 字节 · " + url);
	}

	private byte[] build(NewYearPlugin plugin) throws IOException {
		var buf = new ByteArrayOutputStream();
		var sounds = new StringJoiner(",", "{", "}");
		try (var zip = new ZipOutputStream(buf)) {
			write(zip, "pack.mcmeta", """
				{"pack":{"description":"岁华城 · 跨年乐单","min_format":[97,0],"max_format":[97,99]}}
				""".getBytes(StandardCharsets.UTF_8));
			var bundled=new ArrayList<>(tracks);
			for(String name:HONORS)bundled.add(new Track("honors_"+name,name,0,0));
			for (Track track : bundled) {
				String id = track.id();
				String name = "music/" + id + ".ogg";
				var path = plugin.getDataFolder().toPath().resolve(name);
				try (var in = Files.isRegularFile(path) ? Files.newInputStream(path) : plugin.getResource(name)) {
					if (in == null) throw new IOException("找不到 " + name);
					byte[] audio = in.readAllBytes();
					if (audio.length < 4 || !new String(audio, 0, 4, StandardCharsets.US_ASCII).equals("OggS"))
						throw new IOException("需要 Ogg Vorbis 文件 " + name);
					write(zip, "assets/newyear/sounds/" + id + ".ogg", audio);
				}
				sounds.add("""
					"%s":{"sounds":[{"name":"newyear:%s","stream":true}]}
					""".formatted(id, id));
			}
			write(zip, "assets/newyear/sounds.json", sounds.toString().getBytes(StandardCharsets.UTF_8));
		}
		return buf.toByteArray();
	}

	private static void write(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
		ZipEntry entry = new ZipEntry(name);
		entry.setTime(0);
		zip.putNextEntry(entry);
		zip.write(bytes);
		zip.closeEntry();
	}

	void offer(Player player) {
		player.addResourcePack(ID, url, hash, "岁华城 · 跨年纯音乐（可选）", false);
	}

	void close() {
		server.stop(0);
	}
}
