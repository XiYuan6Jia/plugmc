package com.xiyuan.plugmc.servermenu;

import com.xiyuan.plugmc.economy.api.EconomyAuditService;
import com.xiyuan.plugmc.economy.api.EconomyService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
		"balance", "toggle_hud", "message", "player_command", "console_command", "plugin_list",
		"economy_admin", "hub_panel", "mega_panel", "cosmetic_panel", "prompt_command", "daily",
		"vault_panel", "train_panel", "news_panel", "none", "close",
		"hub_economy", "hub_community", "hub_world", "shopkeeper_panel", "stocks_panel", "cloudmachine_panel"
	);
	private static final int PLUGIN_PAGE_CAPACITY = 45;
	private static final int CONFIG_VERSION = 17;
	private static final int PREVIOUS_PAGE_SLOT = 45;
	private static final int MAIN_PAGE_SLOT = 49;
	private static final int NEXT_PAGE_SLOT = 53;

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
		buttons = Map.copyOf(loadedButtons);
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
		plugin.saveConfig();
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
		MenuHolder holder = new MenuHolder(size, title, buttons, MenuHolder.Page.MAIN, 0);
		if (filler != null) {
			for (int slot = 0; slot < size; slot++) {
				holder.setButtonItem(slot, filler.clone());
			}
		}
		for (Map.Entry<Integer, MenuButton> entry : buttons.entrySet()) {
			holder.setButtonItem(entry.getKey(), createItem(player, entry.getValue()));
		}
		player.openInventory(holder.getInventory());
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
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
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

		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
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
		holder.setButtonItem(MAIN_PAGE_SLOT, navigationItem(Material.BARRIER, "&c返回菜单"));
		if (page + 1 < pageCount) {
			holder.setButtonItem(NEXT_PAGE_SLOT, navigationItem(Material.ARROW, "&e下一页"));
		}
		player.openInventory(holder.getInventory());
	}

	public void handleClick(Player player, MenuHolder holder, int slot) {
		if (holder.getPage() == MenuHolder.Page.SUBPAGE) {
			switch (slot) {
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				case 48 -> openSubmenu(player, holder.getSubject(), holder.getPageNumber() - 1);
				case 50 -> openSubmenu(player, holder.getSubject(), holder.getPageNumber() + 1);
				default -> { MenuButton b = holder.getButton(slot); if (b != null) execute(player, b); }
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.HUB) {
			switch (slot) {
				case 20 -> runHubCommand(player, "hub");
				case 22 -> runHubCommand(player, "hub back");
				case 24 -> runHubCommand(player, "hub info");
				case 30 -> runHubCommand(player, "hub parkour");
				case 29 -> runHubCommand(player, "hub setspawn");
				case 31 -> runHubCommand(player, "hub build");
				case 33 -> runHubCommand(player, "hub check");
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.MEGA) {
			switch (slot) {
				case 20 -> runMegaCommand(player, "mega tp ring");
				case 22 -> runMegaCommand(player, "mega tp spire");
				case 24 -> runMegaCommand(player, "mega tp dyson");
				case 29 -> runMegaCommand(player, "mega tp elevator");
				case 31 -> runMegaCommand(player, "mega tp top");
				case 33 -> runMegaCommand(player, "mega tp gate");
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.NEWS) {
			switch (slot) {
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				case 53 -> openNewsPanel(player);
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.CLOUD_MACHINE) {
			switch (slot) {
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				case 53 -> openCloudMachinePanel(player);
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.COSMETIC) {
			switch (slot) {
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.VAULT) {
			switch (slot) {
				case 20, 22 -> {
					player.closeInventory();
					player.performCommand("vault");
				}
				case 30 -> {
					player.closeInventory();
					player.performCommand("vault unbind");
				}
				case 45 -> open(player);
				case 49 -> player.closeInventory();
				default -> {
				}
			}
			return;
		}
		if (holder.getPage() == MenuHolder.Page.TRAIN) {
			handleTrainClick(player, holder, slot);
			return;
		}
		if (holder.getPage() == MenuHolder.Page.TRAIN_ROUTE) {
			handleTrainRouteClick(player, holder, slot);
			return;
		}
		if (holder.getPage() == MenuHolder.Page.ADMIN) {
			switch (slot) {
				case 13 -> promptTreasuryFund(player);
				case 15 -> promptTreasuryPay(player);
				case 29 -> promptFreeze(player, true);
				case 33 -> promptFreeze(player, false);
				case 37 -> promptAudit(player);
				case 45 -> open(player);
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
				case MAIN_PAGE_SLOT -> open(player);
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
			player.sendMessage(MenuText.component("&c你没有权限使用此功能。"));
			return;
		}

		String value = replacePlaceholders(player, button.value());
		switch (button.action()) {
			case "balance" -> {
				player.sendMessage(MenuText.component("&6你的余额：&e"
					+ economy.format(economy.getBalance(player.getUniqueId()))));
				open(player);
			}
			case "toggle_hud" -> {
				plugin.toggleHud(player);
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
			case "train_panel" -> openTrainPanel(player);
			case "news_panel" -> openNewsPanel(player);
			case "shopkeeper_panel" -> openShopkeeperPanel(player);
			case "stocks_panel" -> openStocksPanel(player);
			case "cloudmachine_panel" -> openCloudMachinePanel(player);
			case "hub_economy" -> openSubmenu(player, "economy");
			case "hub_community" -> openSubmenu(player, "community");
			case "hub_world" -> openSubmenu(player, "world");
			case "daily" -> {
				player.performCommand("daily");
				open(player);
			}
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

	private void runHubCommand(Player player, String command) {
		player.closeInventory();
		player.performCommand(command);
	}

	/**
	 * 大厅子页：进入/返回/信息 + 管理员工具（设置出生点、重建、自检）。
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
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			player.openInventory(holder.getInventory());
			return;
		}

		holder.setButtonItem(4, adminItem(Material.NETHER_STAR, "&6主城大厅", List.of(
			"&7独立虚空维度，安全无怪",
			"&7进入后随时可以回到传送前的位置",
			"&8/hub 进入 · /hub back 返回"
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
		holder.setButtonItem(30, adminItem(Material.FEATHER, "&a跑酷挑战", List.of(
			"&7东门外的 20 段跳台",
			"&7踩金色方块记录检查点，踩钻石块冲线",
			"&8点击开始计时"
		)));
		if (player.hasPermission("hub.admin")) {
			holder.setButtonItem(29, adminItem(Material.RESPAWN_ANCHOR, "&e设置出生点", List.of(
				"&7把当前位置设为大厅出生点",
				"&8站在大厅里点击"
			)));
			holder.setButtonItem(31, adminItem(Material.BRICKS, "&e重建大厅", List.of(
				"&7清空并重新生成大厅建筑",
				"&8会删除大厅范围内的方块"
			)));
			holder.setButtonItem(33, adminItem(Material.WRITABLE_BOOK, "&e结构自检", List.of(
				"&7检查喷泉、柱子、屋顶天窗与大门",
				"&8结果显示在聊天栏"
			)));
		} else {
			holder.setButtonItem(31, navigationItem(Material.GRAY_DYE, "&8管理员工具已隐藏"));
		}
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
	}

	private void runMegaCommand(Player player, String command) {
		player.closeInventory();
		player.performCommand(command);
	}

	/**
	 * 星际巨构子页：六个观景传送点与景观介绍，点击后执行 /mega tp。
	 */
	public void openMegaPanel(Player player) {
		MenuHolder holder = new MenuHolder(54, "&8星际巨构", Map.of(), MenuHolder.Page.MEGA, 0);
		if (filler != null) {
			for (int slot = 0; slot < 54; slot++) {
				holder.setButtonItem(slot, filler.clone());
			}
		}
		boolean installed = plugin.getServer().getPluginManager().isPluginEnabled("megastructures");
		if (!installed) {
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c星际巨构暂时不可用"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			player.openInventory(holder.getInventory());
			return;
		}

		holder.setButtonItem(4, adminItem(Material.NETHER_STAR, "&6星际巨构", List.of(
			"&7独立 mega 维度，2048 格高度",
			"&7轨道环 / 核心尖塔 / 戴森球 / 太空电梯 / 星际之门",
			"&8右键观景台旁的悬浮图标也可以打开传送列表"
		)));
		holder.setButtonItem(20, adminItem(Material.END_CRYSTAL, "&6轨道环（出生点）", List.of(
			"&7半径 380 的环形天桥",
			"&7出生点就在环上，抬头能看到核心尖塔",
			"&e点击传送"
		)));
		holder.setButtonItem(22, adminItem(Material.AMETHYST_BLOCK, "&d核心尖塔观景台", List.of(
			"&7Y=1150 的悬空观景台",
			"&7玻璃塔身里贯穿发光能量核心",
			"&e点击传送"
		)));
		holder.setButtonItem(24, adminItem(Material.GLOWSTONE, "&e戴森球观景台", List.of(
			"&7半径 180 的空心戴森球",
			"&7栈桥穿过入口直达内部悬浮恒星",
			"&e点击传送"
		)));
		holder.setButtonItem(29, adminItem(Material.IRON_BLOCK, "&f太空电梯基座", List.of(
			"&741×41 的启航平台",
			"&7玻璃井道一路升到 Y=1400",
			"&e点击传送"
		)));
		holder.setButtonItem(31, adminItem(Material.DIAMOND_BLOCK, "&b太空电梯顶端", List.of(
			"&7Y=1402 的云端平台",
			"&7脚下的巨构群一览无余",
			"&e点击传送"
		)));
		holder.setButtonItem(33, adminItem(Material.NETHER_STAR, "&5星际之门", List.of(
			"&7半径 220 的竖立巨环",
			"&7环内有两道能量环与 81×81 启航平台",
			"&e点击传送"
		)));
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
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
		holder.setButtonItem(20, navigationItem(Material.CHEST,
			"&e绑定一个箱子",
			"&7对着箱子执行这条命令，",
			"&7它就会变成只属于你的回收箱"
		));
		holder.setButtonItem(22, navigationItem(Material.BUCKET,
			"&e绑定一个木桶",
			"&7木桶同样可以，",
			"&7收东西的规则完全一致"
		));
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
			"&7对着你的回收箱执行",
			"&7/vault unbind"
		));
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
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
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			player.openInventory(holder.getInventory());
			return;
		}

		// 不调 closeInventory()：新界面会自然顶掉当前菜单，
		// 而「先关再开」会把两个数据包挤在同一 tick，客户端偶发只显示旧界面。
		// 延后 1 tick 执行，避开 InventoryClickEvent 内部的重入。
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline()) {
				player.performCommand("cosmetic");
			}
		});
	}

	/**
	 * 列车分类：列出「我」的列车，点进去配置某一条。
	 *
	 * <p>只列本人的车 —— 需求里写明了「有且只能操作和修改本人的列车」。
	 * 数据从 train 插件通过 {@code TrainService} 拿，菜单不直接碰它的内部结构。</p>
	 */
	public void openTrainPanel(Player player) {
		TrainBridge bridge = trainBridge();
		if (bridge == null) {
			openTrainUnavailable(player);
			return;
		}
		List<com.xiyuan.plugmc.train.api.TrainService.LineView> mine = bridge.linesOf(player.getUniqueId());
		int rows = 6;
		MenuHolder holder = new MenuHolder(rows * 9, "&8我的列车", Map.of(), MenuHolder.Page.TRAIN, 0);
		fillBackground(holder, rows * 9);

		holder.setButtonItem(4, navigationItem(Material.MINECART, "&6我的列车",
			"&7一共 " + mine.size() + " 条",
			"&7点一条列车进去配置它"
		));

		if (mine.isEmpty()) {
			holder.setButtonItem(22, navigationItem(Material.HOPPER,
				"&7还没有列车",
				"&7把几台矿车用拴绳连起来，",
				"&7然后执行 &f/train line create <名字>",
				"&7它就会出现在这里"
			));
		}
		int slot = 9;
		for (com.xiyuan.plugmc.train.api.TrainService.LineView line : mine) {
			if (slot >= 45) {
				break;
			}
			holder.setButtonItem(slot++, trainLineItem(bridge, line));
		}

		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
	}

	/** 单条列车的配置页：出发 / 停止 / 换路线 / 调间距 / 删除。 */
	public void openTrainLine(Player player, String lineName) {
		TrainBridge bridge = trainBridge();
		if (bridge == null) {
			openTrainUnavailable(player);
			return;
		}
		com.xiyuan.plugmc.train.api.TrainService.LineView line = bridge.lineOf(player.getUniqueId(), lineName);
		if (line == null) {
			player.sendMessage(MenuText.component("&c这条列车已经不在了。"));
			openTrainPanel(player);
			return;
		}
		MenuHolder holder = new MenuHolder(54, "&8列车：" + line.name(), Map.of(),
			MenuHolder.Page.TRAIN, 0, line.name());
		fillBackground(holder, 54);

		holder.setButtonItem(4, navigationItem(Material.MINECART, "&6" + line.name(),
			"&7车厢 " + line.cars() + " 节",
			"&7路线 " + (line.routeName().isBlank() ? "未绑" : line.routeName()),
			"&7间距 " + (line.spacing() > 0
				? String.format(Locale.ROOT, "%.2f", line.spacing()) : "默认"),
			"&7状态 " + (line.running() ? "行驶中" : "已停")
		));
		holder.setButtonItem(20, line.running()
			? navigationItem(Material.REDSTONE_TORCH, "&c停止",
				"&7让它停在当前位置")
			: navigationItem(Material.LEVER, "&a出发",
				"&7按这条列车的路线逐站跑",
				line.routeName().isBlank() ? "&c还没绑路线，先点「换路线」" : "&7路线：" + line.routeName()));
		holder.setButtonItem(22, navigationItem(Material.COMPASS,
			"&e换路线",
			"&7当前：" + (line.routeName().isBlank() ? "未绑" : line.routeName()),
			"&7点一下挑一条路线"
		));
		holder.setButtonItem(24, navigationItem(Material.RAIL,
			"&e车厢间距",
			"&7当前：" + (line.spacing() > 0
				? String.format(Locale.ROOT, "%.2f", line.spacing()) + " 格" : "跟随全局默认"),
			"&7点一下在 0.5 / 0.7 / 0.9 / 1.0 之间切换"
		));
		holder.setButtonItem(40, navigationItem(Material.BARRIER,
			"&c删除这条列车",
			"&7只删登记，矿车本身不动",
			"&7再点一次确认"
		));
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回列车列表"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
	}

	private void handleTrainClick(Player player, MenuHolder holder, int slot) {
		TrainBridge bridge = trainBridge();
		if (bridge == null) {
			player.closeInventory();
			openTrainUnavailable(player);
			return;
		}
		String subject = holder.getSubject();
		if (subject.isBlank()) {
			if (slot == 45) {
				open(player);
				return;
			}
			if (slot == 49) {
				player.closeInventory();
				return;
			}
			List<com.xiyuan.plugmc.train.api.TrainService.LineView> mine = bridge.linesOf(player.getUniqueId());
			int index = slot - 9;
			if (index >= 0 && index < mine.size()) {
				openTrainLine(player, mine.get(index).name());
			}
			return;
		}
		com.xiyuan.plugmc.train.api.TrainService.LineView line = bridge.lineOf(player.getUniqueId(), subject);
		if (line == null) {
			player.sendMessage(MenuText.component("&c这条列车已经不在了。"));
			openTrainPanel(player);
			return;
		}
		switch (slot) {
			case 20 -> {
				if (line.running()) {
					report(player, bridge.stop(player, subject));
				} else {
					report(player, bridge.start(player, subject));
				}
				openTrainLine(player, subject);
			}
			case 22 -> openTrainRoutePicker(player, subject);
			case 24 -> {
				double next = nextSpacing(line.spacing());
				report(player, bridge.setSpacing(player, subject, next));
				openTrainLine(player, subject);
			}
			case 40 -> {
				report(player, bridge.delete(player, subject));
				openTrainPanel(player);
			}
			case 45 -> openTrainPanel(player);
			case 49 -> player.closeInventory();
			default -> {
			}
		}
	}

	/** 挑路线：把所有路线列出来，另给一个「解绑」。 */
	private void openTrainRoutePicker(Player player, String lineName) {
		TrainBridge bridge = trainBridge();
		if (bridge == null) {
			openTrainUnavailable(player);
			return;
		}
		List<String> routes = bridge.routeNames();
		int rows = Math.max(3, Math.min(6, (routes.size() + 9) / 9 + 1));
		MenuHolder holder = new MenuHolder(rows * 9, "&8选路线：" + lineName, Map.of(),
			MenuHolder.Page.TRAIN_ROUTE, 0, lineName);
		fillBackground(holder, rows * 9);
		holder.setButtonItem(4, navigationItem(Material.COMPASS, "&6挑一条路线",
			"&7列车会按站点的顺序逐站停靠"));

		if (routes.isEmpty()) {
			holder.setButtonItem(rows * 9 / 2, navigationItem(Material.HOPPER,
				"&7还没有任何路线",
				"&7先用 &f/train route create &7建一条"));
		}
		int slot = 9;
		for (String route : routes) {
			if (slot >= rows * 9 - 4) {
				break;
			}
			holder.setButtonItem(slot++, navigationItem(Material.MAP, "&e" + route,
				"&7点一下把这列车绑到这条路线"));
		}
		holder.setButtonItem(rows * 9 - 2, navigationItem(Material.BARRIER,
			"&c解绑路线",
			"&7不绑路线时列车只能手动开"));

		player.openInventory(holder.getInventory());
	}

	private void handleTrainRouteClick(Player player, MenuHolder holder, int slot) {
		TrainBridge bridge = trainBridge();
		if (bridge == null) {
			player.closeInventory();
			openTrainUnavailable(player);
			return;
		}
		String lineName = holder.getSubject();
		if (lineName.isBlank()) {
			openTrainPanel(player);
			return;
		}
		int rows = holder.getInventory().getSize() / 9;
		if (slot == rows * 9 - 2) {
			report(player, bridge.setRoute(player, lineName, ""));
			openTrainLine(player, lineName);
			return;
		}
		List<String> routes = bridge.routeNames();
		int index = slot - 9;
		if (index >= 0 && index < routes.size()) {
			report(player, bridge.setRoute(player, lineName, routes.get(index)));
			openTrainLine(player, lineName);
		}
	}

	private void openTrainUnavailable(Player player) {
		MenuHolder holder = new MenuHolder(54, "&8我的列车", Map.of(), MenuHolder.Page.TRAIN, 0);
		fillBackground(holder, 54);
		holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c这个功能暂时不可用",
			"&7列车插件没在运行"));
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		player.openInventory(holder.getInventory());
	}

	/** 主菜单三个分类子页：固定清单渲染，点击由 MenuHolder 上的 MenuButton 执行。 */
	private List<MenuButton> hubButtons(String hub) {
		List<MenuButton> list = new ArrayList<>();
		switch (hub) {
			case "economy" -> {
				list.add(b(Material.CHEST, "&6系统商店", "&7官方定价买卖基础物资", "player_command", "shop", "economy.shop.use"));
				list.add(b(Material.GOLD_BLOCK, "&6阿福的铺子", "&7店主阿福的真实库存商店", "shopkeeper_panel", "", "plugmc.shopkeeper.use"));
				list.add(b(Material.EMERALD, "&a玩家市场", "&7玩家之间挂单买卖", "player_command", "market", "economy.market.use"));
				list.add(b(Material.GOLDEN_CHESTPLATE, "&e拍卖行", "&7竞价与一口价拍卖", "player_command", "auction", "economy.auction.use"));
				list.add(b(Material.GOLD_BLOCK, "&6虚拟公司交易所", "&7用金币买卖虚拟公司股票，真实活动驱动行情，经营分红发实物",
					"stocks_panel", "", "stock.use"));
				list.add(b(Material.HOPPER, "&b收购订单", "&7发布求购，等待其他玩家交付", "player_command", "order", "economy.order.use"));
				list.add(b(Material.BRICKS, "&6建材银行", "&7存入建材换额度，购买建材可抵扣", "player_command", "bank", "economy.bank.use"));
				list.add(b(Material.CHEST_MINECART, "&6回收箱", "&7把箱子或木桶变成自动结算容器", "vault_panel", "", "economy.vault.use"));
				list.add(b(Material.PLAYER_HEAD, "&d直接交易", "&7与其他玩家面对面交换物品", "player_command", "trade", "economy.trade.use"));
				list.add(b(Material.PAPER, "&f邮箱", "&7领取市场/交易退回的物品", "player_command", "mail", "economy.mail.use"));
				list.add(b(Material.GOLD_INGOT, "&6我的余额", "&7查看余额", "balance", "", ""));
				list.add(b(Material.GOLD_BLOCK, "&6余额排行", "&7查看服务器富豪榜", "player_command", "baltop", "economy.balance.top"));
				list.add(b(Material.SUNFLOWER, "&e每日签到", "&7领取每日奖励", "daily", "", "economy.reward.daily"));
				list.add(b(Material.COMPARATOR, "&c经济管理", "&7统计、自检、财政与冻结（管理员）", "economy_admin", "", "server-menu.admin"));
			}
			case "community" -> {
				list.add(b(Material.LEVER, "&d小游戏", "&721点 / 幸运转盘 / 老虎机", "player_command", "games", "minigames.use"));
				list.add(b(Material.COMPASS, "&a主城大厅", "&7独立虚空主城，安全无怪", "hub_panel", "", "hub.use"));
				list.add(b(Material.ENDER_PEARL, "&b申请传送", "&7向在线玩家发送传送申请", "player_command", "tpa", "tpa.use"));
				list.add(b(Material.SADDLE, "&b玩家骑乘", "&7骑到其他玩家身上兜风", "player_command", "ride", "ride.use"));
				list.add(b(Material.MINECART, "&6我的列车", "&7配置你的矿车列车", "train_panel", "", "train.use"));
				list.add(b(Material.LEATHER_CHESTPLATE, "&d装备外观", "&7把物品挂到头顶、肩侧或背后", "cosmetic_panel", "", ""));
			}
				default -> {
					list.add(b(Material.PAPER, "&6服务器新闻", "&7每周矿物、农作物周报与财经新闻", "news_panel", "", ""));
					list.add(b(Material.END_CRYSTAL, "&6星际巨构", "&7轨道环 / 戴森球 / 太空电梯", "mega_panel", "", ""));
					list.add(b(Material.QUARTZ_BLOCK, "&b云端机器", "&7设计机器、验证专利、调用生产", "cloudmachine_panel", "", ""));
					list.add(b(Material.BOOKSHELF, "&b插件列表", "&7查看已启用插件的功能和用法", "plugin_list", "", ""));
				list.add(b(Material.BOOK, "&b服务器帮助", "&7常用命令与玩法提示", "message", "&e/shop &7系统商店  &e/sk &7阿福的铺子  &e/news &7服务器新闻  &e/menu &7主菜单", ""));
			}
		}
		return list;
	}

	private MenuButton b(Material material, String name, String lore, String action, String value, String permission) {
		return new MenuButton(material, name, List.of(lore), action, value, permission);
	}

	/** 分类子页：按 28 个/页渲染固定功能清单；每页 4 行 7 列。 */
	public void openSubmenu(Player player, String hub) {
		openSubmenu(player, hub, 0);
	}

	private void openSubmenu(Player player, String hub, int pageNumber) {
		List<MenuButton> entries = hubButtons(hub);
		String title = switch (hub) { case "economy" -> "&a交易与经济"; case "community" -> "&b玩法与社区"; default -> "&e探索与资讯"; };
		int pageCount = Math.max(1, (entries.size() + 27) / 28);
		int page = Math.max(0, Math.min(pageNumber, pageCount - 1));
		Map<Integer, MenuButton> slotButtons = new LinkedHashMap<>();
		MenuHolder holder = new MenuHolder(54, title + " &7(" + (page + 1) + "/" + pageCount + ")", slotButtons, MenuHolder.Page.SUBPAGE, page, hub);
		fillBackground(holder, 54);
		int start = page * 28;
		for (int i = 0; i < 28 && start + i < entries.size(); i++) {
			MenuButton bt = entries.get(start + i);
			int slot = 10 + (i / 7) * 9 + (i % 7);
			slotButtons.put(slot, bt);
			holder.setButtonItem(slot, navigationItem(bt.material(), bt.name(), bt.lore().toArray(new String[0])));
		}
		holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回主菜单"));
		holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
		if (page > 0) holder.setButtonItem(48, navigationItem(Material.ARROW, "&e上一页"));
		if (page + 1 < pageCount) holder.setButtonItem(50, navigationItem(Material.ARROW, "&e下一页"));
		player.openInventory(holder.getInventory());
	}

	/** 阿福的铺子入口：通过 shopkeeper 的公开服务直接打开它的 GUI，不需要玩家输入命令。 */
	private void openShopkeeperPanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.shopkeeper.ShopkeeperMenuService> reg = Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.shopkeeper.ShopkeeperMenuService.class);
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
			Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.stocks.StockMenuService.class);
		if (registration == null || registration.getProvider() == null) {
			MenuHolder holder = new MenuHolder(54, "&8虚拟公司交易所", Map.of(), MenuHolder.Page.NEWS, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c虚拟公司交易所暂时不可用",
				"&7stocks 插件目前没有运行"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			holder.setButtonItem(53, navigationItem(Material.COMPASS, "&b重新检测"));
			player.openInventory(holder.getInventory());
			return;
		}
		// 延后 1 tick，避开 InventoryClickEvent 内部的重入，让 stocks 界面自然替换菜单界面。
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline()) {
				registration.getProvider().openMarket(player);
			}
		});
	}

	/**
	 * 云端机器入口：通过 ServicesManager 取 cloudmachine 的公开服务，由它打开自己的主界面。
	 * cloudmachine 未加载或服务未注册时打开占位页，玩家可返回、关闭或重新检测。
	 */
	public void openCloudMachinePanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.cloudmachine.CloudMenuService> registration =
			Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.cloudmachine.CloudMenuService.class);
		if (registration == null || registration.getProvider() == null) {
			MenuHolder holder = new MenuHolder(54, "&8云端机器", Map.of(), MenuHolder.Page.CLOUD_MACHINE, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c云端机器暂时不可用",
				"&7云端机器服务尚未就绪，请稍后再试"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			holder.setButtonItem(53, navigationItem(Material.COMPASS, "&b重新检测"));
			player.openInventory(holder.getInventory());
			return;
		}
		// 延后 1 tick，避开 InventoryClickEvent 内部的重入，让云端机器界面自然替换菜单界面。
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline()) {
				registration.getProvider().openMain(player);
			}
		});
	}

	/**
	 * 服务器新闻入口：委托给 news 插件自己的界面；news 未加载时给出占位提示。
	 * 只在 server-menu 的编译期 API 里引用 NewsService，不需要强依赖。
	 */
	public void openNewsPanel(Player player) {
		org.bukkit.plugin.RegisteredServiceProvider<com.xiyuan.plugmc.news.api.NewsService> registration =
			Bukkit.getServicesManager().getRegistration(com.xiyuan.plugmc.news.api.NewsService.class);
		if (registration == null || registration.getProvider() == null) {
			MenuHolder holder = new MenuHolder(54, "&8服务器新闻", Map.of(), MenuHolder.Page.NEWS, 0);
			if (filler != null) {
				for (int slot = 0; slot < 54; slot++) {
					holder.setButtonItem(slot, filler.clone());
				}
			}
			holder.setButtonItem(22, navigationItem(Material.BARRIER, "&c服务器新闻暂时不可用",
				"&7新闻插件目前没有运行"));
			holder.setButtonItem(45, navigationItem(Material.ARROW, "&e返回菜单"));
			holder.setButtonItem(49, navigationItem(Material.BARRIER, "&c关闭"));
			holder.setButtonItem(53, navigationItem(Material.COMPASS, "&b重新检测"));
			player.openInventory(holder.getInventory());
			return;
		}
		// 延后 1 tick，避开 InventoryClickEvent 内部的重入，让 news 界面自然替换菜单界面。
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline()) {
				player.performCommand("news");
			}
		});
	}

	/** 列表里的一条列车。 */
	private ItemStack trainLineItem(TrainBridge bridge,
									com.xiyuan.plugmc.train.api.TrainService.LineView line) {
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
		String status = plugin.isHudEnabled(player) ? "&a开启" : "&c关闭";
		EconomyAuditService audit = plugin.auditService();
		String daily = audit == null ? "&8不可用" : audit.dailyStatus(player.getUniqueId());
		String frozen = audit != null && audit.isFrozen(player.getUniqueId()) ? "&c已冻结" : "&a正常";
		String treasury = audit == null ? "&8不可用" : economy.format(audit.treasuryBalance());
		return text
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
