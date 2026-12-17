# News — 服务器新闻（周报）

测试服专用的 Paper 服务器周报插件。每周一按自然周结算上一周的全服统计，当前只报道：

- **矿物开采**：玩家用生存模式挖掉的矿石方块数量（按方块种类计，单位「块」）。
- **农作物产量**：玩家实际收获的农作物产物数量（按物品种类计，单位「个」）。

当前周也会实时出现在「本周预览」中，但只有整周结束后才成为已发布的周报快照。

## 采集口径

| 项目 | 计入 | 不计入 |
| --- | --- | --- |
| 矿物 | 玩家在生存模式挖掉 `Tag.ORES` 的矿石方块（含深层变种、下界石英矿石、远古残骸，以及 26.3 的硫磺 / 朱砂 / 烈性硫磺方块）；时运与精准采集都按被挖掉的方块数计 | 创造 / 旁观模式、命令 / 爆炸 / 自动破坏、炼制后的矿物物品（如粗铜、钻石）与矿物块 |
| 农作物 | `PlayerHarvestBlockEvent` 的实际收获产物（右键甜浆果丛、发光浆果藤等），以及破坏作物方块时 `BlockDropItemEvent` 的实际掉落（小麦、胡萝卜、马铃薯、甜菜根、西瓜、南瓜、甘蔗、竹子、海带、可可豆、下界疣、紫颂果、甜浆果、发光浆果、火把花、瓶子草相关产物、仙人掌、仙人掌花） | 种子类掉落（小麦种子、甜菜种子、西瓜种子等）、创造 / 旁观模式、命令 / 自动化农场、交易与战利品 |

- 统计只看「谁动手」：玩家破坏矿石方块才计数；破坏矿石旁边附着的方块不会计矿石。
- 仅统计插件启用以后的实时事件，**不会**追溯历史数据。若启用时不是周一 00:00，那一周会被标记为「数据不完整（从某时刻起）」，不会当成整周数据发布。
- 跨多个整周离线时，缺失的周不会伪造空周报；重新开服的那一周从开服时刻起重新记录，并标记为不完整。

## 玩家功能

| 入口 | 作用 |
| --- | --- |
| 菜单「服务器新闻」（默认槽位 47，`action: news_panel`） | 打开新闻首页：最新一期或本周预览的摘要、矿物 / 农作物分类、上一期 / 下一期、往期列表 |
| `/news` | 玩家：打开新闻界面；控制台：聊天栏输出最新一期 |
| `/news preview` | 聊天栏查看本周实时统计（未发布） |
| `/news latest` | 聊天栏查看最新一期已发布周报 |
| `/news week <周>` | 查看指定周：ISO 周标识（`2026-W50`）或该周周一日期（`2026-12-07`）；当前周显示实时预览 |
| `/news list` | 最近 8 期已发布周报的总量概览 |
| `/news status` | 管理员查看时区、当前周、开始采集时刻、发布期数与数据文件路径 |

新闻界面所有点击都只读，不能拿走或放入物品。分类页按数量从高到低排列；一页最多 28 种，超过自动分页。界面中「在聊天栏查看这份周报」可把完整列表发到聊天栏。

权限：`news.use`（默认所有人，控制 /news 与菜单入口）、`news.admin`（默认 OP，查看 `/news status`）。

## 配置 `plugins/news/config.yml`

```yaml
zone: Asia/Shanghai
save-interval-seconds: 60
```

- `zone`：自然周按这个时区的周一 00:00 — 周日 24:00 划分（默认 `Asia/Shanghai`）。
- `save-interval-seconds`：本周实时计数写入 `state.yml` 的间隔（最小 5 秒，默认 60 秒）。跨周结算与插件停用时一定立即保存。

数据文件：`plugins/news/state.yml`（当前周计数、采集起点、已发布周报快照）。写入使用临时文件 + 原子替换。损坏时插件拒绝加载并报错，避免覆盖旧数据。

## 公开 API（ServicesManager）

插件通过 Bukkit 服务注册只读接口，后续其他插件可直接查询周报：

```java
NewsService news = Bukkit.getServicesManager().load(NewsService.class);
if (news != null) {
	NewsIssue latest = news.latestPublished().orElse(null);
	NewsIssue preview = news.currentPreview();
	long diamonds = latest == null ? 0 : latest.total("minerals");
	NewsIssue w50 = news.publishedFor("2026-W50").orElse(null);
}
```

`com.xiyuan.plugmc.news.api` 中的类型（全部为不可变快照）：

- `NewsService` — `currentWeek()`、`currentPreview()`、`latestPublished()`、`publishedFor(String)`、`recentPublished(int)`、`trackedSince()`。
- `NewsWeek` — ISO 周标识（如 `2026-W50`）、周一 `startDate`、周日 `endDate`，支持 `of(LocalDate)`、`current(Instant, ZoneId)`、`parse(String)`。
- `NewsIssue` — 一期周报：`week`、`publishedAt`（0 表示实时预览）、`coveredFrom`、`complete`、`sections`；`section(id)`、`total(id)`。
- `NewsSection` — 分类：`id`（`minerals` / `crops`）、`title`、`unit`、`description`、`stats`、`total()`。
- `NewsStat` — 条目：`key`（Bukkit `Material` 名，如 `DIAMOND_ORE`、`WHEAT`）、`label`（中文名）、`amount`。

结果按数量从高到低排序。`publishedAt == 0` 表示本周实时预览，`complete == false` 表示该期从 `coveredFrom` 才开始记录、不是整周数据。

如需在 `server-menu` 编译期引用本 API，加 `compileOnly(project(":plugins:news"))`，并在 `plugin.yml` 的 `softdepend` 加入 `news` 即可；`server-menu` 0.5.0 已经这样接入「服务器新闻」入口。

## 构建与验证

```powershell
.\gradlew :plugins:news:build
.\gradlew :plugins:news:test
```

单元测试 `NewsLogicTest` 覆盖：周边界与 ISO 周解析、预览聚合与排序、跨周结算快照、多周离线的缺口处理、不完整周标记、恢复去重、聊天栏格式与分类目录。

## 已知限制 / 暂未做的内容

- 新闻内容当前只有矿物开采与农作物产量两项；热点、活动、公告、编辑后台没有做（接口留的是只读统计查询）。
- 按「动作」实时采集，不导入服务器历史统计；上线前已经采过的矿 / 收过的作物不会补记。
- 未按玩家分别统计，也没有排行（提供的是全服总数）。
- 不统计钓鱼、交易、怪物掉落、骨粉催熟产生的额外产物之外的其它产量（骨粉仍是通过玩家正常收获计产物）。
