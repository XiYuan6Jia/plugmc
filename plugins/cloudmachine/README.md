# cloudmachine（云端机器）

Paper 26.3 / Minecraft 26.3。把需要真实红石运行的机器移到独立工坊维度里验证；结案后保存只读结构档案，生产变成按验证效率执行的**输入/产出数值合约**，不再运行真实机器。

## 对象

- **设计（Workshop）**：一次注册尝试，独立工坊维度 `cloudmachine_ws_<id>`。同一玩家同时只能有 1 个 `DESIGNING` 或 `VERIFYING` 的设计。
- **专利（Patent）**：验证通过结案后保存 `inputsPerHour`、`outputsPerHour` 精确分数速率和 `archiveWorld`。专利档案只读展示，不参与生产。
- **调用（ProductionCall）**：图形界面「我的专利 → 申请独立调用」（或旧命令 `/cloudmachine calls create <专利ID>`）创建独立的消耗仓库和产出仓库，按全局小时核对输入后结算产出；每玩家默认最多 4 个调用。
- **服务器全局时钟**：`serverClockMillis` 按服务器运行时间推进；每个全局小时统一结算全部调用。停服不补发，离线不欠账。
- **验证排程**：默认总 **30 分钟**、每 **10 分钟**采样一次（`verify.total-minutes: 30` / `verify.sample-interval-minutes: 10`）：从确认提交的服务器时钟起算，第 **10/20/30 分钟**各取一次完整快照，共 **3 个间隔 × 3 个样本**。速率始终按**整个验证窗口的总净变化折合每小时**，不把每 10 分钟的增量当每小时产量。

## 图形界面（主入口）

输入 `/cloudmachine`（或不带参数的 `/cloudmachine`）直接打开 **54 格箱子容器**界面；`server-menu`「探索与资讯 → 云端机器」通过 `CloudMenuService.openMain` 也进入同一个新主页面。全部页面都是服务端原版箱子物品，无需客户端 mod。

