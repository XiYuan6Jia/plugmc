# Server Menu

测试服专用的可配置 Paper 功能菜单，使用原创界面和实现。依赖 `economy` 插件提供的 `EconomyService`。

## 玩家命令

| 命令 | 作用 |
| --- | --- |
| `/menu`、`/servermenu` | 打开服务器菜单 |
| `/menu economy`、`/menu community`、`/menu world` | 直接打开对应分类，供其他插件的返回按钮使用 |
| `/moneyhud` | 开关右侧金币 HUD |
| `/menu reload` | 重载菜单配置（`server-menu.admin`） |
| `/menu <玩家>` | 控制台/RCON 代玩家打开菜单（`server-menu.admin`） |
| `/menu click <玩家> <槽位>` | 控制台/RCON 等价触发某一格（`server-menu.admin`），用于在没有玩家的自动化环境里验证按钮跳转 |

潜行时按副手交换键（默认 `Shift+F`）也可打开菜单。玩家入服提示仅发送给该玩家。

## 导航与反馈

默认主菜单的上排是交易与经济、玩法与社区、探索与资讯。中排显示已有快捷入口，下面是个人 HUD、余额与签到。已知的 v18 内置位置在渲染时重新排列，其他自定义布局保留原槽位。六行菜单的第 53 格空闲时会自动补上音效开关，也可通过 `action: sound` 自行配置。

- 分类页每页最多 28 项，按权限显示。常用六行列表底部第 45 格返回，47 和 51 格翻页，49 格关闭。部分插件保留专用操作区，以按钮上的目的地为准。
- 交易与经济可进入系统商店、阿福的铺子、市场、拍卖、交易所、收购、银行与邮箱等。系统商店和玩家市场的搜索只需输入关键词。重开箱子菜单会退出待输入状态。
- 玩法与社区包括小游戏、主城、申请传送、我的家园、骑乘、列车与装备外观。删除列车登记、删除或更新家园需要确认。21 点离开时自动停牌，转盘和老虎机离开时跳过动画并结算。
- 探索与资讯包括周报与财经新闻、巨构观景、云端机器、低血量提示音、插件列表与帮助。
- 主菜单的「前往主世界出生点」（`action: overworld_spawn`，默认配置槽位 20）和「玩法与社区」里的同名入口会直接传送到原版 `minecraft:overworld` 的当前出生点，不经过 `/hub` 或 `/spawn`；不改变玩家背包、位置、血量、饱食度或游戏模式。

音效使用客户端原版声音。增减数值分别使用高低音，达到上限或下限时播放受限提示。成交、失败、返回、翻页和关闭各有反馈。右下角音符盒只切换自己的菜单反馈，偏好保存在玩家持久数据中，独立于低血量提示。

## 经济系统入口

默认菜单已联动经济插件：

| 按钮 | 命令 |
| --- | --- |
| 系统商店 | `/shop` |
| 玩家市场 | `/market`（界面内可上架、购买） |
| 拍卖行 | `/auction`（界面内可上拍、出价、一口价、撤拍） |
| 收购订单 | `/order`（界面内可发布、交付、取消） |
| 建材银行 | `/bank`（存入建材换算额度、兑换同类建材、购买时抵扣金币） |
| 玩家骑乘 | `/ride`（骑到其他玩家身上，暂时只开放给 OP） |
| 直接交易 | `/trade`（界面展示在线玩家头颅，点击申请/接受交易） |
| 申请传送 | `/tpa`（点击玩家头像发起传送申请，对方聊天栏一键接受） |
| 邮箱 | `/mail` |
| 每日签到 | `/daily`（按钮显示 `{daily_status}`） |
| 金币 HUD | 切换右侧余额侧栏 |
| 查看余额 | `/money`（显示 `{frozen_status}` 账户状态） |
| 余额排行 | `/baltop` |
| 经济管理 | 统计、自检、演练、财政注入/发放、冻结/解冻、流水查询（`server-menu.admin`，默认 OP） |
| 主城大厅 | 打开大厅子页：进入大厅、返回原位置、主城信息，管理员另有设置出生点/重建大厅/结构自检（`hub.use`，管理员按钮需 `hub.admin`） |
| 星际巨构 | 打开巨构观景子页：轨道环、核心尖塔、戴森球、太空电梯基座/顶端、星际之门六处传送点，与 `/mega menu` 的传送列表联动 |
| 装备外观 | 直接打开 `cosmetic` 插件的外观界面（任意物品挂到头顶/肩侧/背后/腰间/环绕），权限由 `cosmetic.use` 判定 |
| 服务器新闻 | 打开 `news` 插件的新闻首页：每周一结算上一周的矿物开采与农作物产量，可看本周实时预览和往期；`news 0.2.0+` 首页还含「财经新闻」板块（行情综述/公司新闻/分红公告）；`news` 没加载时显示占位页 |
| 云端机器 | 打开 `cloudmachine` 插件的主界面（`action: cloudmachine_panel`）；`cloudmachine` 未加载或服务未注册时显示占位页 |
| 前往主世界出生点 | 直接传送到 `minecraft:overworld` 当前出生点（`action: overworld_spawn`，主菜单默认槽位 20，玩法与社区子页也有入口） |

