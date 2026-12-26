# cloudmachine（云端机器）

Paper 26.3 / Minecraft 26.3。把需要真实红石运行的机器移到独立工坊维度里验证；结案后保存只读结构档案，生产变成按验证效率执行的**输入/产出数值合约**，不再运行真实机器。

## 对象

- **设计（Workshop）**：一次注册尝试，独立工坊维度 `cloudmachine_ws_<id>`。同一玩家同时只能有 1 个 `DESIGNING` 或 `VERIFYING` 的设计。
- **专利（Patent）**：验证通过结案后保存 `inputsPerHour`、`outputsPerHour` 精确分数速率和 `archiveWorld`。专利档案只读展示，不参与生产。
- **调用（ProductionCall）**：`/cloudmachine calls create <专利ID>` 创建独立的消耗仓库和产出仓库，按全局小时核对输入后结算产出；每玩家默认最多 4 个调用。
- **服务器全局时钟**：`serverClockMillis` 按服务器运行时间推进；每个全局小时统一结算全部调用。停服不补发，离线不欠账。

## 命令

| 命令 | 说明 |
|---|---|
| `/cloudmachine` 或 `/cloudmachine help` | 帮助（GUI 入口：`/cloudmachine` 打开总览界面？本版命令入口为主） |
| `/cloudmachine new` | 注册开始设计，创建独立平坦工坊维度并分配创造角色 |
| `/cloudmachine leave` | 本次工坊角色退出，恢复主服角色；维度与设计仍保留 |
| `/cloudmachine continue` | 回到自己当前正在设计/验证的工坊；只能继续这一份 |
| `/cloudmachine confirm` | 确认完工：扫描初始容器/实体，封存并强制旁观，提交后总 60 分钟后台验证、每 20 分钟采样一次（也可点聊天栏按钮） |
| `/cloudmachine leave` | 离开工坊/档案并恢复主服角色；跨世界传送（如 `/hub`）也会自动恢复 |
| `/cloudmachine abandon` | 放弃设计：聊天栏给出“确认删除工坊 / 取消”按钮，点击一次即由服务端确认并删除，无需手输 `confirm` |
| `/cloudmachine abandon confirm` | 兼容入口：效果与点“确认删除工坊”按钮相同 |
| `/cloudmachine patents` | 查看已结案专利与每小时速率 |
| `/cloudmachine view <专利ID>` | 只读旁观查看专利档案；空工坊设计占用时拒绝 |
| `/cloudmachine calls [list]` | 查看自己的调用、仓库与结算状态 |
| `/cloudmachine calls create <专利ID>` | 申请一台独立调用（生成独立消耗仓/产出仓） |
| `/cloudmachine calls stock <调用ID>` | 把背包内允许的输入物存入消耗仓库 |
| `/cloudmachine calls take <调用ID>` | 从产出仓库领取产物到自己背包 |
| `/cloudmachine calls pause|resume <调用ID>` | 暂停或恢复（从当前全局小时起恢复，不补中间漏掉的小时） |
| `/cloudmachine calls stop <调用ID>` | 永久停止调用 |
| `/cloudmachine calls delete <调用ID>` | 两个仓库都清空后删除调用 |
| `/cloudmachine admin status` | 管理状态查看（op，含待人工审核数量） |
| `/cloudmachine admin review [专利ID]` | 查看待人工审核/指定专利的每个 20 分钟间隔平均、折合每小时平均、间隔方差、变异系数和逐次原始变化 |
| `/cloudmachine admin approve <专利ID>` | 人工审核确认无问题（状态 `APPROVED`），合约不变 |
| `/cloudmachine admin adjust <专利ID> <物品:每小时> ...` | 人工调整产量合约（如 `diamond:7/2`，只允许非负整数或分数，拒绝非法值不改旧合约）；状态 `ADJUSTED` |
| `/cloudmachine admin revoke <专利ID>` | 撤销专利并停掉所有相关调用（状态 `REVOKED`，不删除历史记录） |

`server-menu` 的「探索与资讯」子页也提供云端机器入口（`CloudMenuService`）。

## 完整生命周期