- **主页面**：玩家头像与统计（当前未结案设计、我的专利/全部专利数量、我的调用 x/4、当前排程、全局小时）。按钮：新建设计（已有设计时禁用并说明原因）、继续设计（无设计时禁用）、工坊/验证进度、我的专利、我的调用、帮助与说明、刷新、关闭。
- **工坊 / 验证进度页**：无设计时显示空态与「新建设计」；有设计时显示工坊 ID/状态/维度，验证排程（记录值，历史 60/20 专利或工坊仍按记录显示）、已运行与剩余分钟、采样进度 x/3、下一次采样倒计时（到点未采显示等待，不显示负倒计时）、最近一次采样物品、整个窗口的最近核算净变化与失败/提示原因。按钮：进入工坊（设计=创造 / 验证=只读旁观）、确认完工并验证（仅 DESIGNING）、放弃并删除设计（二次确认）、我的专利、刷新、返回、关闭。
- **确认完工二次确认页**：说明封存后立即强制旁观、机器不可再改、验证排程与自动结案条件、可下线；确认按钮只在仍为 DESIGNING 时可用；取消/关闭返回且不做任何修改。
- **放弃设计二次确认页**：说明删除不可恢复、会删除的工坊 ID/维度与释放名额；确认=删除，取消/关闭保留设计。
- **我的专利**（分页，每页最多 45 项，条目只占槽 0..44，底部 45..53 为导航）：显示名称、ID、每小时输入/产出、人工审核状态。空态说明并只有返回/关闭。点击条目进入 **专利详情**：所有者、来源工坊、只读档案世界、人工审核状态与告警原因/审核人/备注/时间、验证总时长/间隔/采样次数（历史 60/20 专利保留并如实显示）、产出与输入每小时速率（精确分数）、折合每小时均值、每个间隔的均值/方差/变异系数与逐间隔净变化。按钮：**申请独立调用**（受每玩家最多 4 台与专利 REVOKED 限制，名额满/已撤销时禁用并说明）、**查看只读档案**（沿用 `/cloudmachine view` 的校验：有进行中设计、档案世界不存在、当前已在档案中时禁用并说明）、返回、刷新、关闭。申请成功直接进入新调用详情。
- **我的调用**（分页同规则，仅列出自己的调用）：显示调用 ID、专利、运行/暂停/已停止、输入/产出仓存量与容量、已结算到全局小时。空态提供「前往我的专利」。
- **调用详情页**：两行区分展示 **输入仓库（槽 10，漏斗）** 与 **产出仓库（槽 28，箱子）**：容量条、已用/总容量/剩余容量（剩余永不为负）；槽 11..16 与 29..34 展示合约物品图标（图标=物品本身，灰色名称与 `× 0` 表示合约需要/会产出但当前存量为 0；实际存量写在 lore，多个种类最多各显示 6 个，超出时 lore 说明另有 N 种并列出名称）。还显示运行状态、上次结果/信息、已结算全局小时、合约每小时输入/产出速率。按钮：**投入库存**（把背包内本合约允许的输入物存入输入仓库；只收 `inputsPerHour` 中的种类且受剩余容量限制；无输入合约或仓满/无允许物品时禁用或反馈 0 件）、**取出产物**（把产出仓库物品放进背包，背包放不下的部分保留在仓库不丢失，空仓时禁用）、**暂停调用** / **继续调用**（按当前 running 切换，只启用对应一个）、**停止调用**（二次确认；停止后不自动结算，仓库与产物保留，已停止时停止入口禁用；继续语义沿旧命令，可重新启用）、**永久删除调用**（二次确认；只有输入仓与产出仓都为空才可点，否则显示禁用原因；删除不可恢复）。辅助：刷新、返回、关闭。
- **停止 / 删除二次确认页**：明确说明后果（停止保留仓库与已结算进度；删除不可恢复且两仓须为空）；确认按钮在最新状态下仍允许才可点；取消/关闭不做修改并返回详情。
- **帮助与说明页**：各页面能做什么、验证规则与速率口径、旧命令对照；返回/关闭。
- **全部点击取消**：`InventoryClickEvent`（LOWEST 优先级、忽略 cancelled=false）凡打开的是云端机器 Holder 一律取消，包括箱子、玩家背包、快捷栏、数字键、Shift、双击收集、丢弃；`InventoryDragEvent` 同样取消。界面物品绝不能被拿走或复制。
- **点击安全校验**：每次点击都先核对关联 Holder（当前打开的顶层背包持有者必须是同一次渲染的 Holder）、点击者 UUID 与该 Holder 的 viewer 一致、槽位是本次渲染记录过的按钮；再按**当前 PluginState** 重新构建最新页面，用 `CloudViewModel.checkClick` 核对同一 Action+目标 ID 的按钮仍存在且仍启用（DISABLED 反馈原因并刷新，STALE 提示状态已变化并刷新）。旧页面残留点击不会越权或重复执行。
- **不复制业务规则**：GUI 点击委托 `CloudActions`；旧 `/cloudmachine ...` 命令也委托同一套 `CloudActions`/GUI，因此 `/cloudmachine new|continue|confirm|abandon|patents|calls|stock|take|...|view` 全部保持兼容且与 GUI 行为一致。真正的封存、扫描、采样、结案、时钟结算仍在 `CloudListener` / `CloudMachinePlugin` / `CloudService`。
- 所有页面按最新状态实时构建（打开、每次点击、刷新或业务操作后重新渲染）；没有假数据或客户端缓存。

## 命令（旧入口兼容）