### 服务器新闻入口

默认槽位 47 的「服务器新闻」按钮 `action: news_panel`（`material: PAPER`，`permission: news.use` 由 `news` 自己判定 `news.use`）。
`server-menu` 只通过 `ServicesManager` 查找 `NewsService`，再延后 1 tick 代玩家执行 `/news`，界面和统计全部留在 `news` 内部。
`news` 没有加载或服务没注册时，这一格会打开一个「服务器新闻暂时不可用」的占位页（页面有「返回菜单」和「重新检测」），不会影响菜单其他功能。
升级时由 `ensureNewsButton` 保守合并：已有 `news_panel` 就不动；槽位 47 被占就找第一个空格，6 行排满只打一条 warning，**不会**重置 `menu.items`。
`news` 是 `softdepend`，`server-menu` 0.5.0 起在编译期用 `compileOnly(project(":plugins:news"))` 引用本插件的公开 API。

### 云端机器入口

「探索与资讯」子页固定清单里有一个「云端机器」按钮（`action: cloudmachine_panel`，`material: QUARTZ_BLOCK`），
主菜单默认也在槽位 27 提供了一个同名按钮（`server-menu 0.6.3` 起）。
`server-menu` 只通过 `ServicesManager` 查找 `com.xiyuan.plugmc.cloudmachine.CloudMenuService`，
再延后 1 tick 调用它的 `openMain(player)`，界面全部留在 `cloudmachine` 内部；
`cloudmachine` 没有加载或服务没注册时，会打开一个「云端机器暂时不可用」的占位页（带「返回菜单」「关闭」「重新检测」），不会影响菜单其他功能。
权限由 `cloudmachine` 的 `openMain` 自行判定，按钮配置不写 `permission:`。

`config-version: 16` 的线上配置升级到 17 时只备份旧文件并推进版本号，**保留现有 `menu.items`**，
然后由 `ensureCloudMachineButton` 幂等合并按钮：已有 `cloudmachine_panel` 就跳过；槽位 27 被占就找第一个空格，
当前行数没有空格且不足 6 行时自动加一行；6 行排满只打一条 warning，不重置线上已有按钮。
`cloudmachine` 是 `softdepend`，`server-menu` 只在编译期 `compileOnly(project(":plugins:cloudmachine"))` 引用它的公开接口，不打包它。

`config-version: 17` 升级到 18 同样保留现有 `menu.items`，由 `ensureOverworldSpawnButton` 幂等合并
「前往主世界出生点」按钮（默认槽位 20）；主菜单内置布局重排也认识该动作，不会把它挤掉。

### 主城大厅子页

点击「主城大厅」进入 6 行子页（由 `hub` 插件提供具体功能，菜单只负责按钮）：

| 槽位 | 内容 | 操作 |
| --- | --- | --- |
| 20 | 进入主城大厅 | `/hub` |
| 22 | 返回原位置 | `/hub back` |
| 24 | 主城信息 | `/hub info` |
| 30 | 跑酷挑战 | `/hub parkour` |
| 29 | 设置出生点（`hub.admin`） | `/hub setspawn` |
| 31 | 重建大厅（`hub.admin`） | `/hub build` |
| 33 | 结构自检（`hub.admin`） | `/hub check` |
| 45 / 49 | 返回主菜单 / 关闭 | — |