1. **申请设计**：`new` 先写入 `state.json` 的设计记录，再创建独立维度并写 `roles.json` 后切换创造角色。工坊默认每边 **4 个区块**（配置 `workshop.flat.chunk-side: 4`）：共 16 个区块、64×64 格，区块坐标 `-2..1`（X/Z 同），方块坐标 `-32..31`，WorldBorder `center=(0,0)`、`size=64`，覆盖半开区间 `[-32,32)`。地面由 `FlatWorkshopGenerator` 只在 `-2..1 × -2..1` 这 16 个区块生成在 y=64，其余区块不写任何方块（空气/void）。
2. **中途退出/断线/重启**：`roles.json` 分开保存主服快照与工坊快照。点聊天栏“离开工坊”按钮（兼容 `/cloudmachine leave`）或通过 `/hub` 等跨世界传送离开工坊/档案世界时：`PlayerTeleportEvent` 先保存当前工坊快照，`PlayerChangedWorldEvent` 下一 tick 统一恢复主服 GameMode/背包/末影箱/生命/饥饿/经验/位置/状态效果，并保留 Entry 与工坊快照；之后点“继续当前设计”或 `continue` 仍回到同一设计。主服状态下断线/重登不会用旧快照覆盖玩家新进度。查看专利档案使用独立临时档案快照，返回只恢复进入档案前的主服角色，不删除进行中的工坊 Entry。
3. **放弃**：`abandon confirm` 先写 pending 删除标记和状态，再卸载删除世界目录；启动时清理未完成删除。删除 scope 只认 `cloudmachine_ws_` 前缀且必须位于该服务器实际的世界容器/维度目录下。

> **Paper 26.3 世界目录**：`WorldCreator` 新建的维度实际保存在 `<level>/dimensions/minecraft/<world>/`（不是旧 Bukkit 的 world container 直接子目录）。`WorkshopWorldFolders` 统一解析：加载先找当前维度目录，再兼容旧直接子目录；结案复制到当前维度布局，之后新进程重启能重新加载；删除覆盖两种布局。启动日志会打印进行中工坊实际解析到的存档目录。
4. **确认完工**：`confirm` 对工坊区域做一次 `WorkshopScanner.scan`：所有 InventoryHolder 容器槽位（双箱去重）、地面 Item、容器实体、掉落实体、展示框、生物装备/手持和实体类型数量。初始物品/实体/容器数写入 Workshop。记录初始快照后立即把玩家设为 `SPECTATOR`，之后事件取消任何方块、容器、实体、命令或模式改动。
5. **验证（2026-12-26 改为按分钟排程）**：确认封存时扫描初始快照，并**从提交这一刻的服务器时钟开始计时**（不再对齐下一个整点，因此 `verify` 的“已运行”永远不为负）。默认 `verify.total-minutes: 60`、`verify.sample-interval-minutes: 20`：提交后第 20/40/60 分钟各采集一次当前工坊完整物品总量（`Workshop.hourlySnapshots`，默认共 3 个样本），相邻样本累计值相减得到每个 20 分钟间隔的净变化（`Workshop.hourlyDeltas`）。各间隔净变化相加 ÷ 验证总小时数得到精确每小时平均（如 60 分钟总净增 90 → 90/小时；分数用 `Rate` 精确有理数）；同时按每个有正向产出的物品计算间隔均值、折合每小时均值、间隔总体方差和变异系数（标准差/平均绝对值，以每间隔数量为单位，不再按整点小时分组）。必须满 60 分钟且 3 个采样点齐全才允许结案；采样只在到点时采一次，不补采/不跳采。玩家下线后验证世界仍保持 16 区块插件票据加载；**只要有验证中的工坊，插件就通过 Paper `Server.allowPausing(this, false)` 登记验证期间不允许空服自动暂停**（否则 Paper 会在空服 60 秒后冻结 tick，服务器时钟停走）；全部结案后恢复允许暂停。验证期间强制旁观。若任一产出物的变异系数超过 `verify.max-cv`（默认 0.35），专利照常生成并上线、调用照常结算，同时打 `PENDING` 待人工审核标签并通知在线管理员；管理员 `review/approve/adjust/revoke` 再决定确认、改产量或撤销。旧配置 `verify.min-hours` 自动迁移为 60/20；已在 `VERIFYING` 且排程不是 60/20 的工坊在启动时**自动重新提交**：保留记录、世界和建筑，按当前服务器时钟重采初始基线并从零起算 60 分钟，无需玩家在线确认。
6. **结案**：达标后卸载原工坊世界并复制成独立只读档案世界 `cloudmachine_archive_<id>`，生成 `Patent`；原工坊世界删除，专利档案只保存（档案保留当时的历史边界规则，不按当前工坊尺寸重写）。访客 `view` 时用独立临时档案角色进入档案，离开或跨世界传送离开时只恢复进入前的主服角色，不覆盖活跃工坊的工坊快照，也不删除玩家已有的工坊 Entry。
7. **调用**：专利只提供速率文本 `Rate`（如 `100/3`）；每个调用有自己的 `inputStock`、`outputStock`、`remainders`、`lastSettledHour`。全局每小时触发 `ProductionEngine.settle`：输入缺任一项->不扣料不产出不欠账；产出仓放不下->不扣输入不补发；成功才扣输入、加产出，余数精确到有理数分以下。