| 命令 | 说明 |
|---|---|
| `/cloudmachine` | **打开图形界面主页面**（与 `CloudMenuService.openMain` 相同） |
| `/cloudmachine help` | 文字帮助（并给可点击的「打开云端机器」按钮） |
| `/cloudmachine gui` | 同 `/cloudmachine`，打开图形界面（别名 `menu`） |
| `/cloudmachine new` | 注册开始设计，创建独立平坦工坊维度并分配创造角色 |
| `/cloudmachine leave` | 本次工坊角色退出，恢复主服角色；维度与设计仍保留；跨世界传送（如 `/hub`）也会自动恢复 |
| `/cloudmachine continue` | 回到自己当前正在设计/验证的工坊；只能继续这一份 |
| `/cloudmachine confirm` | 确认完工：扫描初始容器/实体，封存并强制旁观，提交后总 30 分钟后台验证、每 10 分钟采样一次（共 3 次） |
| `/cloudmachine verify` | 查看当前验证已运行/剩余分钟、总时长/间隔、采样进度与最近测量 |
| `/cloudmachine abandon` | 放弃设计：聊天栏给出「确认删除工坊 / 取消」按钮，点击一次即由服务端确认并删除，无需手输 `confirm` |
| `/cloudmachine abandon confirm` | 兼容入口：效果与点「确认删除工坊」按钮相同 |
| `/cloudmachine patents` | 查看已结案专利与每小时速率、人工审核状态 |
| `/cloudmachine view <专利ID>` | 只读旁观查看专利档案；有进行中设计占用时拒绝 |
| `/cloudmachine calls [list]` | 查看自己的调用、仓库与结算状态 |
| `/cloudmachine calls create <专利ID>` | 申请一台独立调用（生成独立消耗仓/产出仓） |
| `/cloudmachine calls stock <调用ID>` | 把背包内允许的输入物存入消耗仓库 |
| `/cloudmachine calls take <调用ID>` | 从产出仓库领取产物到自己背包 |
| `/cloudmachine calls pause|resume <调用ID>` | 暂停或恢复（恢复后从当前全局小时起算，不补中间漏掉的小时） |
| `/cloudmachine calls stop <调用ID>` | 永久停止调用 |
| `/cloudmachine calls delete <调用ID>` | 两个仓库都清空后删除调用 |
| `/cloudmachine admin status` | 管理状态查看（op，含待人工审核数量与当前验证排程） |
| `/cloudmachine admin review [专利ID]` | 查看指定专利的每 10 分钟（历史专利按其记录间隔）平均、折合每小时平均、间隔方差、变异系数、各间隔净变化与整个窗口合计 |
| `/cloudmachine admin approve <专利ID>` | 人工审核确认无问题（状态 `APPROVED`），合约不变 |
| `/cloudmachine admin adjust <专利ID> <物品:每小时> ...` | 人工调整产量合约（如 `diamond:7/2`，只允许非负整数或分数，拒绝非法值不改旧合约）；状态 `ADJUSTED` |
| `/cloudmachine admin revoke <专利ID>` | 撤销专利并停掉所有相关调用（状态 `REVOKED`，不删除历史记录） |

`server-menu` 的「探索与资讯」子页也提供云端机器入口（`CloudMenuService.openMain` → 新 GUI 主页面）。

## 完整生命周期

1. **申请设计**：`new`（GUI「新建设计」）先写入 `state.json` 的设计记录，再创建独立维度并写 `roles.json` 后切换创造角色。工坊默认每边 **4 个区块**（配置 `workshop.flat.chunk-side: 4`）：共 16 个区块、64×64 格，区块坐标 `-2..1`（X/Z 同），方块坐标 `-32..31`，WorldBorder `center=(0,0)`、`size=64`，覆盖半开区间 `[-32,32)`。地面由 `FlatWorkshopGenerator` 只在 `-2..1 × -2..1` 这 16 个区块生成在 y=64，其余区块不写任何方块（空气/void）。
2. **中途退出/断线/重启**：`roles.json` 分开保存主服快照与工坊快照。点聊天栏“离开工坊”按钮（兼容 `/cloudmachine leave`）或通过 `/hub` 等跨世界传送离开工坊/档案世界时：`PlayerTeleportEvent` 先保存当前工坊快照，`PlayerChangedWorldEvent` 下一 tick 统一恢复主服 GameMode/背包/末影箱/生命/饥饿/经验/位置/状态效果，并保留 Entry 与工坊快照；之后点“继续当前设计”或 `continue` 仍回到同一设计。主服状态下断线/重登不会用旧快照覆盖玩家新进度。查看专利档案使用独立临时档案快照，返回只恢复进入档案前的主服角色，不删除进行中的工坊 Entry。
3. **放弃**：`abandon confirm`/ GUI 二次确认先写 pending 删除标记和状态，再卸载删除世界目录；启动时清理未完成删除。删除 scope 只认 `cloudmachine_ws_` 前缀且必须位于该服务器实际的世界容器/维度目录下。