`hub` 插件未加载时子页会显示「主城插件未加载」。

### 星际巨构子页

点击「星际巨构」进入 6 行子页（由 `megastructures` 插件提供维度与传送，菜单只负责按钮）：

| 槽位 | 景观 | 操作 |
| --- | --- | --- |
| 20 | 轨道环（出生点） | `/mega tp ring` |
| 22 | 核心尖塔观景台 | `/mega tp spire` |
| 24 | 戴森球观景台 | `/mega tp dyson` |
| 29 | 太空电梯基座 | `/mega tp elevator` |
| 31 | 太空电梯顶端 | `/mega tp top` |
| 33 | 星际之门 | `/mega tp gate` |
| 45 / 49 | 返回主菜单 / 关闭 | — |

每个按钮的名称与说明直接对应景观名称；`megastructures` 未加载时子页显示「星际巨构暂时不可用」。
子页入口默认合并到主菜单槽位 45（`action: mega_panel`，配置升级时保守合并，不重置已有布局）。

### 装备外观入口

槽位 24 的「装备外观」按钮 `action: cosmetic_panel`，点击后由菜单把 `cosmetic` 的外观界面推给玩家：

- 槽位渲染与物品读写全部留在 `cosmetic` 内部，菜单只做导航，**两个插件之间没有硬依赖**
  （`server-menu` 仍然只 `depend: [economy]`）。
- `cosmetic` 未加载时，这一格会打开一个占位界面并显示「装备外观插件未加载」，不会报错。
- 权限判定交给 `cosmetic` 自己的 `cosmetic.use`，所以按钮上不写 `permission:` ——
  这样菜单配置里不需要知道 cosmetic 的权限名。
- 默认槽位是 24。升级时由 `ensureCosmeticButton` 保守合并：已有 `cosmetic_panel` 就不动；
  24 被占就找第一个空位；菜单满只打一条 warning，**不会**像 `config-version` 升级那样
  重置 `menu.items`。线上自定义布局因此不会被清掉。

经济按钮通过 `menu.items.<slot>.action: player_command` 调用对应命令；权限分别使用
`economy.shop.use`、`economy.market.use`、`economy.auction.use`、`economy.order.use`、
`economy.trade.use`、`economy.mail.use`、`economy.reward.daily`。

### 经济管理面板

点击「经济管理」进入 6 行管理界面（`server-menu.admin`）：

| 槽位 | 内容 | 操作 |
| --- | --- | --- |
| 4 | 经济统计 | 只读 |
| 11 | 财政账户余额 | 只读 |
| 13 | 财政注入 | 点击后聊天栏输入金额 |
| 15 | 财政发放 | 依次输入玩家名与金额 |
| 20 | 账本自检 | 只读 |
| 24 | 待处理事项 | 只读 |
| 29 / 33 | 冻结 / 解冻玩家 | 输入玩家名 |
| 31 | 资金演练 | 只读 |
| 37 | 查询流水 | 输入玩家名，输出最近账本流水 |
| 45 / 49 / 53 | 返回 / 关闭 / 重新检测 | 导航 |

输入类操作使用聊天栏提示（30 秒有效，输入 `cancel` 取消），执行完自动回到管理面板。

### 配置升级

`config.yml` 顶部带 `config-version`。升级插件时如果版本落后，插件会把旧配置备份为
`config-v<旧版本>.backup.yml`，然后把菜单布局更新为当前默认值；`hud` 段的自定义设置保留。
v16 → v17 只备份、推进版本号并增量合并「云端机器」按钮；v17 → v18 只增量合并「前往主世界出生点」按钮，均保留现有 `menu.items`、服主自定义布局与其他段。

金币 HUD 默认开启，在屏幕右侧记分板侧栏显示余额；玩家的开关状态写入 Minecraft 玩家数据，重连后仍保留。HUD 使用玩家专属记分板侧栏，关闭时会恢复进入 HUD 前的记分板；如果同时使用其他会修改记分板的插件，需要协调侧栏显示。