## 数据文件

- `plugins/cloudmachine/state.json`：设计（含按 20 分钟排程采集的累计快照 `hourlySnapshots` 与间隔净变化 `hourlyDeltas`，字段名保留兼容旧数据）、专利（含审核状态、间隔方差/变异系数、折合每小时均值）、调用、全局时钟；每次变更临时文件+原子替换，并写 `state.json.bak`。
- `plugins/cloudmachine/roles.json`：按 UUID 分开存主服快照和工坊角色快照（ItemStack 用 Paper 的 `serializeItemsAsBytes` Base64）；同样原子替换。

## 配置（`src/main/resources/config.yml`）

- `workshop.world-prefix` / `workshop.archive-prefix`：世界名前缀。
- `config-version`：配置版本（当前 `3`）。
- `workshop.flat.chunk-side`：**每边区块数**（正整数，默认 `4`，允许范围 `1..64`）。每边 N 区块 → `N×N` 个区块、`16N×16N` 格；`N=4` 即 `4×4=16` 区块、`64×64=4096` 格。计算全部由 `core.WorkshopGeometry` 统一推导：区块 `minChunkX = floorDiv(-N,2)`、`maxChunkX = minChunkX+N-1`；边界 `center = (minBlock + maxBlockExclusive)/2`、`size = 16N`，边界覆盖 `[center-size/2, center+size/2)`；`containsChunk` 按区块范围，`containsBlock` 按 `[minBlock,maxBlock]` 闭区间，`containsBorderPoint` 按 WorldBorder 的 `min <= x < maxExclusive` 半开语义。生成器门控、WorldBorder、确认前强制加载、验证票据、`WorkshopScanner`、`VerificationManager` 全部只使用这一套几何。
- `workshop.flat.floor-y`：平台草方块高度。
- **旧键 `workshop.flat.size` 已废弃**：旧版它是“半径”（旧默认 `128` 配旧 `border.setSize(radius*2)` 得到 256 格）。升级后新代码只读 `workshop.flat.chunk-side`；检测到旧配置没有新键时，无论旧 `size` 是多少（例如 `128`），一律忽略旧值并自动写回 `chunk-side: 4`、删除旧键；若新键存在但值非法（`0`、负数、`>64`、非整数），记录警告、回退默认 `4` 并写回。因此旧 config.yml 升上来不会保留旧大尺寸。
- `workshop.flat.border-padding` 已不再使用。
- `verify.total-minutes`：验证总时长（分钟，默认 `60`）；满窗口且所有采样点齐全才允许结案。
- `verify.sample-interval-minutes`：采样间隔（分钟，默认 `20`）；总时长必须能被间隔整除，默认 60/20 = 3 次采样（20/40/60 分钟）。非法值回退默认并记录警告。
- 旧 `verify.min-hours` 已废弃，加载时删除并迁移为 `verify.total-minutes: 60` / `verify.sample-interval-minutes: 20`。
- `verify.max-cv`：每间隔产量波动告警阈值（物品在每个采样间隔净变化量的变异系数=标准差/平均绝对值；默认 `0.35`）。超过只给专利打 `PENDING` 待人工审核，不阻止上线和调用。
- `call.default-input-capacity` / `default-output-capacity`：仓库总容量（默认 9216 件）。

## 聊天栏可点击引导

主要交互默认在聊天栏给出按钮（Paper Adventure `Component` + `ClickEvent`，兼容手工命令）：