> **Paper 26.3 世界目录**：`WorldCreator` 新建的维度实际保存在 `<level>/dimensions/minecraft/<world>/`（不是旧 Bukkit 的 world container 直接子目录）。`WorkshopWorldFolders` 统一解析：加载先找当前维度目录，再兼容旧直接子目录；结案复制到当前维度布局，之后新进程重启能重新加载；删除覆盖两种布局。启动日志会打印进行中工坊实际解析到的存档目录。
4. **确认完工**：`confirm`（或 GUI 二次确认）对工坊区域做一次 `WorkshopScanner.scan`：所有 InventoryHolder 容器槽位（双箱去重）、地面 Item、容器实体、掉落实体、展示框、生物装备/手持和实体类型数量。初始物品/实体/容器数写入 Workshop。记录初始快照后立即把玩家设为 `SPECTATOR`，之后事件取消任何方块、容器、实体、命令或模式改动。
5. **验证（2026-12-26 改为总 30 分钟、每 10 分钟采样一次）**：确认封存时扫描初始快照，并**从提交这一刻的服务器时钟开始计时**（不对齐下一个整点，因此已运行时长永远不为负；时钟回退/旧版未来起点也按 0 分钟显示）。默认 `verify.total-minutes: 30`、`verify.sample-interval-minutes: 10`：提交后第 10/20/30 分钟各采集一次当前工坊完整物品总量（`Workshop.hourlySnapshots`，3 个样本），相邻样本累计值相减得到每个 10 分钟间隔的净变化（`Workshop.hourlyDeltas`，共 3 个间隔）。**各间隔净变化相加后 ÷ 整个验证窗口的分钟数 × 60 = 精确每小时平均**（`VerificationLedger.perHourFromMinutes(total, 30)`；例如 30 分钟总净增 90 → 180/小时；10 分钟净增 30 → 180/小时而不是 30/小时；分数用 `Rate` 精确有理数，不做四舍五入）。同时按每个有正向产出的物品计算间隔均值（单位=每 10 分钟）、折合每小时均值（× 60/10）、间隔总体方差和变异系数（标准差/平均绝对值，以每间隔数量为单位）。必须满 30 分钟且 3 个采样点齐全才允许结案；采样只在到点时采一次，不补采/不跳采。玩家下线后验证世界仍保持 16 区块插件票据加载；**只要有验证中的工坊，插件就通过 Paper `Server.allowPausing(this, false)` 登记验证期间不允许空服自动暂停**（否则 Paper 会在空服 60 秒后冻结 tick，服务器时钟停走）；全部结案后恢复允许暂停。验证期间强制旁观。若任一产出物的变异系数超过 `verify.max-cv`（默认 0.35），专利照常生成并上线、调用照常结算，同时打 `PENDING` 待人工审核标签并通知在线管理员；管理员 `review/approve/adjust/revoke` 再决定确认、改产量或撤销。
6. **结案**：达标后卸载原工坊世界并复制成独立只读档案世界 `cloudmachine_archive_<id>`，生成 `Patent`；原工坊世界删除，专利档案只保存（档案保留当时的历史边界规则，不按当前工坊尺寸重写）。访客 `view`/GUI「查看只读档案」时用独立临时档案角色进入档案，离开或跨世界传送离开时只恢复进入前的主服角色，不覆盖活跃工坊的工坊快照，也不删除玩家已有的工坊 Entry。
7. **调用**：专利只提供速率文本 `Rate`（如 `100/3`）；每个调用有自己的 `inputStock`、`outputStock`、`remainders`、`lastSettledHour`。全局每小时触发 `ProductionEngine.settle`：输入缺任一项->不扣料不产出不欠账；产出仓放不下->不扣输入不补发；成功才扣输入、加产出，余数精确到有理数分以下。
8. **验证排程配置迁移（config-version 4）**：见下节。

## 验证排程配置与版本迁移

