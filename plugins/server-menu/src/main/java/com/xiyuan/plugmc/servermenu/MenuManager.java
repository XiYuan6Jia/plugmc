package com.xiyuan.plugmc.servermenu;

import com.xiyuan.plugmc.ui.MenuSound;
import com.xiyuan.plugmc.ui.MenuOrigin;
import com.xiyuan.plugmc.economy.api.EconomyAuditService;
import com.xiyuan.plugmc.economy.api.EconomyService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class MenuManager {
	private static final Set<String> ACTIONS = Set.of(
		"sound", "balance", "toggle_hud", "message", "player_command", "console_command", "plugin_list",
		"economy_admin", "hub_panel", "mega_panel", "cosmetic_panel", "prompt_command", "daily",
		"vault_panel", "train_panel", "news_panel", "none", "close",
		"hub_economy", "hub_community", "hub_world", "shopkeeper_panel", "stocks_panel", "cloudmachine_panel",
		"overworld_spawn"
	);
	private static final int PLUGIN_PAGE_CAPACITY = 45;
	private static final int CONFIG_VERSION = 18;
	private static final int PREVIOUS_PAGE_SLOT = 47;
	private static final int MAIN_PAGE_SLOT = 49;
	private static final int NEXT_PAGE_SLOT = 51;

	private final ServerMenuPlugin plugin;
	private final EconomyService economy;
	private final ChatPrompt chatPrompt;
	private Map<Integer, MenuButton> buttons = Map.of();
	private ItemStack filler;
	private int size;
	private String title;

	public MenuManager(ServerMenuPlugin plugin, EconomyService economy, ChatPrompt chatPrompt) {
		this.plugin = plugin;
		this.economy = economy;
		this.chatPrompt = chatPrompt;
	}

	public void reload() {
		plugin.reloadConfig();
		mergeDefaultConfig();
		plugin.reloadConfig();
		int rows = plugin.getConfig().getInt("menu.rows", 3);
		if (rows < 1 || rows > 6) {
			throw new IllegalStateException("menu.rows 必须在 1 到 6 之间");
		}
		int loadedSize = rows * 9;
		String loadedTitle = plugin.getConfig().getString("menu.title", "&8服务器菜单");
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			throw new IllegalStateException("config.yml 缺少 menu.items 配置");
		}

		Map<Integer, MenuButton> loadedButtons = new LinkedHashMap<>();
		for (String key : configuredButtons.getKeys(false)) {
			int slot;
			try {
				slot = Integer.parseInt(key);
			} catch (NumberFormatException exception) {
				throw new IllegalStateException("菜单按钮位置必须是数字：" + key, exception);
			}
			if (slot < 0 || slot >= loadedSize) {
				throw new IllegalStateException("菜单按钮位置超出范围：" + key);
			}

			ConfigurationSection section = configuredButtons.getConfigurationSection(key);
			if (section == null) {
				throw new IllegalStateException("菜单按钮配置必须是对象：" + key);
			}
			String materialName = section.getString("material", "");
			Material material = Material.matchMaterial(materialName);
			if (material == null || material.isAir()) {
				throw new IllegalStateException("菜单按钮材质无效，位置：" + key + "，材质：" + materialName);
			}
			String action = section.getString("action", "").toLowerCase(Locale.ROOT);
			if (!ACTIONS.contains(action)) {
				throw new IllegalStateException("菜单按钮动作无效，位置 " + key + "：" + action);
			}
			loadedButtons.put(slot, new MenuButton(
				material,
				section.getString("name", "&f菜单按钮"),
				section.getStringList("lore"),
				action,
				section.getString("value", ""),
				section.getString("permission", "")
			));
		}
		size = loadedSize;
		title = loadedTitle;
		Map<Integer, MenuButton> layout = new LinkedHashMap<>(MenuLayout.main(loadedSize, loadedButtons));
		if (size == 54 && layout.values().stream().noneMatch(b -> b.action().equals("sound"))) {
			layout.putIfAbsent(53, new MenuButton(Material.NOTE_BLOCK, "&b菜单音效 · {sound}",
				List.of("&7仅切换你自己的菜单反馈音", "&e点击切换"), "sound", "", ""));
		}
		buttons = Map.copyOf(layout);
		filler = loadFiller();
	}

	private ItemStack loadFiller() {
		String materialName = plugin.getConfig().getString("menu.filler.material", "");
		if (materialName.isBlank()) {
			return null;
		}
		Material material = Material.matchMaterial(materialName);
		if (material == null || material.isAir()) {
			throw new IllegalStateException("menu.filler.material 无效：" + materialName);
		}
		ItemStack item = new ItemStack(material);
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.displayName(MenuText.component(plugin.getConfig().getString("menu.filler.name", " ")));
			item.setItemMeta(meta);
		}
		return item;
	}

	private void mergeDefaultConfig() {
		YamlConfiguration defaults = new YamlConfiguration();
		InputStream resource = plugin.getResource("config.yml");
		if (resource == null) {
			throw new IllegalStateException("插件 JAR 缺少默认 config.yml");
		}
		try (InputStreamReader reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
			defaults.load(reader);
		} catch (IOException | InvalidConfigurationException exception) {
			throw new IllegalStateException("无法读取 JAR 内的默认 config.yml", exception);
		}

		// v16 起主菜单改成「分类子页」布局，旧主菜单逐项合并的 ensure* 不再适用；
		// 配置版本升级时 migrateConfigVersion 会备份旧文件并用新默认布局替换。
		migrateConfigVersion(defaults);
		ensureCloudMachineButton(defaults);
		ensureOverworldSpawnButton(defaults);
		plugin.saveConfig();
	}

	/**
	 * 「前往主世界出生点」入口：默认放在主菜单槽位 20。
	 * 与既有 ensure* 一致，保留线上自定义按钮；默认槽位被占就找第一个空位，最多扩到 6 行。
	 */
	private void ensureOverworldSpawnButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasSpawn = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "overworld_spawn".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasSpawn) {
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "overworld_spawn".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}
		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9 && slot < 0; candidate++) {
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「主世界出生点」按钮；请手动在 menu.items 留出空位");
			return;
		}
		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「前往主世界出生点」按钮合并到菜单位置 " + slot);
	}

	/**
	 * 把「装备外观」按钮增量合并进已有配置。
	 * 与 ensurePluginListButton 同样的保守策略：优先占用默认槽位（24），
	 * 被占用就找第一个空格；只有菜单真的排满才报错。
	 * 绝不整体重置 menu.items —— 线上配置的按钮顺序与自定义文案必须保留。
	 */
	/**
	 * 把旧版本写进配置、但已经不适合给玩家看的按钮文案换掉。
	 * 只动下面这张表里精确匹配的原文，其余（服主自己改过的）一律不碰。
	 */
	private void migrateBuiltinLore() {
		Map<String, String> replacements = Map.of(
			"&7不影响原版装备栏与属性，取下物品仍在", "&7随时能取下，物品原样回到背包",
			"不影响原版装备栏与属性，取下物品仍在", "随时能取下，物品原样回到背包"
		);
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean changed = false;
		for (String key : configuredButtons.getKeys(false)) {
			String path = "menu.items." + key + ".lore";
			List<String> lore = plugin.getConfig().getStringList(path);
			if (lore.isEmpty()) {
				continue;
			}
			List<String> updated = new ArrayList<>(lore.size());
			for (String line : lore) {
				updated.add(replacements.getOrDefault(line, line));
			}
			if (!updated.equals(lore)) {
				plugin.getConfig().set(path, updated);
				changed = true;
			}
		}
		if (changed) {
			plugin.getLogger().info("已刷新内置按钮文案");
		}
	}

	/**
	 * 把「回收箱」按钮增量合并进已有配置。
	 *
	 * 与 ensureCosmeticButton 同一套保守策略：先试默认槽位，被占就找第一个空格，
	 * 菜单真的排满才报错。绝不整体重置 menu.items —— 服主自己排的顺序必须保留。
	 */
	private void ensureVaultButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasVault = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "vault_panel".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasVault) {
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "vault_panel".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}

		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9; candidate++) {
			if (slot >= 0) {
				break;
			}
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
				break;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「回收箱」按钮；请手动在 menu.items 留出空位");
			return;
		}

		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「回收箱」按钮合并到菜单位置 " + slot);
	}
	/**
	 * 把「我的列车」按钮增量合并进已有配置。
	 *
	 * <p>和另外两个 ensure* 一样的保守策略：先在默认槽位试，被占就找第一个空格，
	 * 排满才 WARN。绝不整体重置 —— 服主自己排的位子必须留着。</p>
	 */
	private void ensureTrainButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasTrain = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "train_panel".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasTrain) {
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "train_panel".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}

		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9 && slot < 0; candidate++) {
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
			}
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「我的列车」按钮；请手动在 menu.items 留出空位");
			return;
		}
		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「我的列车」按钮合并到菜单位置 " + slot);
	}

	/**
	 * 把「星际巨构」按钮增量合并进已有配置；策略与另外几个 ensure* 相同，绝不重置 menu.items。
	 */
	private void ensureMegaButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasMega = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "mega_panel".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasMega) {
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "mega_panel".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}

		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9; candidate++) {
			if (slot >= 0) {
				break;
			}
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
				break;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「星际巨构」按钮；请手动在 menu.items 留出空位");
			return;
		}

		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「星际巨构」按钮合并到菜单位置 " + slot);
	}

	private void ensureCosmeticButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasCosmetic = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "cosmetic_panel".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasCosmetic) {
			migrateBuiltinLore();
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "cosmetic_panel".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}

		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9; candidate++) {
			if (slot >= 0) {
				break;
			}
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
				break;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「装备外观」按钮；请手动在 menu.items 留出空位");
			return;
		}

		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「装备外观」按钮合并到菜单位置 " + slot);
	}

	/**
	 * 把「云端机器」按钮增量合并进已有配置。
	 *
	 * <p>与旧版 ensure* 相同的保守策略：已有 cloudmachine_panel 就跳过；
	 * 默认槽位被占就找第一个空格，最多扩到 6 行；仍排满才打一条 warning。
	 * 绝不整体重置 menu.items。</p>
	 */
	private void ensureCloudMachineButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasCloudMachine = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "cloudmachine_panel".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasCloudMachine) {
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "cloudmachine_panel".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}
		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9 && slot < 0; candidate++) {
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「云端机器」按钮；请手动在 menu.items 留出空位");
			return;
		}
		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「云端机器」按钮合并到菜单位置 " + slot);
	}

	/**
	 * 「服务器新闻」入口：同样只增量合并（优先默认槽位，冲突就找空位），
	 * 不重置线上已有的菜单布局。
	 */
	private void ensureNewsButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			return;
		}
		boolean hasNews = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "news_panel".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasNews) {
			return;
		}
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			return;
		}
		Map.Entry<String, ConfigurationSection> defaultEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "news_panel".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElse(null);
		if (defaultEntry == null) {
			return;
		}
		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9 && slot < 0; candidate++) {
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			plugin.getLogger().warning("菜单已满，未能自动加入「服务器新闻」按钮；请手动在 menu.items 留出空位");
			return;
		}
		plugin.getConfig().set("menu.items." + slot, defaultEntry.getValue().getValues(false));
		plugin.getLogger().info("已将「服务器新闻」按钮合并到菜单位置 " + slot);
	}

	private void ensurePluginListButton(YamlConfiguration defaults) {
		ConfigurationSection configuredButtons = plugin.getConfig().getConfigurationSection("menu.items");
		if (configuredButtons == null) {
			throw new IllegalStateException("config.yml 缺少 menu.items 配置");
		}
		boolean hasPluginList = configuredButtons.getKeys(false).stream()
			.anyMatch(key -> "plugin_list".equalsIgnoreCase(
				plugin.getConfig().getString("menu.items." + key + ".action", "")
			));
		if (hasPluginList) {
			return;
		}

		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons == null) {
			throw new IllegalStateException("JAR 内的默认 config.yml 缺少 menu.items 配置");
		}
		Map.Entry<String, ConfigurationSection> defaultButtonEntry = defaultButtons.getKeys(false).stream()
			.map(key -> Map.entry(key, defaultButtons.getConfigurationSection(key)))
			.filter(entry -> entry.getValue() != null
				&& "plugin_list".equalsIgnoreCase(entry.getValue().getString("action", "")))
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("JAR 默认配置缺少 plugin_list 按钮"));
		ConfigurationSection pluginListButton = defaultButtonEntry.getValue();

		int rows = plugin.getConfig().getInt("menu.rows", 3);
		int slot = -1;
		int defaultSlot = Integer.parseInt(defaultButtonEntry.getKey());
		if (!configuredButtons.getKeys(false).contains(Integer.toString(defaultSlot)) && defaultSlot < rows * 9) {
			slot = defaultSlot;
		}
		for (int candidate = 0; candidate < rows * 9; candidate++) {
			if (slot >= 0) {
				break;
			}
			if (configuredButtons.getConfigurationSection(Integer.toString(candidate)) == null) {
				slot = candidate;
				break;
			}
		}
		if (slot < 0 && rows < 6) {
			slot = rows * 9;
			plugin.getConfig().set("menu.rows", rows + 1);
		}
		if (slot < 0) {
			throw new IllegalStateException("菜单已满，无法添加插件列表按钮；请在 menu.items 中留出一个空位置");
		}

		plugin.getConfig().set("menu.items." + slot, pluginListButton.getValues(false));
		plugin.getLogger().info("已将默认插件列表按钮合并到菜单位置 " + slot);
	}

	/**
	 * 旧版本配置里“即将开放”的占位按钮不会随插件更新自动生效，
	 * 这里直接把 v1 配置升级为当前默认布局（升级前备份原文件）。
	 */
	private void migrateConfigVersion(YamlConfiguration defaults) {
		int currentVersion = plugin.getConfig().getInt("config-version", 1);
		if (currentVersion >= CONFIG_VERSION) {
			return;
		}
		if (currentVersion >= 16) {
			// v17 只新增「云端机器」入口：保留当前分类布局与线上自定义的 menu.items，
			// 仅备份旧文件、推进版本号，按钮由 ensureCloudMachineButton 增量合并。
			backupConfig(currentVersion);
			plugin.getConfig().set("config-version", CONFIG_VERSION);
			plugin.getLogger().info("菜单配置已从 v" + currentVersion + " 升级到 v" + CONFIG_VERSION
				+ "，已保留现有按钮并补充新入口，原配置已备份");
			return;
		}
		backupConfig(currentVersion);
		plugin.getConfig().set("menu.rows", defaults.getInt("menu.rows", 5));
		plugin.getConfig().set("menu.items", null);
		ConfigurationSection defaultButtons = defaults.getConfigurationSection("menu.items");
		if (defaultButtons != null) {
			for (String key : defaultButtons.getKeys(false)) {
				plugin.getConfig().set("menu.items." + key, defaultButtons.get(key));
			}
		}
		plugin.getConfig().set("config-version", CONFIG_VERSION);
		plugin.saveConfig();
		plugin.getLogger().info("菜单配置已从 v" + currentVersion + " 升级到 v" + CONFIG_VERSION
			+ "，原配置已备份");
	}

	private void backupConfig(int version) {
		java.io.File source = new java.io.File(plugin.getDataFolder(), "config.yml");
		if (!source.isFile()) {
			return;
		}
		java.io.File backup = new java.io.File(plugin.getDataFolder(), "config-v" + version + ".backup.yml");
		try {
			java.nio.file.Files.copy(
				source.toPath(),
				backup.toPath(),
				java.nio.file.StandardCopyOption.REPLACE_EXISTING
			);
		} catch (java.io.IOException exception) {
			plugin.getLogger().warning("备份菜单配置失败：" + exception.getMessage());
		}
	}

	public void open(Player player) {
		openSubmenu(player, "main");
	}

	public void openSubmenu(Player player, String id) {
		if (com.xiyuan.plugmc.ui.ArcadeGuard.active(player)) {
			player.performCommand("arcade");
			return;
		}
		String parent = switch (id) {
			case "travel-hub-nav", "travel-mega-nav", "travel-survival-nav" -> "travel-worlds";
			case "travel-worlds" -> "travel";
			case "personal-wallet", "personal-account", "personal-storage" -> "mine-items";
			case "personal-points", "personal-settings", "mine-items", "mine-profile", "mine-production" -> "mine";
			case "econ-shops", "econ-info", "econ-mine", "econ-settings" -> "economy";
			default -> "main";
		};
		tree(player, id, () -> openSubmenu(player, parent));
	}

	private void tree(Player player, String id, Runnable previous) {
		MenuOrigin.clear(plugin, player);
		var page = MenuTree.PAGES.get(id);
		int slots = page.rows() * 9;
		MenuHolder h = new MenuHolder(slots, "&8" + page.title(), Map.of(), MenuHolder.Page.TREE, 0, id);
		fillBackground(h, slots);
		Runnable refresh = () -> tree(player, id, previous);
		boolean root = id.equals("main");
		if (!root) {
			h.button(slots - 9, navigationItem(Material.ARROW, "&e返回上一级"), () -> {
				MenuSound.BACK.play(player);
				previous.run();
			});
			h.button(slots - 5, navigationItem(Material.BARRIER, "&c关闭"), () -> {
				MenuSound.CLOSE.play(player);
				player.closeInventory();
			});
		}
		if (root || id.equals("personal-account") || id.equals("personal-wallet")) {
			var head = createItem(player, new MenuButton(Material.PLAYER_HEAD, "&6" + player.getName(),
				List.of("&7余额 &e{balance}", "&7账户 {frozen_status}", "&7签到 {daily_status}"), "none", "", ""));
			head.editMeta(org.bukkit.inventory.meta.SkullMeta.class, meta -> meta.setOwningPlayer(player));
			h.setButtonItem(root ? 14 : 4, head);
		}
		for (var entry : page.entries()) {
			if (!entry.permission().isEmpty() && !player.hasPermission(entry.permission())) continue;
			String hint = entry.hint();
			if ((entry.target().equals("bulletin") || entry.target().equals("current"))
				&& Bukkit.getPluginManager().isPluginEnabled("bulletin")) {
				var notices = Bukkit.getServicesManager().load(com.xiyuan.plugmc.bulletin.BulletinService.class);
				if (notices != null) hint = entry.target().equals("bulletin")
					? "未读 " + notices.unread(player.getUniqueId()) + " 条" : "正在进行 " + notices.active() + " 项";
			}
			String color = switch (entry.action()) {
				case "planned" -> "&8";
				case "page" -> "&b&l";
				case "daily", "balance" -> "&6";
				default -> "&a";
			};
			var icon = createItem(player, new MenuButton(entry.icon(), color + entry.title(),
				hint.isEmpty() ? List.of() : List.of("&7" + hint), "none", "", ""));
			h.button(entry.slot(), icon, () -> select(player, entry, refresh));
		}
		player.openInventory(h.getInventory());
	}

	private void select(Player player, MenuTree.Entry e, Runnable refresh) {
		if (!e.permission().isEmpty() && !player.hasPermission(e.permission())) {
			unavailable(player, "没有使用此功能的权限。");
			return;
		}
		switch (e.action()) {
			case "page" -> {
				MenuSound.OPEN.play(player);
				tree(player, e.target(), refresh);
			}
			case "planned" -> unavailable(player, e.title() + "尚在规划中。");
			case "sound" -> { MenuSound.toggle(player); refresh.run(); }
			case "toggle_hud" -> {
				plugin.toggleHud(player);
				(plugin.isHudEnabled(player) ? MenuSound.UP : MenuSound.DOWN).play(player);
				refresh.run();
			}
			case "balance" -> {
				MenuSound.REFRESH.play(player);
				player.sendMessage(MenuText.component(replacePlaceholders(player, "&6我的余额 &e{balance}")));
				refresh.run();
			}
			case "daily" -> { player.performCommand("daily"); refresh.run(); }
			case "survival_last_exit" -> plugin.survival().travel(player);
			case "quick_home" -> { MenuSound.OPEN.play(player); quickHome(player, 0, refresh); }
			default -> {
				MenuOrigin.remember(plugin, player, e.target(), refresh);
				if (e.action().startsWith("/")) {
					String command = e.action().substring(1);
					if (command.equals("dash") || command.equals("hub visit")) player.closeInventory();
					if (player.performCommand(command)) MenuSound.OPEN.play(player);
					else unavailable(player, "该功能暂不可用。");
				} else execute(player, new MenuButton(e.icon(), e.title(), List.of(), e.action(), "", e.permission()));
			}
		}
	}

	private void unavailable(Player p, String message) {
		MenuSound.FAIL.play(p);
		p.sendMessage(MenuText.component("&c" + message));
	}

	private void quickHome(Player player, int page, Runnable back) {
		if (!player.hasPermission("sethome.use") || !Bukkit.getPluginManager().isPluginEnabled("sethome")) return;
		var service = Bukkit.getServicesManager().load(com.xiyuan.plugmc.sethome.api.HomeService.class);
		if (service == null) { unavailable(player, "家园服务暂不可用。"); return; }
		var h = panel("我的 Home", "我的传送点", back);
		entries(h, service.names(player.getUniqueId()), page, "尚无家园，可在下方新增",
			next -> quickHome(player, next, back), (slot, name) ->
				h.button(slot, navigationItem(Material.RED_BED, "&a" + name, "&7点击开始传送"),
					() -> runAndClose(player, "home " + name)));
		h.button(48, navigationItem(Material.OAK_DOOR, "&e管理我的家园"), () -> {
			MenuOrigin.remember(plugin, player, "homes", () -> quickHome(player, page, back));
			homes(player, 0);
		});
		h.button(50, navigationItem(Material.EMERALD, "&a在这里新增家园"), () ->
			chatPrompt.request(player, "&e输入新家园名称（1–16 个字）：", input -> {
				if (input.isBlank() || input.length() > 16 || input.chars().anyMatch(Character::isWhitespace)
					|| service.names(player.getUniqueId()).stream().anyMatch(input::equalsIgnoreCase))
					unavailable(player, "名称无效或已存在，请从家园详情更新位置。");
				else player.performCommand("sethome " + input);
				quickHome(player, page, back);
			}));
		show(player, h);
	}

	public void openAdminPanel(Player player) {
		MenuHolder holder = new MenuHolder(54, "&8经济管理", Map.of(), MenuHolder.Page.ADMIN, 0);
		if (filler != null) {
			for (int slot = 0; slot < 54; slot++) {
				holder.setButtonItem(slot, filler.clone());
			}
		}
		EconomyAuditService audit = plugin.auditService();
		if (audit == null) {
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c经济审计不可用（economy 未加载）"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			player.openInventory(holder.getInventory());
			return;
		}

		List<String> stats = audit.statsLines();
		holder.setButtonItem(4, adminItem(Material.PAPER, "&f经济统计", stats));

		List<EconomyAuditService.Check> doctor = audit.doctorChecks();
		boolean doctorOk = doctor.stream().allMatch(EconomyAuditService.Check::passed);
		holder.setButtonItem(20, adminItem(
			doctorOk ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE,
			doctorOk ? "&a账本自检通过" : "&c账本自检异常",
			doctor.stream().map(this::formatCheck).toList()
		));

		List<String> reminders = audit.reminders();
		holder.setButtonItem(24, adminItem(
			reminders.isEmpty() ? Material.CLOCK : Material.BELL,
			reminders.isEmpty() ? "&a无待处理事项" : "&e待处理事项",
			reminders.isEmpty() ? List.of("&7没有到期未结算的挂单") : reminders
		));

		List<EconomyAuditService.Check> selfTest = audit.selfTestChecks();
		long failed = selfTest.stream().filter(check -> !check.passed()).count();
		holder.setButtonItem(31, adminItem(
			failed == 0 ? Material.EMERALD_BLOCK : Material.REDSTONE_BLOCK,
			failed == 0 ? "&a演练全部通过" : "&c演练存在失败项",
			List.of("&7共 " + selfTest.size() + " 项，失败 " + failed + " 项")
		));

		holder.setButtonItem(11, adminItem(Material.GOLD_BLOCK, "&6财政账户", List.of(
			"&7当前余额：&e" + economy.format(audit.treasuryBalance()),
			"&8税收与上架费的主要去向"
		)));
		holder.setButtonItem(13, adminItem(Material.DIAMOND, "&a财政注入", List.of(
			"&7向财政注入活动预算",
			"&e点击后输入金额"
		)));
		holder.setButtonItem(15, adminItem(Material.EMERALD, "&a财政发放", List.of(
			"&7从财政向玩家发放奖励",
			"&e点击后依次输入玩家名与金额"
		)));
		holder.setButtonItem(29, adminItem(Material.ICE, "&b冻结玩家", List.of(
			"&7冻结后该玩家无法支出",
			"&e点击后输入玩家名"
		)));
		holder.setButtonItem(33, adminItem(Material.PACKED_ICE, "&b解冻玩家", List.of(
			"&7恢复该玩家的支出",
			"&e点击后输入玩家名"
		)));
		holder.setButtonItem(37, adminItem(Material.WRITABLE_BOOK, "&e查询流水", List.of(
			"&7查看玩家最近账本流水",
			"&e点击后输入玩家名"
		)));

		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		holder.setButtonItem(53, navigationItem(Material.COMPARATOR, "&b重新检测"));
		player.openInventory(holder.getInventory());
	}

	private void promptTreasuryFund(Player player) {
		chatPrompt.request(player, "&e请输入要注入财政的金额：", input -> {
			if (!player.isOnline()) {
				return;
			}
			player.performCommand("eco treasury fund " + input + " menu");
			openAdminPanel(player);
		});
	}

	private void promptTreasuryPay(Player player) {
		chatPrompt.request(player, "&e请输入要发放奖励的玩家名：", name -> {
			if (!player.isOnline()) {
				return;
			}
			chatPrompt.request(player, "&e请输入发放金额：", amount -> {
				if (!player.isOnline()) {
					return;
				}
				player.performCommand("eco treasury pay " + name + " " + amount + " menu");
				openAdminPanel(player);
			});
		});
	}

	private void promptFreeze(Player player, boolean frozen) {
		chatPrompt.request(player, "&e请输入要" + (frozen ? "冻结" : "解冻") + "的玩家名：", name -> {
			if (!player.isOnline()) {
				return;
			}
			player.performCommand("eco " + (frozen ? "freeze " : "unfreeze ") + name);
			openAdminPanel(player);
		});
	}

	private void promptAudit(Player player) {
		chatPrompt.request(player, "&e请输入要查询流水的玩家名：", name -> {
			if (!player.isOnline()) {
				return;
			}
			player.performCommand("eco audit " + name);
			openAdminPanel(player);
		});
	}

	private String formatCheck(EconomyAuditService.Check check) {
		return (check.passed() ? "&a✔ " : "&c✘ ") + check.name() + " &8" + check.detail();
	}

	private ItemStack adminItem(Material material, String name, List<String> lore) {
		ItemStack item = new ItemStack(material);
		ItemMeta meta = item.getItemMeta();
		if (meta != null) {
			meta.displayName(MenuText.component(name));
			meta.lore(lore.stream().map(MenuText::component).toList());
			item.setItemMeta(meta);
		}
		return item;
	}

	public void openPluginList(Player player, int pageNumber) {
		List<Plugin> plugins = java.util.Arrays.stream(Bukkit.getPluginManager().getPlugins())
			.filter(Plugin::isEnabled)
			.sorted((first, second) -> first.getName().compareToIgnoreCase(second.getName()))
			.toList();
		int pageCount = Math.max(1, (plugins.size() + PLUGIN_PAGE_CAPACITY - 1) / PLUGIN_PAGE_CAPACITY);
		int page = Math.max(0, Math.min(pageNumber, pageCount - 1));
		MenuHolder holder = new MenuHolder(
			54,
			"&8已启用插件 &7(" + (page + 1) + "/" + pageCount + ")",
			Map.of(),
			MenuHolder.Page.PLUGINS,
			page
		);
		if (filler != null) {
			for (int slot = 0; slot < 54; slot++) {
				holder.setButtonItem(slot, filler.clone());
			}
		}
		int start = page * PLUGIN_PAGE_CAPACITY;
		int end = Math.min(start + PLUGIN_PAGE_CAPACITY, plugins.size());
		for (int index = start; index < end; index++) {
			holder.setButtonItem(index - start, createPluginItem(plugins.get(index)));
		}
		if (page > 0) {
			holder.setButtonItem(PREVIOUS_PAGE_SLOT, navigationItem(Material.ARROW, "&e上一页"));
		}
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回活动与资讯"));
		holder.setButtonItem(MAIN_PAGE_SLOT, navigationItem(Material.BARRIER, "&c关闭"));
		if (page + 1 < pageCount) {
			holder.setButtonItem(NEXT_PAGE_SLOT, navigationItem(Material.ARROW, "&e下一页"));
		}
		player.openInventory(holder.getInventory());
	}

	public void handleClick(Player player, MenuHolder holder, int slot) {
		if (slot < 0 || slot >= holder.getInventory().getSize()) return;
		ItemStack clicked = holder.getInventory().getItem(slot);
		if (clicked == null || (filler != null && clicked.isSimilar(filler))) return;
		if (holder.getPage() == MenuHolder.Page.TREE) { holder.click(slot); return; }
		if (holder.getPage() != MenuHolder.Page.MAIN) {
			if (slot == 45) MenuSound.BACK.play(player);
			if (slot == 49) MenuSound.CLOSE.play(player);
			if (slot == 47 || slot == 51) MenuSound.PAGE.play(player);
		}
		if (holder.getPage() == MenuHolder.Page.PANEL) {
			holder.click(slot);
			return;
		}
		if (holder.getPage() == MenuHolder.Page.HUB) {
			switch (slot) {
				case 20 -> runAndClose(player, "hub");
				case 22 -> runAndClose(player, "hub back");
				case 24 -> runAndClose(player, "hub info");
				case 30 -> runAndClose(player, "hub parkour");
				case 32 -> runAndClose(player, "hub visit");
				case 45 -> openSubmenu(player, "travel-hub-nav");
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.STOCKS) {
			switch (slot) {
				case 45 -> openSubmenu(player, "econ-shops");
				case 49 -> player.closeInventory();
				case 53 -> openStocksPanel(player);
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.NEWS) {
			switch (slot) {
				case 45 -> openSubmenu(player, "world");
				case 49 -> player.closeInventory();
				case 53 -> openNewsPanel(player);
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.CLOUD_MACHINE) {
			switch (slot) {
				case 45 -> openSubmenu(player, "mine-production");
				case 49 -> player.closeInventory();
				case 53 -> openCloudMachinePanel(player);
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.COSMETIC) {
			switch (slot) {
				case 45 -> openSubmenu(player, "mine-profile");
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.VAULT) {
			switch (slot) {
				case 20 -> {
					player.closeInventory();
					player.performCommand("vault bind");
				}
				case 22 -> runAndClose(player, "vault info");
				case 30 -> confirm(player, "解除绑定", "解除准星所指回收箱的绑定",
					() -> runAndClose(player, "vault unbind"), () -> openVaultPanel(player));
				case 32 -> runAndClose(player, "vault settle");
				case 45 -> openSubmenu(player, "econ-shops");
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.ADMIN) {
			if (!player.hasPermission("server-menu.admin")) {
				MenuSound.FAIL.play(player);
				openSubmenu(player, "economy");
				return;
			}
			switch (slot) {
				case 13 -> promptTreasuryFund(player);
				case 15 -> promptTreasuryPay(player);
				case 29 -> promptFreeze(player, true);
				case 33 -> promptFreeze(player, false);
				case 37 -> promptAudit(player);
				case 45 -> player.performCommand("admin-menu");
				case 49 -> player.closeInventory();
				case 53 -> openAdminPanel(player);
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.PLUGINS) {
			switch (slot) {
				case PREVIOUS_PAGE_SLOT -> openPluginList(player, holder.getPageNumber() - 1);
				case 45 -> openSubmenu(player, "world");
				case MAIN_PAGE_SLOT -> player.closeInventory();
				case NEXT_PAGE_SLOT -> openPluginList(player, holder.getPageNumber() + 1);
				default -> {
				}
			}
			return;
		}
		MenuButton button = holder.getButton(slot);
		if (button != null) {
			execute(player, button);
		}
	}

	public void execute(Player player, MenuButton button) {
		if (!button.permission().isBlank() && !player.hasPermission(button.permission())) {
			MenuSound.FAIL.play(player);
			player.sendMessage(MenuText.component("&c你没有权限使用此功能。"));
			return;
		}

		String value = replacePlaceholders(player, button.value());
		switch (button.action()) {
			case "none", "daily", "sound", "toggle_hud", "prompt_command" -> { }
			case "close" -> MenuSound.CLOSE.play(player);
			default -> MenuSound.OPEN.play(player);
		}
		switch (button.action()) {
			case "sound" -> {
				MenuSound.toggle(player);
				open(player);
			}
			case "balance" -> {
				player.sendMessage(MenuText.component("&6你的余额：&e"
					+ economy.format(economy.getBalance(player.getUniqueId()))));
			}
			case "toggle_hud" -> {
				plugin.toggleHud(player);
				(plugin.isHudEnabled(player) ? MenuSound.UP : MenuSound.DOWN).play(player);
				player.sendMessage(MenuText.component("&a金币 HUD 已"
					+ (plugin.isHudEnabled(player) ? "开启。" : "关闭。")));
				open(player);
			}
			case "message" -> player.sendMessage(MenuText.component(value));
			case "none" -> {
			}
			case "close" -> player.closeInventory();
			case "plugin_list" -> openPluginList(player, 0);
			case "economy_admin" -> openAdminPanel(player);
			case "hub_panel" -> openHubPanel(player);
			case "mega_panel" -> openMegaPanel(player);
			case "cosmetic_panel" -> openCosmeticPanel(player);
			case "vault_panel" -> openVaultPanel(player);
			case "train_panel" -> openTrainPanel(player, 0);
			case "homes" -> homes(player, 0);
			case "ride" -> rides(player, 0);
			case "alerts" -> alerts(player);
			case "help" -> help(player);
			case "news_panel" -> openNewsPanel(player);
			case "shopkeeper_panel" -> openShopkeeperPanel(player);
			case "stocks_panel" -> openStocksPanel(player);
			case "cloudmachine_panel" -> openCloudMachinePanel(player);
			case "overworld_spawn" -> teleportToOverworldSpawn(player);
			case "hub_economy" -> openSubmenu(player, "economy");
			case "hub_community" -> openSubmenu(player, "community");
			case "hub_world" -> openSubmenu(player, "world");
			case "daily" -> { player.performCommand("daily"); open(player); }
			case "prompt_command" -> {
				if (value.isBlank()) {
					player.sendMessage(MenuText.component("&c该按钮缺少命令模板。"));
					return;
				}
				chatPrompt.request(player, "&e请输入：", input -> {
					if (!player.isOnline()) {
						return;
					}
					if (input.isBlank()) {
						player.sendMessage(MenuText.component("&c输入不能为空。"));
						open(player);
						return;
					}
					if (value.contains("{input}")) {
						player.performCommand(stripSlash(value.replace("{input}", input)));
					} else {
						player.performCommand(stripSlash(value) + " " + input);
					}
					open(player);
				});
			}
			case "player_command" -> player.performCommand(stripSlash(value));
			case "console_command" -> plugin.getServer().dispatchCommand(
				plugin.getServer().getConsoleSender(),
				stripSlash(value)
			);
			default -> throw new IllegalStateException("未处理的菜单动作：" + button.action());
		}
	}

	private void runAndClose(Player player, String command) {
		MenuSound.CONFIRM.play(player);
		player.closeInventory();
		player.performCommand(command);
	}

	/** 传送到原版主世界（minecraft:overworld）的当前出生点，不走 /hub 或 /spawn。 */
	void teleportToOverworldSpawn(Player player) {
		World overworld = Bukkit.getWorld(NamespacedKey.minecraft("overworld"));
		if (overworld == null) {
			MenuSound.FAIL.play(player);
			player.sendMessage(MenuText.component("&c主世界尚未加载，暂时无法传送。"));
			return;
		}
		Location target = overworld.getSpawnLocation().clone();
		player.closeInventory();
		org.bukkit.GameMode mode = player.getGameMode();
		boolean stopFlight = (mode == org.bukkit.GameMode.SURVIVAL || mode == org.bukkit.GameMode.ADVENTURE)
			&& (player.isFlying() || player.getAllowFlight());
		if (stopFlight) {
			player.setFlying(false);
			player.setAllowFlight(false);
		}
		if (!player.teleport(target)) {
			if (stopFlight) {
				player.setAllowFlight(true);
				player.setFlying(true);
			}
			MenuSound.FAIL.play(player);
			player.sendMessage(MenuText.component("&c传送未完成，请稍后再试；若正在小游戏或工坊中，请先退出。"));
			return;
		}
		MenuSound.SUCCESS.play(player);
		player.sendMessage(MenuText.component("&a已传送到 &f主世界出生点&a，可以开始生存探索了。"));
	}

	/**
	 * 大厅子页仅保留玩家功能。
	 */
	public void openHubPanel(Player player) {
		MenuHolder holder = new MenuHolder(54, "&8主城大厅", Map.of(), MenuHolder.Page.HUB, 0);
		if (filler != null) {
			for (int slot = 0; slot < 54; slot++) {
				holder.setButtonItem(slot, filler.clone());
			}
		}
		boolean installed = plugin.getServer().getPluginManager().isPluginEnabled("hub");
		if (!installed) {
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c主城暂时不可用"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			player.openInventory(holder.getInventory());
			return;
		}

		holder.setButtonItem(4, adminItem(Material.NETHER_STAR, "&6主城大厅", List.of(
			"&7独立虚空维度，安全无怪",
			"&7进入后随时可以回到传送前的位置",
			"&e入城后可点击地名切换景点"
		)));
		holder.setButtonItem(20, adminItem(Material.LODESTONE, "&a进入主城大厅", List.of(
			"&7传送到大厅出生点",
			"&8点击进入"
		)));
		holder.setButtonItem(22, adminItem(Material.COMPASS, "&e返回原位置", List.of(
			"&7回到进入主城前的位置",
			"&8位置已保存，重启后仍可用"
		)));
		holder.setButtonItem(24, adminItem(Material.MAP, "&b主城信息", List.of(
			"&7维度名、出生点与在线人数",
			"&8结果显示在聊天栏"
		)));
		holder.setButtonItem(32, navigationItem(Material.MAP, "&6岁华城导览",
			"&7灯市、承天殿、西市商街、游艺楼",
			"&7花桥、钟阁和登楼观景",
			"&e点击在聊天栏选择目的地"));
		holder.setButtonItem(30, adminItem(Material.FEATHER, "&a跑酷挑战", List.of(
			"&7前往城外跑酷起点",
			"&7踩金色方块记录检查点，踩钻石块冲线",
			"&8点击开始计时"
		)));
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
	}

	public void openMegaPanel(Player player) {
		player.performCommand("mega menu");
	}

	/**
	 * 回收箱入口：说明 + 代玩家执行一次 /vault。
	 *
	 * 绑定目标只能是玩家准星指着的那个方块，菜单里没法替他选，
	 * 所以按钮只代他敲一次命令，选哪个箱子仍然由他自己决定。
	 */
	public void openVaultPanel(Player player) {
		MenuHolder holder = new MenuHolder(54, "&8回收箱", Map.of(), MenuHolder.Page.VAULT, 0);
		if (filler != null) {
			for (int slot = 0; slot < 54; slot++) {
				holder.setButtonItem(slot, filler.clone());
			}
		}
		holder.setButtonItem(4, navigationItem(Material.HOPPER, "&6回收箱"));
		holder.setButtonItem(20, navigationItem(Material.CHEST, "&a绑定箱子或木桶", "&7先对准目标容器，再点击绑定"));
		holder.setButtonItem(22, navigationItem(Material.MAP, "&b查看绑定信息", "&7查看准星所指的回收箱"));
		holder.setButtonItem(32, navigationItem(Material.GOLD_INGOT, "&6立即结算", "&7结算目标回收箱内可回收的物品"));
		holder.setButtonItem(24, navigationItem(Material.WRITABLE_BOOK,
			"&e怎么运作",
			"&7别人往里放的物品会自动结算：",
			"&7能进建材银行的换成额度，",
			"&7其余的卖到官方商店，",
			"&7收益全部记在你的账上。",
			"&7两边都不收的会留在箱子里。"
		));
		holder.setButtonItem(30, navigationItem(Material.BARRIER,
			"&c解除绑定",
			"&7选择后需再次确认"
		));
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
	}
	/**
	 * 装备外观入口：直接把 cosmetic 插件的外观界面推给玩家。
	 * 菜单只负责导航，槽位渲染与物品读写全部留在 cosmetic 内部，
	 * 这样两个插件之间不需要相互依赖（server-menu 只 depend economy）。
	 */
	public void openCosmeticPanel(Player player) {
		if (!plugin.getServer().getPluginManager().isPluginEnabled("cosmetic")) {
			MenuHolder holder = new MenuHolder(54, "&8装备外观", Map.of(), MenuHolder.Page.COSMETIC, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c这个功能暂时不可用"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			player.openInventory(holder.getInventory());
			return;
		}

		player.performCommand("cosmetic");
	}

	private MenuHolder panel(String title, String back, Runnable previous) {
		MenuHolder h = new MenuHolder(54, "&8" + title, Map.of(), MenuHolder.Page.PANEL, 0);
		fillBackground(h, 54);
		h.button(45, navigationItem(Material.ARROW, "&e返回" + back), previous);
		return h;
	}

	private void show(Player player, MenuHolder h) {
		h.button(49, navigationItem(Material.BARRIER, "&c关闭"), player::closeInventory);
		player.openInventory(h.getInventory());
	}

	void rebuild(Player player) {
		confirm(player, "重建大厅", "将清空大厅范围内的方块并重新生成建筑", () -> {
			if (player.hasPermission("admin-menu.use") && player.hasPermission("hub.admin")) runAndClose(player, "hub build");
		}, () -> player.performCommand("admin-menu"));
	}

	private void confirm(Player player, String title, String warning, Runnable accept, Runnable cancel) {
		MenuSound.CONFIRM.play(player);
		MenuHolder h = panel("确认 » " + title, "上一步", cancel);
		h.setButtonItem(4, navigationItem(Material.PAPER, "&6" + title, "&7" + warning));
		h.button(20, navigationItem(Material.LIME_WOOL, "&a取消并返回"), () -> {
			MenuSound.CANCEL.play(player);
			cancel.run();
		});
		h.button(24, navigationItem(Material.RED_WOOL, "&c确认" + title, "&7" + warning), accept);
		show(player, h);
	}

	private <T> void entries(MenuHolder h, List<T> items, int page, String empty,
							 java.util.function.IntConsumer change, java.util.function.BiConsumer<Integer, T> render) {
		int pages = Math.max(1, (items.size() + 27) / 28);
		int current = Math.clamp(page, 0, pages - 1);
		int start = current * 28;
		int count = Math.min(28, items.size() - start);
		if (count == 0) h.setButtonItem(22, navigationItem(Material.GRAY_DYE, "&7" + empty));
		for (int i = 0; i < count; i++) render.accept(MenuLayout.content(i, count), items.get(start + i));
		if (current > 0) h.button(47, navigationItem(Material.ARROW, "&e上一页"), () -> change.accept(current - 1));
		if (current + 1 < pages) h.button(51, navigationItem(Material.ARROW, "&e下一页"), () -> change.accept(current + 1));
		if (pages > 1) h.setButtonItem(53, navigationItem(Material.PAPER, "&f第 " + (current + 1) + " / " + pages + " 页"));
	}

	private void homes(Player player, int page) {
		if (!player.hasPermission("sethome.use") || !Bukkit.getPluginManager().isPluginEnabled("sethome")) return;
		var service = Bukkit.getServicesManager().load(com.xiyuan.plugmc.sethome.api.HomeService.class);
		if (service == null) {
			player.sendMessage(MenuText.component("&c家园服务暂不可用。"));
			return;
		}
		MenuHolder h = panel("我的家园", "我的传送点", () -> { if (!MenuOrigin.back(player, "homes", "train", "ride")) openSubmenu(player, "personal-points"); });
		h.setButtonItem(4, navigationItem(Material.RED_BED, "&a我的家园", "&7点击家园查看传送和管理选项"));
		entries(h, service.names(player.getUniqueId()), page, "还没有家园，点击下方绿宝石设置",
			next -> homes(player, next), (slot, name) -> {
				var loc = service.home(player.getUniqueId(), name);
				String position = loc == null ? "世界未加载" : loc.getWorld().getName() + " · "
					+ loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ();
				h.button(slot, navigationItem(Material.OAK_DOOR, "&f" + name, "&7" + position, "&e点击管理"),
					() -> homeDetail(player, name, page));
			});
		h.button(48, navigationItem(Material.EMERALD, "&a新增家园", "&7聊天输入名称，记录当前位置"), () ->
			chatPrompt.request(player, "&e输入新家园名称（1–16 个字）：", input -> {
				if (input.isBlank() || input.chars().anyMatch(Character::isWhitespace)
					|| service.names(player.getUniqueId()).stream().anyMatch(input::equalsIgnoreCase)) {
					player.sendMessage(MenuText.component("&c名字无效或已存在，请从家园详情更新位置。"));
				} else {
					player.performCommand("sethome " + input);
				}
				homes(player, page);
			}));
		h.button(50, navigationItem(Material.RECOVERY_COMPASS, "&b返回死亡点", "&7传送至上次死亡的位置"),
			() -> runAndClose(player, "deathpoint"));
		show(player, h);
	}

	private void homeDetail(Player player, String name, int page) {
		Runnable back = () -> homes(player, page);
		MenuSound.OPEN.play(player);
		MenuHolder h = panel("家园 » " + name, "我的家园", back);
		h.button(20, navigationItem(Material.ENDER_PEARL, "&a传送到 " + name), () -> runAndClose(player, "home " + name));
		h.button(22, navigationItem(Material.COMPASS, "&e更新位置", "&7将此家园改到你脚下，需确认"), () ->
			confirm(player, "更新 " + name, "原坐标将被当前位置覆盖", () -> {
				player.performCommand("sethome " + name);
				back.run();
			}, () -> homeDetail(player, name, page)));
		h.button(24, navigationItem(Material.RED_DYE, "&c删除家园", "&7需要再次确认"), () ->
			confirm(player, "删除 " + name, "删除后无法通过此家园传送", () -> {
				player.performCommand("delhome " + name);
				back.run();
			}, () -> homeDetail(player, name, page)));
		show(player, h);
	}

	private void rides(Player player, int page) {
		MenuHolder h = panel("玩家骑乘", "我的传送点", () -> { if (!MenuOrigin.back(player, "homes", "train", "ride")) openSubmenu(player, "personal-points"); });
		var targets = Bukkit.getOnlinePlayers().stream().filter(p -> p != player && player.canSee(p))
			.sorted(java.util.Comparator.comparing(Player::getName)).toList();
		h.setButtonItem(4, navigationItem(Material.SADDLE, "&b玩家骑乘", "&7选择在线玩家"));
		entries(h, targets, page, "暂无其他在线玩家", next -> rides(player, next), (slot, target) ->
			h.button(slot, navigationItem(Material.PLAYER_HEAD, "&f" + target.getName(), "&e点击骑乘"),
				() -> runAndClose(player, "ride " + target.getName())));
		h.button(48, navigationItem(Material.OAK_DOOR, "&e下来"), () -> runAndClose(player, "ride off"));
		show(player, h);
	}

	private void alerts(Player player) {
		MenuHolder h = panel("低血量提示音", "个人设置", () -> { if (!MenuOrigin.back(player, "alerts")) openSubmenu(player, "personal-settings"); });
		h.setButtonItem(4, navigationItem(Material.NOTE_BLOCK, "&d低血量提示音", "&7只有你能听到，需接受服务器资源包"));
		h.button(20, navigationItem(Material.LEVER, "&a切换开关"), () -> player.performCommand("lowhp toggle"));
		h.button(22, navigationItem(Material.JUKEBOX, "&e试听一次"), () -> player.performCommand("lowhp test"));
		h.button(24, navigationItem(Material.REDSTONE, "&c停止播放"), () -> player.performCommand("lowhp stop"));
		h.button(30, navigationItem(Material.BOOK, "&b查看状态"), () -> runAndClose(player, "lowhp status"));
		show(player, h);
	}

	private void help(Player player) {
		MenuHolder h = panel("服务器帮助", "活动与资讯", () -> openSubmenu(player, "world"));
		h.setButtonItem(4, navigationItem(Material.BOOK, "&6菜单操作", "&fShift + F &7随时打开主菜单",
			"&7悬停查看说明，点击图标进入", "&7箭头返回上级，屏障关闭界面"));
		h.button(30, navigationItem(Material.CLOCK, "&b睡眠投票状态"), () -> runAndClose(player, "sleepvote status"));
		h.button(32, navigationItem(Material.GOAT_HORN, "&6山羊角列表"), () -> runAndClose(player, "goathorn list"));
		show(player, h);
	}

	private void openTrainPanel(Player player, int page) {
		MenuHolder h = panel("我的列车", "我的传送点", () -> { if (!MenuOrigin.back(player, "homes", "train", "ride")) openSubmenu(player, "personal-points"); });
		TrainBridge bridge = trainBridge();
		if (bridge == null || !player.hasPermission("train.use")) {
			h.setButtonItem(22, navigationItem(Material.GRAY_DYE, "&7列车功能暂不可用"));
		} else {
			var mine = bridge.linesOf(player.getUniqueId());
			h.setButtonItem(4, navigationItem(Material.MINECART, "&6我的列车 · " + mine.size() + " 条", "&7点击列车配置路线和间距"));
			entries(h, mine, page, "还没有列车，请先连接矿车", next -> openTrainPanel(player, next),
				(slot, line) -> h.button(slot, trainLineItem(line), () -> { MenuSound.OPEN.play(player); openTrainLine(player, line.name(), page); }));
			h.button(48, navigationItem(Material.LEAD, "&a登记身旁的列车", "&7用拴绳连接矿车，动力矿车放在一端",
				"&7站在车旁，点击后输入名称"), () -> chatPrompt.request(player, "&e输入列车名（最多 16 个字）：", name -> {
					if (!name.isBlank() && name.chars().noneMatch(Character::isWhitespace)) player.performCommand("train line create " + name);
					else player.sendMessage(MenuText.component("&c列车名不能为空或包含空格。"));
					openTrainPanel(player, page);
				}));
		}
		show(player, h);
	}

	private void openTrainLine(Player player, String name, int page) {
		TrainBridge bridge = trainBridge();
		var line = bridge == null ? null : bridge.lineOf(player.getUniqueId(), name);
		if (line == null || !player.hasPermission("train.use")) {
			openTrainPanel(player, page);
			return;
		}
		Runnable refresh = () -> openTrainLine(player, name, page);
		MenuHolder h = panel("列车 » " + name, "列车列表", () -> openTrainPanel(player, page));
		h.setButtonItem(4, trainLineItem(line));
		h.button(20, navigationItem(Material.LEVER, line.running() ? "&c停止" : "&a出发", "&7按绑定路线逐站运行"), () -> {
			report(player, line.running() ? bridge.stop(player, name) : bridge.start(player, name));
			refresh.run();
		});
		h.button(22, navigationItem(Material.COMPASS, "&e选择路线", "&7当前 " + (line.routeName().isBlank() ? "未绑定" : line.routeName())),
			() -> { MenuSound.OPEN.play(player); routes(player, name, 0, refresh); });
		double next = nextSpacing(line.spacing());
		h.button(24, navigationItem(Material.RAIL, "&e调整车厢间距", "&7点击设为 " + next + " 格"), () -> {
			var result = bridge.setSpacing(player, name, next);
			if (result.ok()) {
				MenuSound.change(player, line.spacing(), next);
				player.sendMessage(MenuText.component("&a" + result.message()));
			} else report(player, result);
			refresh.run();
		});
		h.button(40, navigationItem(Material.RED_DYE, "&c删除列车登记", "&7保留矿车，需要再次确认"), () ->
			confirm(player, "删除列车 " + name, "只删除登记，保留矿车", () -> {
				report(player, bridge.delete(player, name));
				openTrainPanel(player, page);
			}, refresh));
		show(player, h);
	}

	private void routes(Player player, String name, int page, Runnable back) {
		TrainBridge bridge = trainBridge();
		if (bridge == null || bridge.lineOf(player.getUniqueId(), name) == null) {
			back.run();
			return;
		}
		MenuHolder h = panel("选择路线 » " + name, "列车详情", back);
		h.setButtonItem(4, navigationItem(Material.COMPASS, "&6选择路线", "&7点击路线即可绑定"));
		entries(h, bridge.routeNames(), page, "暂无可选路线", next -> routes(player, name, next, back),
			(slot, route) -> h.button(slot, navigationItem(Material.MAP, "&e" + route, "&7绑定到 " + name), () -> {
				report(player, bridge.setRoute(player, name, route));
				back.run();
			}));
		h.button(50, navigationItem(Material.RED_DYE, "&c解绑路线", "&7解绑后只能手动驾驶"), () -> {
			report(player, bridge.setRoute(player, name, ""));
			back.run();
		});
		show(player, h);
	}

	/** 阿福的铺子入口：通过 shopkeeper 的公开服务直接打开它的 GUI，不需要玩家输入命令。 */
	private void openShopkeeperPanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.shopkeeper.ShopkeeperMenuService> reg = Bukkit.getPluginManager().isPluginEnabled("shopkeeper")
				? Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.shopkeeper.ShopkeeperMenuService.class) : null;
		if (reg == null || reg.getProvider() == null) {
			player.sendMessage(MenuText.component("&c阿福的铺子暂时不可用（shopkeeper 未加载）。"));
			return;
		}
		reg.getProvider().openShopMenu(player);
	}

	/**
	 * 虚拟公司交易所入口：委托给 stocks 插件自己的可视化界面；stocks 未加载时给出占位提示。
	 * 只在 server-menu 的编译期引用 StockMenuService，运行时按服务注册查找。
	 */
	public void openStocksPanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.stocks.StockMenuService> registration =
			Bukkit.getPluginManager().isPluginEnabled("stocks")
				? Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.stocks.StockMenuService.class) : null;
		if (registration == null || registration.getProvider() == null) {
			MenuHolder holder = new MenuHolder(54, "&8虚拟公司交易所", Map.of(), MenuHolder.Page.STOCKS, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c虚拟公司交易所暂时不可用",
				"&7stocks 插件目前没有运行"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回上一级"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			holder.setButtonItem(53, navigationItem(Material.COMPASS, "&b重新检测"));
			player.openInventory(holder.getInventory());
			return;
		}
		registration.getProvider().openMarket(player);
	}

	/**
	 * 云端机器入口：通过 ServicesManager 取 cloudmachine 的公开服务，由它打开自己的主界面。
	 * cloudmachine 未加载或服务未注册时打开占位页，玩家可返回、关闭或重新检测。
	 */
	public void openCloudMachinePanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.cloudmachine.CloudMenuService> registration =
			Bukkit.getPluginManager().isPluginEnabled("cloudmachine")
				? Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.cloudmachine.CloudMenuService.class) : null;
		if (registration == null || registration.getProvider() == null) {
			MenuHolder holder = new MenuHolder(54, "&8云端机器", Map.of(), MenuHolder.Page.CLOUD_MACHINE, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c云端机器暂时不可用",
				"&7云端机器服务尚未就绪，请稍后再试"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回活动与资讯"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			holder.setButtonItem(53, navigationItem(Material.COMPASS, "&b重新检测"));
			player.openInventory(holder.getInventory());
			return;
		}
		registration.getProvider().openMain(player);
	}

	/**
	 * 服务器新闻入口：委托给 news 插件自己的界面；news 未加载时给出占位提示。
	 * 只在 server-menu 的编译期 API 里引用 NewsService，不需要强依赖。
	 */
	public void openNewsPanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.news.api.NewsService> registration =
			Bukkit.getPluginManager().isPluginEnabled("news")
				? Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.news.api.NewsService.class) : null;
		if (registration == null || registration.getProvider() == null) {
			MenuHolder holder = new MenuHolder(54, "&8服务器新闻", Map.of(), MenuHolder.Page.NEWS, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c服务器新闻暂时不可用",
				"&7新闻插件目前没有运行"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回活动与资讯"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			holder.setButtonItem(53, navigationItem(Material.COMPASS, "&b重新检测"));
			player.openInventory(holder.getInventory());
			return;
		}
		player.performCommand("news");
	}

	/** 列表里的一条列车。 */
	private ItemStack trainLineItem(com.xiyuan.plugmc.train.api.TrainService.LineView line) {
		List<String> lore = new ArrayList<>();
		lore.add("&7车厢 " + line.cars() + " 节");
		lore.add("&7路线 " + (line.routeName().isBlank() ? "未绑" : line.routeName()));
		lore.add("&7间距 " + (line.spacing() > 0
			? String.format(Locale.ROOT, "%.2f", line.spacing()) + " 格" : "默认"));
		lore.add(line.running() ? "&a行驶中" : "&8已停");
		lore.add("&8点一下配置这列车");
		return navigationItem(line.running() ? Material.MINECART : Material.CHEST_MINECART,
			"&6" + line.name(), lore.toArray(new String[0]));
	}

	private static double nextSpacing(double current) {
		double[] steps = {0.5, 0.7, 0.9, 1.0};
		for (double step : steps) {
			if (current < step - 1.0e-6) {
				return step;
			}
		}
		return steps[0];
	}

	private void report(Player player, com.xiyuan.plugmc.train.api.TrainService.Result result) {
		MenuSound.result(player, result.ok());
		player.sendMessage(MenuText.component((result.ok() ? "&a" : "&c") + result.message()));
	}

	private void fillBackground(MenuHolder holder, int size) {
		if (filler == null) {
			return;
		}
		for (int slot = 0; slot < size; slot++) {
			holder.setButtonItem(slot, filler.clone());
		}
	}

	/**
	 * 取 {@code TrainService}，拿不到就返回 null。
	 *
	 * <p>用反射式的服务查找而不是编译期依赖 train 插件：菜单要能在没有列车插件时照常工作
	 * （只显示「暂时不可用」），而不是整个起不来。train 是 softdepend。</p>
	 */
	private TrainBridge trainBridge() {
		if (!Bukkit.getPluginManager().isPluginEnabled("train")) return null;
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.train.api.TrainService> registration =
			Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.train.api.TrainService.class);
		if (registration == null) {
			return null;
		}
		com.xiyuan.plugmc.train.api.TrainService service = registration.getProvider();
		return service == null ? null : new TrainBridge(service);
	}

	private ItemStack createItem(Player player, MenuButton button) {
		ItemStack item = new ItemStack(button.material());
		ItemMeta meta = item.getItemMeta();
		meta.displayName(MenuText.component(replacePlaceholders(player, button.name())));
		List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
		for (String line : button.lore()) {
			lore.add(MenuText.component(replacePlaceholders(player, line)));
		}
		if (!lore.isEmpty()) {
			meta.lore(lore);
		}
		item.setItemMeta(meta);
		return item;
	}

	private ItemStack createPluginItem(Plugin serverPlugin) {
		PluginDescriptionFile description = serverPlugin.getDescription();
		ItemStack item = new ItemStack(Material.PAPER);
		ItemMeta meta = item.getItemMeta();
		meta.displayName(MenuText.component("&b" + description.getName() + " &7v" + description.getVersion()));
		List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
		String summary = description.getDescription();
		lore.add(MenuText.component("&7功能：&f"
			+ (summary == null || summary.isBlank() ? "暂无说明" : summary)));

		Map<String, Map<String, Object>> commands = description.getCommands();
		if (commands == null || commands.isEmpty()) {
			lore.add(MenuText.component("&7用法：&f暂无命令"));
		} else {
			for (Map.Entry<String, Map<String, Object>> entry : commands.entrySet()) {
				String usage = stringValue(entry.getValue().get("usage"), "/" + entry.getKey());
				String commandDescription = stringValue(entry.getValue().get("description"), "");
				lore.add(MenuText.component("&7用法：&e" + usage));
				if (!commandDescription.isBlank()) {
					lore.add(MenuText.component("&8" + commandDescription));
				}
			}
		}
		meta.lore(lore);
		item.setItemMeta(meta);
		return item;
	}

	private ItemStack navigationItem(Material material, String name) {
		ItemStack item = new ItemStack(material);
		ItemMeta meta = item.getItemMeta();
		meta.displayName(MenuText.component(name));
		item.setItemMeta(meta);
		return item;
	}	
	/**
	 * 带说明文字的导航项。name 是第一行，lore 逐行作为灰色说明。
	 */
	private ItemStack navigationItem(Material material, String name, String... lore) {
		ItemStack item = navigationItem(material, name);
		if (lore.length == 0) {
			return item;
		}
		ItemMeta meta = item.getItemMeta();
		java.util.List<net.kyori.adventure.text.Component> lines = new java.util.ArrayList<>();
		for (String line : lore) {
			lines.add(MenuText.component(line));
		}
		meta.lore(lines);
		item.setItemMeta(meta);
		return item;
	}

	private String stringValue(Object value, String fallback) {
		return value instanceof String text && !text.isBlank() ? text : fallback;
	}

	private String replacePlaceholders(Player player, String text) {
		if (!text.contains("{")) return text;
		String status = plugin.isHudEnabled(player) ? "&a开启" : "&c关闭";
		EconomyAuditService audit = plugin.auditService();
		String daily = audit == null ? "&8不可用" : audit.dailyStatus(player.getUniqueId());
		String frozen = audit != null && audit.isFrozen(player.getUniqueId()) ? "&c已冻结" : "&a正常";
		String treasury = audit == null ? "&8不可用" : economy.format(audit.treasuryBalance());
		return text
			.replace("{sound}", MenuSound.enabled(player) ? "&a开启" : "&c关闭")
			.replace("{player}", player.getName())
			.replace("{balance}", economy.format(economy.getBalance(player.getUniqueId())))
			.replace("{hud_status}", status)
			.replace("{daily_status}", daily)
			.replace("{frozen_status}", frozen)
			.replace("{treasury}", treasury);
	}

	private String stripSlash(String command) {
		return command.startsWith("/") ? command.substring(1) : command;
	}
}