- `new` 成功后：`[确认完工并验证]`、`[离开工坊，保留设计]`、`[放弃设计…]`；
- `confirm` 成功后：`[离开工坊，返回主服]`、`[查看验证状态]`；
- 离开工坊/档案后：`[继续当前设计]`、`[开始新设计]`；
- `abandon`（含 `/cloudmachine abandon` 或 GUI）：不再要求再次输入 `confirm`，聊天栏发出 `[确认删除工坊]` 与 `[取消]` 按钮。确认按钮是 Paper 的 `ClickEvent.callback`，一次性、5 分钟有效，回调携带 `workshopId`、不解析聊天文本；回调切回主线程后重新校验点击者身份、最新设计仍是同一 `workshopId` 且属于本人、状态仍为进行中，才调用与 `/cloudmachine abandon confirm` 相同的服务端删除逻辑。
- 查看档案进入后：`[返回主服]`。

旧的 `/cloudmachine new|confirm|leave|abandon confirm|verify|continue|view` 命令继续可用。

## 旧版工坊兼容与残余处理

- `Workshop.chunkSide` 记录该设计最近一次采用的每边区块数；旧版没有该字段时为 `0`。启动/加载/继续/确认时通过 `adoptGeometryOnLoad` 把进行中（`DESIGNING`/`VERIFYING`）的设计收敛为当前 `chunkSide`。**不会删除 Workshop 记录、世界目录或玩家建筑**。
- 旧版 `DESIGNING` 工坊：下次加载世界时 `applyWorkshopRules` 把 WorldBorder 立即改为当前 64×64（`center=(0,0)`, `size=64`）；旧世界中位于新的 4×4 边界内（区块 `-2..1`、方块 `-32..31`）的原有平台与建筑完整保留可继续编辑。旧版曾在外围（旧 8×8 或更大范围）生成的平台/建筑不会迁移进新区域，也不会被静默清除；它们仍留在磁盘旧存档中，但新边界、插件票据、确认扫描、验证扫描和区块保护只覆盖新的 16 区块，外围无法再作为机器工作或计入速率。
- 旧版 `VERIFYING` 工坊：旧基线是按旧边界（如 256×256）采集的，升级后不能与 16 区块口径混算。加载时把旧验证退回 `DESIGNING`、作废旧基线并提示所有者；工坊记录/世界/建筑都保留，需要检查后重新点击 `[确认完工并验证]`，重新按新的 4×4 几何采集基线并重新计时。
- 新工坊的生成器只对 16 个区块生成平台；外围区块即使因玩家视距被客户端请求，生成的也是空气，不写平台、不计入票据/扫描/验证。
- 专利档案 `cloudmachine_archive_*` 为历史只读快照，保留原边界规则，不随当前工坊尺寸重写。

## 已知限制与后续（当前 0.1.0 范围）

- 当前只提供平坦 PLAINS 工坊。`Workshop.environment` 和 `Patent.environment` 已预留环境字段，后续可按群系/环境配置扩展；目前不会按环境收费。
- 旧工坊界外已生成/已建造的残余无法自动回收：Minecraft 世界存档不能安全地按区块“反生成”旧平台而不动玩家数据，因此只从规则上收回（边界、票据、扫描、保护均只认 16 区块），不静默删存档；见上节。新工坊不再产生界外平台。若玩家旧建筑中心已在新区之外，需自行在界内重建或管理员备份后处理。
- `WorkshopScanner` 不枚举区块中所有可能的方块状态变体，仅枚举 `Chunk.getTileEntities()` 的 InventoryHolder 和已加载区块实体；未加载区块的实体/物品不在快照内。验证世界由插件保持加载。
- 默认只观察 60 分钟（每 20 分钟采一次，共 3 个间隔）；真实红石、实体、矿车等非线性机制在这 1 小时内可能波动，3 个间隔的方差告警只是提醒，不是所有机器稳定性的保证。稀有掉落或与玩家交互强相关的机器建议人工复核后再上线。
- 调用缺少输入或输出满时，下一个全局小时重新检查当前这一小时；不会补发中间错过的产出，也不保留输入欠账。离线/停服期间不生产。
- 交互以聊天栏按钮和主界面入口为主，同时保留命令兼容入口；没有物品/时间费用、专利授权费、群系收费、跨服转移、经济系统联动。
- 删除世界：Windows 下服务端正运行的世界被插件卸载后才会清理；启动时 `pendingDeletes` 对账继续未完成清理。