- `verify.total-minutes`（默认 **30**）与 `verify.sample-interval-minutes`（默认 **10**）；总时长必须能被间隔整除，非法/缺失值回退默认 30/10 并记录警告写回。`config-version` 当前为 **4**。
- 加载时**只读取磁盘上真实存在的键**（Bukkit `getConfig().contains(key, true)`，`ignoreDefault=true`），避免把 `saveDefaultConfig()` 合并进来的内置默认值误判为“运维已配置”。
- **旧版（磁盘 config-version < 4，或缺失/非数字）只迁移一次**：
  - 旧默认 **60/20 → 自动迁移为 30/10**，写回 `verify.total-minutes: 30`、`verify.sample-interval-minutes: 10` 与 `config-version: 4`，并记录 info 日志。这包括旧测试服显式写了 `total-minutes: 60` / `sample-interval-minutes: 20` / `config-version: 3` 的默认配置。
  - 已是 30/10 → 不改写排程值，仅把 `config-version` 升到 4。
  - **其他合法显式值（例如 60/25、90/30、20/10）→ 视为运维自定义，原样保留，绝不无声覆盖**；只把 `config-version` 升到 4，并在启动日志记录 `检测到自定义验证排程 ... 原样保留` 的 info。
  - 非法值仍回退 30/10 并写回（warning）。
- **config-version ≥ 4 后，显式填写的合法值始终按配置生效**（包括运维改回 60/20 或任意其他合法组合），不再被迁移覆盖 → 迁移是幂等的，下次重启不会反复改写。
- **自定义 60/20 的边界说明**：升级前（config-version<4）若仅写了 60/20，配置本身无法区分“沿用的旧默认”与“运维主动自定义 60/20”，因此会按旧默认迁移为 30/10 一次；如确实要保留 60/20，请在迁移后把 config-version 设为 4（或更高）并显式写回 total-minutes: 60 / sample-interval-minutes: 20，此后不再被改写。
- 旧 `verify.min-hours` 已废弃：没有新键时删除旧键并按默认 30/10 写回（warning 说明）；有合法新键时只升版本/保留新值。
- 迁移规则集中在纯 Java 的 `WorkshopConfig.resolveSchedule(total, interval, legacyMinHours, configVersion)`（有单测覆盖：旧默认迁移、已是新默认、显式自定义保留、版本≥4 不再迁移、缺失/非法值回退等）。
- **已结案专利保留历史数据**：`patent_5` 的 `verifyTotalMinutes=60`、`verifyIntervalMinutes=20`、`hourlySampleCount=3` 与 9308/小时速率原样不动；部署不会改线上存档。旧 `VERIFYING` 工坊若记录排程与当前配置不一致，启动恢复时保留记录/世界/建筑，按当前 `resubmitVerification` 重新采集基线并按 30/10 重新计时；`validTotal/validInterval` 对所有引用处使用记录值或当前配置默认 30/10，不再有写死 60/20。

## 数据文件

- `plugins/cloudmachine/state.json`：设计（含按 10 分钟排程采集的累计快照 `hourlySnapshots` 与间隔净变化 `hourlyDeltas`，字段名保留兼容旧数据）、专利（含审核状态、间隔方差/变异系数、折合每小时均值、验证总分钟/间隔分钟）、调用、全局时钟；每次变更临时文件+原子替换，并写 `state.json.bak`。
- `plugins/cloudmachine/config.yml`：见下节。
- `plugins/cloudmachine/roles.json`：按 UUID 分开存主服快照和工坊角色快照（ItemStack 用 Paper 的 `serializeItemsAsBytes` Base64）；同样原子替换。

## 配置（`src/main/resources/config.yml`）

