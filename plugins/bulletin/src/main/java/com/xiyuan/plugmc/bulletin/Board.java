package com.xiyuan.plugmc.bulletin;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class Board {
	static final List<String> CATEGORIES = List.of("新增功能", "功能优化", "平衡调整", "问题修复", "活动更新", "重要通知");
	static final List<String> MODES = List.of("正在开放", "即将开放", "暂停开放", "已经结束");
	static final String LIVE = MODES.getFirst(), SOON = MODES.get(1), PAUSED = MODES.get(2), ENDED = MODES.getLast();
	static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(java.time.format.ResolverStyle.STRICT);
	private static final Pattern VAR = Pattern.compile("\\{([a-z_]+)}");
	private final Path file;
	YamlConfiguration data;
	long generation;

	Board(Path file) throws Exception {
		this.file = file;
		reload();
	}

	static long parse(String value) { return LocalDateTime.parse(value, DATE).atZone(ZONE).toInstant().toEpochMilli(); }
	static String time(long t) { return DATE.format(Instant.ofEpochMilli(t).atZone(ZONE)); }

	static String left(long delta) {
		long seconds = Math.max(0, (delta + 999) / 1000);
		if (seconds < 60) return seconds + " 秒";
		long minutes = seconds / 60;
		if (minutes < 60) return minutes + " 分 " + seconds % 60 + " 秒";
		long hours = minutes / 60;
		return (hours >= 24 ? hours / 24 + " 天 " : "") + hours % 24 + " 小时 " + minutes % 60 + " 分";
	}

	static String format(String s, Map<String,String> values) {
		return VAR.matcher(s).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(values.getOrDefault(m.group(1), "数据暂不可用")));
	}

	record Post(String id, ConfigurationSection c) {
		boolean event() { return "event".equals(c.getString("type")); }
		boolean festival() { return "suihua-2027".equals(id); }
		boolean linked() { return festival() && Bukkit.getPluginManager().isPluginEnabled("newyear"); }
		boolean archive() { return "archive".equals(c.getString("state")); }
		boolean published() { return "live".equals(c.getString("state")); }
		boolean important() { return c.getBoolean("important"); }
		boolean pinned() { return c.getBoolean("pin"); }
		int priority() { return c.getInt("priority"); }
		String title() { return c.getString("title", id); }
		String summary() { return c.getString("summary", ""); }
		String key() { return id + "-" + c.getInt("revision", 1); }
		long publishedAt() { return parse(c.getString("published")); }
		long start() { return timestamp("start"); }
		long end() { return timestamp("end"); }
		private long timestamp(String name) {
			long t = parse(c.getString(name));
			return linked() && c.getBoolean("use-festival-time") ? FestivalLink.time(name.equals("start"), t) : t;
		}
		String state(long now) {
			if (archive()) return ENDED;
			if (!event()) return LIVE;
			if (now >= end()) return ENDED;
			if (c.getBoolean("paused")) return PAUSED;
			return now < start() ? SOON : LIVE;
		}
		String clock(long now) {
			String status = state(now);
			if (LIVE.equals(status) && event()) return status + " · 还剩 " + left(end() - now);
			if (SOON.equals(status)) return status + " · 距开始 " + left(start() - now);
			return status;
		}
		Map<String,String> details(Player p) { return linked() ? FestivalLink.details(p) : Map.of(); }
		List<String> guides() { return keys(c, "guides"); }
		ConfigurationSection guide(String id) { return c.getConfigurationSection("guides." + id); }
		List<String> sections() { return CATEGORIES.stream().filter(t -> !c.getString("sections." + t, "").isBlank()).toList(); }
	}

	static List<String> keys(ConfigurationSection root, String path) {
		var list = root.getConfigurationSection(path);
		return list == null ? List.of() : List.copyOf(list.getKeys(false));
	}

	Post post(String id, boolean draft) {
		if (!valid(id)) return null;
		var c = data.getConfigurationSection((draft ? "drafts." : "posts.") + id);
		return c == null ? null : new Post(id, c);
	}

	static boolean valid(String id) { return id != null && id.matches("[a-z0-9_-]{1,64}"); }

	static final Comparator<Post> ORDER = Comparator.comparing(Post::pinned).thenComparingInt(Post::priority)
		.thenComparingLong(Post::publishedAt).reversed().thenComparing(Post::id);

	List<Post> visible(long now) {
		return keys(data, "posts").stream().map(id -> post(id, false))
			.filter(p -> (p.published() || p.archive()) && p.publishedAt() <= now).sorted(ORDER).toList();
	}

	record Route(String plugin, String command, String label) {
		boolean available() {
			var target = Bukkit.getPluginCommand(command.split(" ")[0]);
			return target != null && target.getPlugin().getName().equalsIgnoreCase(plugin) && target.getPlugin().isEnabled();
		}
	}

	Route route(String id) {
		if (!valid(id)) return null;
		var values = data.getStringList("routes." + id);
		return values.size() == 3 ? new Route(values.get(0), values.get(1), values.get(2)) : null;
	}

	String guideState(Post post, ConfigurationSection g, long now) {
		String outer = post.state(now);
		if (!LIVE.equals(outer)) return outer;
		String status = g.getString("status", SOON);
		if (!LIVE.equals(status)) return status;
		String id = g.getString("route", "");
		var route = route(id);
		if (route == null || !route.available()) return PAUSED;
		if (post.linked() && id.equals("midnight") && now >= FestivalLink.midnightEnd()) return ENDED;
		if (post.festival() && Set.of("shop","coins","progress","snow","music","koi","wish","photo","titles","midnight","fortune","riddle").contains(id)
			&& (!post.linked() || !FestivalLink.available(id))) return PAUSED;
		return LIVE;
	}

	void reload() throws Exception {
		var next = new YamlConfiguration();
		next.load(file.toFile());
		boolean changed = false;
		for (String id : keys(next, "posts")) {
			String path = "posts." + id + ".published";
			if (!next.contains(path)) {
				next.set(path, time(System.currentTimeMillis()));
				changed = true;
			}
		}
		validate(next);
		if (changed) save(next, file);
		data = next;
		generation++;
	}

	void january(YamlConfiguration source) {
		String id = "january-lanterns", event = "posts.suihua-2027.";
		if (data.contains("posts."+id)) return;
		change(y -> {
			if (y.contains("drafts."+id) || !y.contains(event+"title"))
				throw new IllegalArgumentException("已有同名草稿或找不到灯市专题");
			String route = "routes.bell-month";
			if (y.contains(route) && !y.getStringList(route).equals(source.getStringList(route)))
				throw new IllegalArgumentException("敲钟榜入口重名");
			String history = "history.suihua-2027.v"+y.getInt(event+"revision",1);
			if (y.contains(history)) throw new IllegalArgumentException("专题历史版本冲突");
			copy(y,"posts.suihua-2027",history);
			y.set(route,source.getStringList(route));
			for (String field : List.of("end","summary","guides.riddle.intro","guides.music.limit","guides.fireworks.status"))
				y.set(event+field,source.get(event+field));
			y.set(event+"revision",y.getInt(event+"revision",1)+1);
			String update = "posts."+id;
			source.getConfigurationSection(update).getValues(true).forEach((key,value)->{
				if (!(value instanceof ConfigurationSection)) y.set(update+"."+key,value);
			});
			y.set(update+".published",time(System.currentTimeMillis()));
		});
	}

	void change(Consumer<YamlConfiguration> operation) {
		try {
			var next = new YamlConfiguration();
			next.loadFromString(data.saveToString());
			operation.accept(next);
			validate(next);
			save(next, file);
			data = next;
			generation++;
		} catch (Exception e) { throw new IllegalArgumentException("未保存，" + e.getMessage(), e); }
	}

	static void save(YamlConfiguration y, Path path) throws IOException {
		var temp = path.resolveSibling(path.getFileName() + ".tmp");
		Files.writeString(temp, y.saveToString());
		Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}

	static void copy(YamlConfiguration y, String from, String to) {
		var src = Objects.requireNonNull(y.getConfigurationSection(from));
		y.set(to, null);
		var dest = y.createSection(to);
		src.getValues(true).forEach((key,value) -> {
			if (!(value instanceof ConfigurationSection)) dest.set(key, value);
		});
	}

	// 只发布指定的内置玩法。冲突时保留运营版本，禁止覆盖草稿和历史。
	void tour(YamlConfiguration city, YamlConfiguration party, YamlConfiguration update) {
		String post = "posts.tour-jump";
		if (data.contains(post)) {
			if (!Objects.equals(data.getString(post + ".title"), update.getString("title")))
				throw new IllegalArgumentException("同名公告冲突");
			return;
		}
		change(y -> {
			if (y.contains("drafts.tour-jump")) throw new IllegalArgumentException("已有同名草稿");
			String now = time(System.currentTimeMillis());
			for (String id : List.of("city", "pillars")) {
				String topic = id.equals("city") ? "suihua-2027" : GameNight.ID;
				String base = "posts." + topic;
				String guide = base + ".guides." + id;
				String steps = guide + ".steps";
				String next = (id.equals("city") ? city : party).getString(steps);
				String old = id.equals("city") ? "点下方前往岁华城。|原地等待传送读秒，期间不要移动或受伤。|沿大街找头顶有「右键选购」的店主，或去西市活动摊。" : "房主可以调柱台、补给、时限、组队和随机事件。|普通模式定时补给。幸运之钓用第九格云海竿右键取物。|靠近中央金砖还有额外补给。最后一分钟向中间靠拢。|最后一人或一队存活即胜。超时优先看生命值，再看与中心的距离。";
				if (!id.equals(y.getString(guide + ".route")) || next == null)
					throw new IllegalArgumentException("指南入口缺失 " + id);
				if (next.equals(y.getString(steps))) continue;
				int rev = y.getInt(base + ".revision");
				String backup = "history." + topic + ".v" + rev;
				if (y.contains(backup) || !old.equals(y.getString(steps)))
					throw new IllegalArgumentException("已有自定义指南或历史版本 " + id);
				copy(y, base, backup);
				y.set(steps, next);
				y.set(base + ".revision", rev + 1);
				y.set(base + ".published", now);
			}
			update.getValues(true).forEach((key, value) -> {
				if (!(value instanceof ConfigurationSection)) y.set(post + "." + key, value);
			});
			y.set(post + ".published", now);
		});
	}

	void release(YamlConfiguration bundled, String id) {
		if (!valid(id)) throw new IllegalArgumentException("无效指南");
		String event = "posts.suihua-2027", guide = event + ".guides." + id;
		String update = "posts.winter-" + id, route = "routes." + id;
		if (!bundled.isConfigurationSection(update) || !LIVE.equals(bundled.getString(guide + ".status"))
			|| !id.equals(bundled.getString(guide + ".route"))) throw new IllegalArgumentException("未内置该玩法");
		if (data.contains(update) && LIVE.equals(data.getString(guide + ".status"))) return;
		change(y -> {
			int rev = y.getInt(event + ".revision");
			String history = "history.suihua-2027.v" + rev;
			boolean newKoiGuide = id.equals("koi") && !y.contains(guide);
			if ((!newKoiGuide && !SOON.equals(y.getString(guide + ".status"))) || y.contains(update) || y.contains(history)
				|| y.contains("drafts.winter-" + id) || y.contains(route) && !y.getStringList(route).equals(bundled.getStringList(route)))
				throw new IllegalArgumentException("运营内容冲突，请人工核对");
			copy(y, event, history);
			y.set(route, bundled.getStringList(route));
			for (String path : List.of(guide, update)) {
				var src = Objects.requireNonNull(bundled.getConfigurationSection(path));
				src.getValues(true).forEach((k,v) -> {
					if (v instanceof ConfigurationSection || k.startsWith("replaces-")) return;
					String field = path + "." + k;
					if (k.equals("status") || !y.contains(field) || Objects.equals(y.getString(field), src.getString("replaces-" + k, null)))
						y.set(field, v);
					else if (k.equals("route") && !v.equals(y.getString(field))) throw new IllegalArgumentException("路由冲突");
				});
			}
			String now = time(System.currentTimeMillis());
			y.set(event + ".revision", rev + 1);
			y.set(event + ".published", now);
			y.set(update + ".published", now);
		});
	}

	static void validate(YamlConfiguration y) {
		GameNight.validate(y);
		if (!y.isConfigurationSection("posts")) throw new IllegalArgumentException("缺少 posts");
		for (String route : keys(y, "routes")) {
			var spec = y.getStringList("routes." + route);
			if (!valid(route) || spec.size() != 3 || !spec.get(1).matches("[a-zA-Z0-9_-]+( [a-zA-Z0-9_.-]+)*") || spec.get(2).isBlank())
				throw new IllegalArgumentException("入口格式有误 " + route);
		}
		for (String root : List.of("posts", "drafts")) for (String id : keys(y, root)) {
			var c = y.getConfigurationSection(root + "." + id);
			if (!valid(id) || c == null || c.getString("title", "").isBlank() || !Set.of("event","update").contains(c.getString("type","")))
				throw new IllegalArgumentException("专题编号、名称或类型有误 " + id);
			if (root.equals("drafts")) continue;
			if (!Set.of("live","archive","withdrawn").contains(c.getString("state","")) || c.getInt("revision",1) < 1)
				throw new IllegalArgumentException("发布状态有误 " + id);
			var p = new Post(id,c);
			p.publishedAt();
			if (p.event() && parse(c.getString("end")) <= parse(c.getString("start"))) throw new IllegalArgumentException("结束须晚于开始");
			if (!p.event() && p.sections().isEmpty()) throw new IllegalArgumentException("请至少填写一项更新内容");
			for (String route : c.getStringList("links"))
				if (!valid(route) || !y.contains("routes." + route)) throw new IllegalArgumentException("未配置入口 " + route);
			for (String guide : p.guides()) {
				var g = p.guide(guide);
				if (!valid(guide) || g == null || g.getString("title", "").isBlank() || !MODES.contains(g.getString("status","")))
					throw new IllegalArgumentException("玩法名称或状态有误 " + guide);
				if (LIVE.equals(g.getString("status")) && (!valid(g.getString("route")) || !y.contains("routes." + g.getString("route",""))))
					throw new IllegalArgumentException("请选择玩法入口 " + guide);
			}
		}
	}
}
