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
| `/cloudmachine confirm` | 确认完工：扫描初始容器/实体，封存并强制旁观，不低于 3 小时后台验证 |
| `/cloudmachine abandon confirm` | 放弃设计并删除其工坊维度；必须有 `confirm` 二次确认 |
| `/cloudmachine patents` | 查看已结案专利与每小时速率 |
| `/cloudmachine view <专利ID>` | 只读旁观查看专利档案；空工坊设计占用时拒绝 |
| `/cloudmachine calls [list]` | 查看自己的调用、仓库与结算状态 |
| `/cloudmachine calls create <专利ID>` | 申请一台独立调用（生成独立消耗仓/产出仓） |
| `/cloudmachine calls stock <调用ID>` | 把背包内允许的输入物存入消耗仓库 |
| `/cloudmachine calls take <调用ID>` | 从产出仓库领取产物到自己背包 |
| `/cloudmachine calls pause|resume <调用ID>` | 暂停或恢复（从当前全局小时起恢复，不补中间漏掉的小时） |
| `/cloudmachine calls stop <调用ID>` | 永久停止调用 |
| `/cloudmachine calls delete <调用ID>` | 两个仓库都清空后删除调用 |
| `/cloudmachine admin status` | 管理状态查看（op） |

`server-menu` 的「探索与资讯」子页也提供云端机器入口（`CloudMenuService`）。

## 完整生命周期

1. **申请设计**：`new` 先写入 `state.json` 的设计记录，再创建独立维度并写 `roles.json` 后切换创造角色。工坊边界默认 128×128 格（配置 `workshop.flat.size`），地面由 `FlatWorkshopGenerator` 生成在 y=64。
2. **中途退出/断线/重启**：`roles.json` 分开保存主服快照与工坊快照。退出时丢弃工坊角色、恢复主服背包/末影箱/生命/饥饿/经验/位置/状态效果。离线后重新登录先回主服，再 `continue` 时回到同一工坊维度（创造角色还原）。
3. **放弃**：`abandon confirm` 先写 pending 删除标记和状态，再卸载删除世界目录；启动时清理未完成删除。删除 scope 只认 `cloudmachine_ws_` 前缀且必须是 world container 直接子目录。
4. **确认完工**：`confirm` 对工坊区域做一次 `WorkshopScanner.scan`：所有 InventoryHolder 容器槽位（双箱去重）、地面 Item、容器实体、掉落实体、展示框、生物装备/手持和实体类型数量。初始物品/实体/容器数写入 Workshop。记录初始快照后立即把玩家设为 `SPECTATOR`，之后事件取消任何方块、容器、实体、命令或模式改动。
5. **验证**：验证阶段玩家可下线，世界保留加载并由后台公司时钟驱动。每满一个服务器全局小时在原工坊快照上再扫描；达到最短 3 小时后用**封闭系统差分**（最终内部物品 + 外部产出 - 初始内部物品 - 外部输入）换算精确每小时速率。玩家在线也不影响采样逻辑；验证期间强制旁观。
6. **结案**：达标后卸载原工坊世界并复制成独立只读档案世界 `cloudmachine_archive_<id>`，生成 `Patent`；原工坊世界删除，专利档案只保存。访客 `view` 时用独立旁观角色进入档案，离开恢复主服状态。
7. **调用**：专利只提供速率文本 `Rate`（如 `100/3`）；每个调用有自己的 `inputStock`、`outputStock`、`remainders`、`lastSettledHour`。全局每小时触发 `ProductionEngine.settle`：输入缺任一项->不扣料不产出不欠账；产出仓放不下->不扣输入不补发；成功才扣输入、加产出，余数精确到有理数分以下。

## 数据文件

- `plugins/cloudmachine/state.json`：设计、专利、调用、全局时钟；每次变更临时文件+原子替换，并写 `state.json.bak`。
- `plugins/cloudmachine/roles.json`：按 UUID 分开存主服快照和工坊角色快照（ItemStack 用 Paper 的 `serializeItemsAsBytes` Base64）；同样原子替换。

## 配置（`src/main/resources/config.yml`）

- `workshop.world-prefix` / `workshop.archive-prefix`：世界名前缀。
- `workshop.flat.size`：工坊边界尺寸；`workshop.flat.floor-y`：平台草方块高度。
- `verify.min-hours`：验证最短小时数（默认 3）。
- `call.default-input-capacity` / `default-output-capacity`：仓库总容量（默认 9216 件）。

## 已知限制与后续（当前 0.1.0 范围）

- 当前只提供平坦 PLAINS 工坊。`Workshop.environment` 和 `Patent.environment` 已预留环境字段，后续可按群系/环境配置扩展；目前不会按环境收费。
- `WorkshopScanner` 不枚举区块中所有可能的方块状态变体，仅枚举 `Chunk.getTileEntities()` 的 InventoryHolder 和已加载区块实体；未加载区块的实体/物品不在快照内。验证世界由插件保持加载。
- 真实红石、实体、矿车等非线性机制在 3 小时内可能波动；最低 3 小时只是最短窗口，不是所有机器稳定性的保证。稀有掉落或与玩家交互强相关的机器暂不建议提交。
- 调用缺少输入或输出满时，下一个全局小时重新检查当前这一小时；不会补发中间错过的产出，也不保留输入欠账。离线/停服期间不生产。
- 首个版本只有命令行 + 主界面入口；没有物品/时间费用、专利授权费、群系收费、跨服转移、经济系统联动。
- 删除世界：Windows 下服务端正运行的世界被插件卸载后才会清理；启动时 `pendingDeletes` 对账继续未完成清理。