- `workshop.world-prefix` / `workshop.archive-prefix`：世界名前缀。
- `config-version`：配置版本（当前 `4`）。
- `workshop.flat.chunk-side`：**每边区块数**（正整数，默认 `4`，允许范围 `1..64`）。每边 N 区块 → `N×N` 个区块、`16N×16N` 格；`N=4` 即 `4×4=16` 区块、`64×64=4096` 格。计算全部由 `core.WorkshopGeometry` 统一推导：区块 `minChunkX = floorDiv(-N,2)`、`maxChunkX = minChunkX+N-1`；边界 `center = (minBlock + maxBlockExclusive)/2`、`size = 16N`，边界覆盖 `[center-size/2, center+size/2)`；`containsChunk` 按区块范围，`containsBlock` 按 `[minBlock,maxBlock]` 闭区间，`containsBorderPoint` 按 WorldBorder 的 `min <= x < maxExclusive` 半开语义。生成器门控、WorldBorder、确认前强制加载、验证票据、`WorkshopScanner`、`VerificationManager` 全部只使用这一套几何。
- `workshop.flat.floor-y`：平台草方块高度。
- **旧键 `workshop.flat.size` 已废弃**：旧版它是“半径”（旧默认 `128` 配旧 `border.setSize(radius*2)` 得到 256 格）。升级后新代码只读 `workshop.flat.chunk-side`；检测到旧配置没有新键时，无论旧 `size` 是多少（例如 `128`），一律忽略旧值并自动写回 `chunk-side: 4`、删除旧键；若新键存在但值非法（`0`、负数、`>64`、非整数），记录警告、回退默认 `4` 并写回。因此旧 config.yml 升上来不会保留旧大尺寸。
- `workshop.flat.border-padding` 已不再使用。
- `verify.total-minutes`：验证总时长（分钟，默认 **30**）；满窗口且所有采样点齐全才允许结案。
- `verify.sample-interval-minutes`：采样间隔（分钟，默认 **10**）；总时长必须能被间隔整除，默认 30/10 = 3 个间隔 = 3 次采样（10/20/30 分钟）。非法值回退默认并记录警告。
- 旧 `verify.min-hours` 已废弃，加载时删除并迁移为 `verify.total-minutes: 30` / `verify.sample-interval-minutes: 10`。
- `verify.max-cv`：每间隔产量波动告警阈值（物品在每个采样间隔净变化量的变异系数=标准差/平均绝对值；默认 `0.35`）。超过只给专利打 `PENDING` 待人工审核，不阻止上线和调用。
- `call.default-input-capacity` / `default-output-capacity`：仓库总容量（默认 9216 件）。
- 迁移的先后顺序：启动时先加载/迁移验证排程，再加载几何；`loadGeometry` 也会把 `config-version` 写到当前值，若顺序反过来会把旧版排程误判为已是版本 4 而跳过 60/20 → 30/10 迁移，因此代码里排程优先。

## 聊天栏可点击引导

主入口是箱子图形界面（`/cloudmachine` 或 `server-menu`）；同时保留旧聊天栏可点击按钮（Paper Adventure `Component` + `ClickEvent`）作为补充/兼容：

- `new` 成功后：`[确认完工并验证]`、`[离开工坊，保留设计]`、`[放弃设计…]`；
- `confirm` 成功后：`[离开工坊，返回主服]`、`[查看验证状态]`；
- 离开工坊/档案后：`[继续当前设计]`、`[开始新设计]`；
- `abandon`（含 `/cloudmachine abandon`）：不再要求再次输入 `confirm`，聊天栏发出 `[确认删除工坊]` 与 `[取消]` 按钮。确认按钮是 Paper 的 `ClickEvent.callback`，一次性、5 分钟有效，回调携带 `workshopId`、不解析聊天文本；回调切回主线程后重新校验点击者身份、最新设计仍是同一 `workshopId` 且属于本人、状态仍为进行中，才调用与 `/cloudmachine abandon confirm` 相同的 `CloudActions.abandonConfirmed`；
- 查看档案进入后：`[返回主服]`。
- `/cloudmachine help` 额外给出可点击的 `[打开云端机器]` 按钮（执行 `/cloudmachine`）。

## 旧版工坊兼容与残余处理

- `Workshop.chunkSide` 记录该设计最近一次采用的每边区块数；旧版没有该字段时为 `0`。启动/加载/继续/确认时通过 `adoptGeometryOnLoad` 把进行中（`DESIGNING`/`VERIFYING`）的设计收敛为当前 `chunkSide`。**不会删除 Workshop 记录、世界目录或玩家建筑**。
- 旧版 `DESIGNING` 工坊：下次加载世界时 `applyWorkshopRules` 把 WorldBorder 立即改为当前 64×64（`center=(0,0)`, `size=64`）；旧世界中位于新的 4×4 边界内（区块 `-2..1`、方块 `-32..31`）的原有平台与建筑完整保留可继续编辑。旧版曾在外围（旧 8×8 或更大范围）生成的平台/建筑不会迁移进新区域，也不会被静默清除；它们仍留在磁盘旧存档中，但新边界、插件票据、确认扫描、验证扫描和区块保护只覆盖新的 16 区块，外围无法再作为机器工作或计入速率。
- 旧版 `VERIFYING` 工坊：旧基线是按旧边界（如 256×256）采集的，升级后不能与 16 区块口径混算。加载时把旧验证退回 `DESIGNING`、作废旧基线并提示所有者；工坊记录/世界/建筑都保留，需要检查后重新点击 `[确认完工并验证]`，重新按新的 4×4 几何采集基线并重新计时。
- 新工坊的生成器只对 16 个区块生成平台；外围区块即使因玩家视距被客户端请求，生成的也是空气，不写平台、不计入票据/扫描/验证。
- 专利档案 `cloudmachine_archive_*` 为历史只读快照，保留原边界规则，不随当前工坊尺寸重写。
- 历史验证排程（如 60/20）在专利记录里原样保留；新确认、重提验证的工坊一律使用当前配置排程（默认 30/10）。