菜单中的「插件列表」会列出当前已启用的插件、插件描述和 `plugin.yml` 声明的命令用法，超过一页可翻页。

## 配置与扩展

编辑 `plugins/server-menu/config.yml` 后执行 `/menu reload`。菜单支持 1 到 6 行，按钮位置从 0 开始。每个按钮可配置材质、名称、描述、可选权限、动作和值：

`menu.filler` 可给空槽位铺背景板，避免界面空洞：

```yaml
menu:
  rows: 6
  filler:
    material: BLACK_STAINED_GLASS_PANE
    name: " "
```

默认布局（v7）按功能分为四块：

| 区域 | 槽位 | 内容 |
| --- | --- | --- |
| 头部 | 4 | 服务器菜单，显示玩家、余额、签到、账户状态 |
| 我的 | 11 / 13 / 15 / 20 / 22 | 余额、签到、邮箱、金币 HUD、余额排行 |
| 交易 | 28 / 30 / 32 / 34 / 40 / 44 | 系统商店、玩家市场、拍卖行、收购订单、建材银行、玩家骑乘 |
| 装备 | 24 | 装备外观（打开 cosmetic 界面） |
| 社交与信息 | 37 / 39 / 41 / 43 | 申请传送、直接交易、插件列表、服务器帮助 |
| 底部 | 45 / 48 / 50 | 星际巨构、经济管理（仅管理员）、关闭菜单 |

| 动作 | 作用 |
| --- | --- |
| `balance` | 向玩家显示当前余额 |
| `toggle_hud` | 切换该玩家的金币 HUD |
| `message` | 向玩家发送配置的文字 |
| `player_command` | 以玩家身份执行命令 |
| `console_command` | 以控制台身份执行命令 |
| `plugin_list` | 显示已启用插件列表及其命令用法 |
| `daily` | 调用 `/daily` 签到并刷新菜单 |
| `prompt_command` | 关闭菜单后让玩家在聊天栏输入，再把 `{input}` 代入 `value` 执行命令 |
| `economy_admin` | 打开经济管理面板 |
| `hub_panel` | 打开主城大厅子页 |
| `cosmetic_panel` | 打开 `cosmetic` 的装备外观界面（未加载时显示占位页） |
| `cloudmachine_panel` | 打开 `cloudmachine` 的云端机器主界面（未加载时显示占位页） |
| `overworld_spawn` | 直接传送到 `minecraft:overworld` 的当前出生点（无需命令，失败时聊天栏提示） |
| `none` | 无操作（用于标题、装饰） |
| `close` | 关闭菜单 |

名称、描述和文字支持 `&` 颜色代码，以及 `{player}`、`{balance}`、`{hud_status}`、
`{daily_status}`、`{frozen_status}`、`{treasury}` 占位符。命令动作支持相同占位符；
控制台命令只应由可信服务器管理员配置。

`prompt_command` 示例（管理员财政注入）：

```yaml
"13":
  material: DIAMOND
  name: "&a财政注入"
  action: prompt_command
  value: "eco treasury fund {input} menu"
  permission: server-menu.admin
```

```yaml
menu:
  title: "&8服务器菜单"
  rows: 3
  items:
    "11":
      material: GOLD_INGOT
      name: "&6查看余额"
      lore:
        - "&7当前余额：&e{balance}"
      action: balance
    "15":
      material: CLOCK
      name: "&a金币 HUD：{hud_status}"
      lore:
        - "&7在屏幕右侧显示当前余额"
        - "&e点击切换"
      action: toggle_hud
    "22":
      material: BOOKSHELF
      name: "&b插件列表"
      lore:
        - "&7浏览已启用插件的功能和用法"
      action: plugin_list
    "24":
      material: COMPASS
      name: "&b返回大厅"
      action: player_command
      value: "spawn"
      permission: server-menu.spawn
hud:
  enabled-by-default: true
  title: "&6&l经济"
  balance-label: "&7余额"
```

服务器可按需为自定义按钮授予对应权限，并继续添加 `menu.items` 条目。

检测到 newyear 后，在空位常驻「我的称号」。打开收藏、切换佩戴或卸下均不要求活动营业。