## 已知限制与后续（当前 0.1.0 范围）

- 当前只提供平坦 PLAINS 工坊。`Workshop.environment` 和 `Patent.environment` 已预留环境字段，后续可按群系/环境配置扩展；目前不会按环境收费。
- 旧工坊界外已生成/已建造的残余无法自动回收：Minecraft 世界存档不能安全地按区块“反生成”旧平台而不动玩家数据，因此只从规则上收回（边界、票据、扫描、保护均只认 16 区块），不静默删存档；见上节。新工坊不再产生界外平台。若玩家旧建筑中心已在新区之外，需自行在界内重建或管理员备份后处理。
- `WorkshopScanner` 不枚举区块中所有可能的方块状态变体，仅枚举 `Chunk.getTileEntities()` 的 InventoryHolder 和已加载区块实体；未加载区块的实体/物品不在快照内。验证世界由插件保持加载。
- 默认观察 30 分钟（每 10 分钟采一次，共 3 个间隔）；真实红石、实体、矿车等非线性机制在这 30 分钟内可能波动，3 个间隔的方差告警只是提醒，不是所有机器稳定性的保证。稀有掉落或与玩家交互强相关的机器建议人工复核后再上线。
- 调用缺少输入或输出满时，下一个全局小时重新检查当前这一小时；不会补发中间错过的产出，也不保留输入欠账。离线/停服期间不生产。
- 仓库图标的物品名使用 Material 小写键（如 `white carpet`）而非中文本地化名称，便于与存档/命令键一致；需要中文名可作为后续本地化增强。
- 调用详情每侧仓库最多显示 6 个物品种类图标，超出时在 lore 中列出「另有 N 种」及名称（完整数值始终以 lore 的容量/清单与快捷命令为准）。
- 本版本已验证：106+ 个纯 Java 单测（含 GUI 纯逻辑模型、排程/迁移/换算）与部署日志、config/state 证据；未在测试服用真实玩家客户端逐页点击截图（GUI 点击路径为单测+构建，真实玩家端到端仍建议人工冒烟）。
- 交互以箱子图形界面为主，同时保留聊天栏按钮和旧命令兼容入口；没有物品/时间费用、专利授权费、群系收费、跨服转移、经济系统联动。
- 删除世界：Windows 下服务端正运行的世界被插件卸载后才会清理；启动时 `pendingDeletes` 对账继续未完成清理。

## 多世界角色分组（0.1.1）

安装要求见 [小游戏中心首装](../arcade/README.md)。Multiverse-Inventories 实时决定目标属于 default、workshop 还是 archive。每次进入都校验来源和目标唯一分组，分组服务未启动时拒绝进入。自定义前缀必须同步调整 groups.yml。

工坊与档案各绑定独立快照，不能共享一份创造背包。共享的 ProfileGroups 监听 MVI 分享事件，在云机器边界取消默认档案覆盖，由共享的 PlayerRoleService 完成整套角色切换。roles.json 保持原结构，按玩家进入时补录飞行、总经验、吸收生命和选中槽位，旧档缺失总经验时按经验条推算。进入前先保存返回快照与玩家恢复标记，返回写盘后解除标记。登录遇到未完成切换会先恢复，即使重启后工坊没有加载。不要手工删除待恢复角色的 roles.json、备份或玩家档。
