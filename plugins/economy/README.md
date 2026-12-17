# Economy

Paper 经济插件。当前版本使用**复式记账账本**：玩家余额、税收、财政和托管账户统一记录在
`state.json`，每笔资金变更先追加 `journal.jsonl` 并刷盘，再应用到内存；定时写快照并保留备份。
旧版的 `accounts.yml` 会在首次启动时自动迁移。

## 命令

| 命令 | 作用 | 权限 |
| --- | --- | --- |
| `/money`、`/balance`、`/bal` | 查看自己的余额 | 所有玩家 |
| `/money <玩家>` | 查看其他玩家余额 | `economy.balance.others`（默认 OP） |
| `/baltop` | 打开余额排行界面（控制台输出前 10 名） | `economy.balance.top`（默认所有玩家） |
| `/pay <玩家> <金额>` | 向已加入过服务器的玩家转账 | 所有玩家 |
| `/shop` | 打开系统商店 GUI | `economy.shop.use`（默认所有玩家） |
| `/shop buy <商品> [数量]` | 购买商品 | `economy.shop.use` |
| `/shop sell [数量\|all]` | 把主手物品卖给商店 | `economy.shop.use` |
| `/shop sellall` | 打开批量回收页：放入物品后一键全部出售 | `economy.shop.use` |
| `/shop price [商品]` | 查看手持或指定商品的买卖价 | `economy.shop.use` |
| `/shop search <关键词>` | 搜索商品并打开结果页 | `economy.shop.use` |
| `/shop reload` | 重载 `goods.yml` 与商店配置 | `economy.shop.admin` |
| `/bank` | 打开建材银行界面：存入建材换算额度、兑换同类建材 | `economy.bank.use`（默认所有玩家） |
| `/bank deposit [数量\|all]` | 把主手建材存入银行 | `economy.bank.use` |
| `/bank depositall` | 一键存入背包里所有可存建材 | `economy.bank.use` |
| `/bank withdraw <商品> [数量\|all]` | 用额度取出/兑换建材 | `economy.bank.use` |
| `/bank value [商品]` | 查看主手或指定商品的建材银行估值 | `economy.bank.use` |
| `/bank balance` | 查看当前建材银行额度 | `economy.bank.use` |
| `/bank reload` | 重新按合成表计算估值并重载配置 | `economy.bank.admin` |
| `/market` | 打开玩家市场 GUI | `economy.market.use`（默认所有玩家） |
| `/market sell <单价> [数量\|all]` | 把手持物品挂到市场 | `economy.market.use` |
| `/market buy <编号> [数量]` | 购买市场挂单 | `economy.market.use` |
| `/market cancel <编号>` | 下架自己的挂单 | `economy.market.use` |
| `/market mine` | 查看自己的挂单 | `economy.market.use` |
| `/market search <关键词>` | 搜索市场挂单 | `economy.market.use` |
| `/market reload` | 重载市场配置 | `economy.market.admin` |
| `/mail` | 打开邮箱 GUI | `economy.mail.use`（默认所有玩家） |
| `/mail claim <id\|all>` | 领取邮件 | `economy.mail.use` |
| `/mail give <玩家> <物品> <数量>` | 管理端把物品投递到玩家邮箱（补偿/发放） | `economy.mail.admin` |
| `/order` | 列出进行中的收购订单 | `economy.order.use`（默认所有玩家） |
| `/order create <单价> <数量\|all>` | 手持物品作为样本，托管资金发布收购订单 | `economy.order.use` |
| `/order fill <编号> [数量\|all]` | 用背包中的物品交付收购订单 | `economy.order.use` |
| `/order cancel <编号>` | 取消自己的收购订单，托管资金退回 | `economy.order.use` |
| `/order list [页]` / `/order mine` / `/order search <关键词>` | 浏览、查看自己的、搜索收购订单 | `economy.order.use` |
| `/order reload` | 重载收购订单配置 | `economy.order.admin` |
| `/auction` | 列出进行中的拍卖 | `economy.auction.use`（默认所有玩家） |
| `/auction create <起拍价> [一口价\|-] [数量\|all]` | 手持物品上拍，`-` 表示不设一口价 | `economy.auction.use` |
| `/auction bid <编号> <金额>` | 竞价，出价资金进入托管，被超过时自动退回 | `economy.auction.use` |
| `/auction buy <编号>` | 一口价拍下 | `economy.auction.use` |
| `/auction cancel <编号>` | 撤拍（仅限无人出价） | `economy.auction.use` |
| `/auction list [页]` / `mine` / `search <关键词>` | 浏览、查看自己的、搜索拍卖 | `economy.auction.use` |
| `/auction reload` | 重载拍卖行配置 | `economy.auction.admin` |
| `/trade <玩家>` | 发起直接交易请求（60 秒有效） | `economy.trade.use`（默认所有玩家） |
| `/trade accept <玩家>` | 接受交易请求并打开交易窗口 | `economy.trade.use` |
| `/trade deny [玩家]` | 拒绝交易请求 | `economy.trade.use` |
| `/trade cancel [玩家]` | 撤回自己发出的交易请求 | `economy.trade.use` |
| `/daily` | 领取每日签到奖励（连签递增） | `economy.reward.daily` |
| `/daily status` | 查看今日签到状态 | `economy.reward.daily` |
| `/daily reload` | 重载奖励配置 | `economy.reward.admin` |
| `/eco give <玩家> <金额>` | 增加余额 | `economy.admin`（默认 OP） |
| `/eco take <玩家> <金额>` | 扣除余额 | `economy.admin` |
| `/eco set <玩家> <金额>` | 设置余额 | `economy.admin` |
| `/eco stats` | 查看玩家余额、铸币、税收、财政、托管与事务序号 | `economy.admin` |
| `/eco audit <玩家> [页]` | 按时间倒序查看该玩家的审计流水（每页 10 笔） | `economy.admin` |
| `/eco treasury pay <玩家> <金额> <原因>` | 从服务器财政账户发放资金 | `economy.admin` |
| `/eco treasury fund <金额> [原因]` | 由管理员向财政账户注入预算（记入审计） | `economy.admin` |
| `/eco freeze <玩家>` / `/eco unfreeze <玩家>` | 冻结/解冻支出（入账不受影响） | `economy.admin` |
| `/eco doctor` | 检查账本是否平衡、玩家/托管账户是否为负、托管金额与未结束挂单是否一致 | `economy.admin` |
| `/eco selftest` | 用内存账本演练「出价→超价退款→结算抽税→超额扣款拒绝」，不触碰真实数据 | `economy.admin` |
| `/eco save` | 立即写快照并截断已应用的 journal | `economy.admin` |
| `/eco backup` | 立即保存并生成一份状态备份 | `economy.admin` |

金额使用十进制精确计算，不允许负数或超过配置精度的小数；转账在同一笔账本事务中完成。

## 配置

首次启动会生成 `plugins/economy/config.yml`：

```yaml
currency:
  name: 金币
  symbol: $
  decimal-places: 2
starting-balance: "100.00"
storage:
  snapshot-interval-seconds: 300
  backup-count: 14
shop:
  enabled: true
  daily-buy-limit: 256
  daily-sell-limit: 256
  allow-custom-items: false
  tax-rate: 0.03
pay:
  tax-rate: 0.03
market:
  enabled: true
  slots: 8
  duration-hours: 168
  listing-fee-rate: 0.01
  listing-fee-min: "5.00"
  tax-rate: 0.03
mail:
  capacity: 50
  expire-days: 30
orders:
  enabled: true
  slots: 8
  duration-hours: 168
  listing-fee-rate: 0.01
  listing-fee-min: "2.00"
  tax-rate: 0.03
auction:
  enabled: true
  slots: 5
  duration-hours: 48
  min-increment: "1.00"
  min-increment-rate: 0.05
  anti-snipe-seconds: 60
  max-extensions: 5
  listing-fee-rate: 0.02
  listing-fee-min: "10.00"
  tax-rate: 0.03
rewards:
  enabled: true
  daily:
    enabled: true
    base: "100.00"
    streak-bonus: "20.00"
    streak-max-days: 7
  playtime:
    enabled: true
    minutes: 10
    amount: "20.00"
    max-per-day: 6
```

`decimal-places` 范围为 0 到 6。已有账户数据时不能直接修改小数位，否则插件会拒绝启动；
`starting-balance` 只影响新创建的账户。

### 交易税

所有玩家交易统一按成交总额收取 **3%** 交易税（向上取整到分），税入 `system:TAX` 账户：

| 场景 | 规则 |
| --- | --- |
| 玩家市场 | 成交总额的 3% 从卖家所得扣除 |
| 拍卖行 | 落槌价的 3% 从卖家所得扣除 |
| 收购订单 | 成交总额的 3% 从卖方所得扣除 |
| 系统商店 | 购买时在货款外加 3%，回收时从回收款中扣 3% |
| `/pay` 转账 | 从转账总额中扣 3%，收款方实际到账 97% |

税率分别由 `market.tax-rate`、`auction.tax-rate`、`orders.tax-rate`、`shop.tax-rate`、`pay.tax-rate` 控制。

### 商品表 `goods.yml`

首次启动会生成 `plugins/economy/goods.yml`。分类与商品都可在文件中调整，改完执行
`/shop reload` 生效，无需重启。

```yaml
categories:
  stone:
    display: "石材与砖块"
    icon: BRICKS
    items: [stone, stone_bricks, deepslate_tiles]

items:
  stone:
    material: STONE
    buy: "2.00"
    sell: "1.00"
    daily-buy: 256
    daily-sell: 256
    aliases: [石头]
```

内置目录覆盖 **11 个分类、770+ 种商品**：石材与砖块、木材、玻璃、羊毛与地毯、混凝土、陶瓦、
照明、装饰与功能、矿物、食物、杂项。`/shop` 主界面显示前 6 个常用分类，其余收进「更多分类」
翻页列表；单个分类超过 45 种商品时自动分页。

- `buy` 是玩家购买价，`sell` 是商店回收价，必须 `buy > sell`。
- `sellable` 默认 `false`：目前只有粗铜、粗铁、粗金、钻石与远古残骸标 `sellable: true`，
  其余物品（煤炭、红石、青金石、绿宝石、石英、各种锭/方块/成品）只能购买、不能卖回系统商店。
- `daily-buy` / `daily-sell` 为单玩家每日限额，`0` 表示不限；未写时使用 `config.yml` 的全局默认值。
- `match: material`（默认）只匹配物品类型；`match: exact` 还会匹配名称/Lore 等组件。
- `allow-custom-items: false` 时，带自定义名称、Lore 或附魔的物品不能按普通材料回收。
- 商品 ID、材质名、别名都可用于 `/shop buy`、`/shop price` 和 Tab 补全。
- 在商品详情页点击出售按钮时，会从**背包（快捷栏 + 主背包）**扣除对应商品，而不是只取主手；
  详情页会显示背包中该商品的数量，出售后自动刷新。

### 建材银行

`/bank`（菜单「建材银行」按钮）把建材按合成表折算成额度，实现同类建材互换，
并在系统商店购买建材时自动抵扣金币。

| 命令 | 作用 |
| --- | --- |
| `/bank` | 打开建材银行界面 |
| `/bank deposit [数量\|all]` | 把主手建材存入银行（默认整组） |
| `/bank depositall` | 一键把背包里所有可存入的建材批量存入 |
| `/bank withdraw <商品> [数量\|all]` | 用额度取出/兑换建材 |
| `/bank value [商品]` | 查看主手或指定商品的估值 |
| `/bank balance` | 查看当前额度 |
| `/bank reload` | 重载估值与配置（`economy.bank.admin`） |
| `/bank save` | 立即保存建材银行数据（`economy.bank.admin`） |

批量存入：`/bank depositall` 一次存入背包内所有可存建材；也可以在 `/bank` 主界面点「批量存入」，
把多种建材放进上方 27 格后点「一键全部存入」，不支持的物品会留在格子里，关界面时退回背包。
输入区同样支持 **Shift+点击背包物品**整组放入、**Shift+点击输入区**取回。

估值规则（参考开源等价交换 ProjectE 的思路）：

- 以 `goods.yml` 买价为上限，以原版**合成台配方**和**烧炼配方**为成本下限，迭代到收敛；
- 因此估值永远 `≤` 商店买价，也永远 `≤` 任何一条合成路径的材料成本，买卖/合成无法套利；
- 台阶、楼梯、墙按配方比例低于整块建材（例如石砖 2.00、石砖楼梯 3.00、石砖台阶 1.00）；- 石砖烧炼成裂纹石砖，两者估值相同，可以 1:1 兑换；
- 只统计原版合成/烧炼配方，石材切割机等 1:1 配方不参与（否则台阶会和整块同价）。

### 分类额度（只换同类建材）

- 额度按 `goods.yml` 分类分别记账：**木材额度只能兑换木材分类**（原木/木板/楼梯/门/告示牌…），
  石材额度只能兑换石材分类，玻璃、羊毛与地毯、混凝土、陶瓦、照明、装饰与功能同理；
- 存入什么分类就只增加该分类额度；兑换时只看目标物品所属分类的额度，**不能跨类**
  （例如不能用挖来的石头额度兑换木头）；
- 系统商店购买建材时，也只抵扣该商品所属分类的额度，不足部分再扣金币；
- `/bank balance` 列出各分类额度，界面主菜单的额度图标也会显示分类明细；
- 旧版本（0.7.x）的单一总额度会迁移为「历史额度」，可继续跨类使用直到用完，之后不再产生新的跨类额度。

防刷物资措施：

- 只收 `bank.categories` 分类内、`goods.yml` 目录中的**干净物品**（无自定义名称/Lore/附魔/
  损坏/容器数据/烟花数据），按材质合并；
- 存入：先从背包扣除物品，再加额度；取出：先扣额度，再加物品，背包放不下立即退回额度；
- 估值与额度使用整数最小单位（默认 0.01 金币）并向下取整，任何取整都不会凭空产生价值；
- 所有操作在服务端主线程同步执行，数据即时原子写入 `plugins/economy/bank.yml`。

配置（`config.yml`）：

| 键 | 说明 |
| --- | --- |
| `bank.enabled` | 是否启用建材银行 |
| `bank.categories` | 可存入/兑换的分类 id，默认 `stone/wood/glass/wool/concrete/terracotta/light/decor` |
| `bank.deposit-rate` | 存入折算率，`1.0` 表示按估值全额入账 |
| `bank.max-per-operation` | 单次存取/兑换上限，默认 `2304` |
| `bank.pay-shop` | 是否允许在系统商店用额度抵扣（仅 `bank.categories` 内的商品） |

### 商店批量回收

- 入口：`/shop sellall`，或在 `/shop` 主界面点击「批量回收」。
- 界面上方 27 格为输入区，可随意放入要出售的物品；点击「一键全部出售」一次结算。
- 支持 **Shift+点击背包物品**整组放入输入区，**Shift+点击输入区**整组取回背包。
- 商店不回收的物品、达到每日上限的剩余部分会留在格子里，关闭界面时自动退回背包（背包满则掉落在脚下）。
- 每次结算按商品分别扣除当日回收额度，并逐项写入 `SHOP_SELL` 账本。

### 玩家市场与邮箱

- 上架：`/market sell <单价> [数量|all]` 使用主手物品；默认上架整组。
  也可以在 `/market` 界面点击「上架主手物品」，在聊天栏输入单价后选择 1 / 16 / 64 / 全部数量上架。
- 上架费从卖家余额扣除，不退还；成交税按成交总额 3% 从卖家所得中扣除。
- 市场挂单默认 7 天过期；过期或下架的商品进入邮箱。
- 买家购买后商品进入邮箱，背包有空间时自动领取；邮箱满时购买会被拒绝。
- 邮箱默认容量 50、30 天过期；`/mail` 打开分页邮件列表，支持单封领取和全部领取。
- 市场挂单、邮箱内容与每日限额都保存在 `state.json`，正常重启不会丢失。
- 挂单、拍品与收购模板使用完整物品字节序列化（含 NBT / 数据组件），上架时还会做
  编码→解码回读校验，名称、附魔、Lore 等数据不会丢失。

### 界面导航

商店、市场、邮箱的每个页面都有「返回上一级」：子页面回到上一级页面，顶层页面回到服务器菜单
（未安装 `server-menu` 时等同关闭界面）；「关闭」按钮始终可直接退出。

### 收购订单

- 发布：主手拿一件目标物品作为样本，执行 `/order create <单价> <数量|all>`。
  托管金额 = 单价 × 数量，另收挂单费；资金立即从买家余额转入 `escrow:ORDER`。
- 界面发布有两种入口：
  - 「发布收购（主手物品）」：用主手物品作样本，输入单价后进入数量界面。
  - 「选择物品求购」：打开全部物品列表（按材质名排序、每页 45 个、可翻页），
    点击任意物品作为收购目标，再输入单价与数量。
- 数量界面使用 **增减按钮**（-64 / -16 / -1 / +1 / +16 / +64），实时显示托管总额、手续费、
  余额与「最大可买」；也可以一键设为按余额能买的最大数量。
- 交付：卖方用 `/order fill <编号> [数量|all]`，系统从背包按顺序扣除匹配物品
  （与原版 `isSimilar` 一致），买家托管资金即时结算给卖方，成交税从卖方所得扣除。
  物品与资金在同一次账本事务里提交：物品投递到买家邮箱（`ORDER_FILL`），
  买家在线且背包有空位时立即自动领取；买家邮箱已满时交付会被拒绝，物品不会丢失。
- 取消或过期时，未成交部分的托管资金原额退回买家余额；订单不会产生负数账户。
- 买家不能交付自己的订单；单个玩家同时进行的订单数受 `orders.slots` 限制。
- 托管资金的每一次进出都记入账本，`/eco doctor` 可校验 `escrow:ORDER` 与总账平衡。

### 拍卖行

- 上拍：主手物品作拍品，`/auction create <起拍价> [一口价|-] [数量|all]`，物品进入拍卖托管。
  也可以直接执行 `/auction` 打开拍卖行界面，点击「上拍主手物品」，按提示输入起拍价与一口价后选择数量。
  上拍费 = `max(auction.listing-fee-min, 起拍价 × listing-fee-rate)`，从上拍者余额扣入税收账户，不退还。
- 竞价：`/auction bid <编号> <金额>`，首次出价不低于起拍价；之后最小加价为
  `max(auction.min-increment, 当前价 × min-increment-rate)`，出价越高加价幅度越大。
  出价金额立即从买家余额转入 `escrow:AUCTION`；被更高价超过时原额退回，余额不足无法出价。
- 防狙击：截止前 `anti-snipe-seconds`（默认 60 秒）内出现新出价时，结束时间顺延到
  “出价时刻 + anti-snipe-seconds”，最多顺延 `max-extensions`（默认 5）次；出价者与卖家都会收到提示。
- 一口价：`/auction buy <编号>` 按一口价直接成交，当前最高出价者同时获得退款。
- 结算：默认 48 小时后由定时任务处理——有出价则物品发给最高出价者、成交款扣税后支付卖家；
  无人出价则物品退回卖家邮箱。邮箱已满时保留拍卖，下一轮重试。
- 撤拍：仅在无人出价时允许，物品退回卖家邮箱；上拍费不退。
- 成交与退款全部走账本事务，`/eco doctor` 可校验 `escrow:AUCTION` 与总账平衡。
- 到期提醒：拍卖结束前 10 分钟、收购订单到期前 60 分钟，若卖家/买家在线会收到一次提醒。

### 直接交易

- `/trade <玩家>` 发出请求，对方在 60 秒内执行 `/trade accept <对方>` 打开交易窗口。
  也可以直接执行 `/trade` 打开在线玩家列表：点击头颅发起请求，收到请求时对应头颅会高亮，点击即接受。
- 请求消息带可点击按钮：对方看到 `[点击接受]` / `[拒绝]`，发起者看到 `[取消申请]`；
  `/trade accept`、`/trade deny`、`/trade cancel` 均可省略玩家名，直接处理最近一条请求。
- 交易窗口 6 行：上方 2 行为自己可放置的物品区，中间 2 行实时展示对方物品（只读，
  空位是「对方物品」灰色隔板），下方为取消 / 确认 / 状态按钮。
- shift 点击背包物品会直接放进自己的交易区并实时同步给对方；交易区满时剩余物品留在背包。
  双击（收集）在交易窗口内被禁用，避免误把展示区物品收集到手上。
- 双方都点击确认后才交换物品；任一方关闭窗口、点取消或掉线，双方物品立即退回各自背包。
- 交换前会校验双方背包空间，空间不足时自动重置确认状态，不会吞物品。
- 交易不涉及金钱，金钱往来请使用 `/pay`。

### 奖励、财政与冻结

菜单联动：主菜单「每日签到」按钮直接调用 `/daily` 并展示签到状态；
「查看余额」会显示账户是否被冻结；管理员在「经济管理」面板内可以完成财政注入、
财政发放、冻结/解冻与流水查询，无需手动输入命令。

- 签到：`/daily`（也可 `/money daily`），每日一次。连签奖励 =
  `base + streak-bonus × (连签天数 - 1)`，超过 `streak-max-days` 后封顶；
  中断一天后从第 1 天重新开始。
- 在线奖励：每在线 `playtime.minutes` 分钟发放一次 `playtime.amount`，
  每人每天最多 `playtime.max-per-day` 次；在线时长统计在内存中，重启后重新累计。
- 签到和在线奖励都写账本（`REWARD_DAILY` / `REWARD_PLAYTIME`），是货币投放的主要来源。
- `/eco treasury pay <玩家> <金额> <原因>`：从服务器财政账户（税收收入）发放活动奖励，
  资金不足会直接拒绝；发放记录写入审计账本。
- `/eco treasury fund <金额> [原因]`：管理员向财政注入预算（从铸币账户划入），用于活动或补贴；
  同样写入审计账本，`/eco stats` 可看到财政余额变化。
- `/eco freeze <玩家>`：冻结该玩家的所有支出（转账、购买、上架费、出价等），入账不受影响；
  `/eco unfreeze <玩家>` 恢复。管理员 `take`/`set` 仍可操作冻结账户。
- `/eco audit <玩家> [页]`：按时间倒序读取月度审计账本，每页 10 笔，显示事务号、原因、
  收支方向与关联单号。

## 数据文件

| 文件/目录 | 说明 |
| --- | --- |
| `state.json` | 最近一次快照：玩家/系统/托管余额、玩家名称与时间戳、商店每日限额、市场挂单、收购订单、拍卖、邮箱、事务序号 |
| `journal.jsonl` | 已提交但尚未进入快照的事务；启动时自动回放 |
| `ledger/YYYY-MM.jsonl` | 按月切分的审计账本，只追加 |
| `backup/` | 自动状态备份，默认保留 14 份；迁移前也会备份旧账户文件 |
| `accounts.yml` | 旧版账户文件，仅用于迁移；迁移成功后保留作为回滚参考 |

不要手动编辑 `state.json` 或 `journal.jsonl`。升级或迁移前请停服并备份整个
`plugins/economy/` 目录。

## 从旧版本迁移

首次以新版本启动时：

1. 如果 `state.json` 不存在，读取 `accounts.yml` 中的 UUID 与余额。
2. 原样写入玩家余额，并把 `system:MINT` 设为玩家余额合计的相反数，保证账本合计为 0。
3. 备份 `accounts.yml` 到 `backup/accounts-<时间>.yml`。
4. 写入 `state.json`；之后启动优先使用 `state.json`，忽略旧的 `accounts.yml`。

迁移失败时插件会记录错误并禁用自身，不会带着空账户启动。

## 扩展 API

插件通过 Bukkit `ServicesManager` 注册 [`EconomyService`](src/main/java/com/xiyuan/plugmc/economy/api/EconomyService.java)，
其他插件可将 Economy 声明为软依赖后获取服务：

```yaml
softdepend: [economy]
```

```java
EconomyService economy = Bukkit.getServicesManager().load(EconomyService.class);
if (economy != null) {
	UUID playerId = player.getUniqueId();
	economy.deposit(playerId, new BigDecimal("25.00"));
	player.sendMessage("余额：" + economy.format(economy.getBalance(playerId)));
}
```

原有方法保持不变；新增的默认方法包括 `has(UUID, BigDecimal)`、
`transfer(UUID, UUID, BigDecimal, String reason)` 和 `getDecimalPlaces()`。
`deposit`、`withdraw`、`transfer` 的金额必须大于零且符合货币精度；`setBalance` 允许零。
`withdraw` 和 `transfer` 在余额不足时返回 `false`，参数错误抛出 `IllegalArgumentException`，
持久化失败抛出 `UncheckedIOException`。

操作同步、线程安全，并通过 journal 立即持久化；建议在主线程调用，避免磁盘 I/O 阻塞游戏线程。
`server-menu` 已依赖本插件，升级后请整体重启服务器，不要使用 `/reload`。

### 交易事件

每次资金事务提交成功后都会触发 `EconomyTransactionEvent`（同步，主线程），可用于成就、统计、日志等联动：

```java
@EventHandler
public void onEconomyTransaction(EconomyTransactionEvent event) {
	if ("MARKET_BUY".equals(event.reason())) {
		BigDecimal paid = event.playerDelta(playerId);
	}
}
```

事件包含 `reason`（如 `PAY`、`MARKET_BUY`、`AUCTION_SETTLE`）、`reference`（业务编号）、`sequence`（事务序号）
以及全部账本分录；另有 `/baltop` 排行用的 `EconomyService#topBalances(int)`。
不要在事件中再次发起经济操作，避免递归事务。

管理面板等只读展示可以加载 `EconomyAuditService`：

```java
EconomyAuditService audit = Bukkit.getServicesManager().load(EconomyAuditService.class);
for (EconomyAuditService.Check check : audit.doctorChecks()) {
	// check.passed() / check.name() / check.detail()
}
```

它提供 `statsLines()`、`doctorChecks()`、`reminders()`、`selfTestChecks()`，不修改任何数据。
`server-menu` 的「经济管理」页即基于该服务。

### 系统商店目录与议价购买（ShopCatalogService）

`ShopCatalogService` 通过 `Bukkit.getServicesManager().load(ShopCatalogService.class)` 获取，economy 未加载或停用时返回 `null`。

- `catalog()` / `find(idOrMaterialOrAlias)`：只读的不可变目录快照。条目字段为
  `id`、`displayName`（aliases 第一项，否则 id）、`material`、原价 `buyPrice`、生效的
  `dailyBuyLimit`（商品覆盖值，否则全局值，0 表示不限）和全部 `aliases`。每次调用返回新集合，可跨线程读取。
- `bargainBuy(Player, itemId, quantity, negotiatedUnitPrice)`：服务端主线程同步调用，以商定单价
  走完整系统商店结算（每日限额、背包、余额、交易税、建材银行抵扣与退款）。数量须为 1..2304，
  单价须大于 0 且小数位不超过 `EconomyService#getDecimalPlaces()`；议价 API 不校验底价，
  由调用方在调用前把关。成功（含背包中途放不下时的部分交付并退款）返回 `success=true` 和实际
  `quantity`，以及货款 `goodsTotal`、税 `tax`、应付 `charge`、银行抵扣 `bankPaid`、钱包实付 `paid`、
  净货款 `net`；失败返回 `success=false`、`quantity=0` 和 `ResultCode`。`message` 是已经发给玩家的
  中文提示，调用方不要重复发送。
- `taxFor(subtotal)`：按当前 `ShopConfig` 百分比税率向上取整到货币精度。
- 议价成交的账本原因是 `SHOP_BARGAIN`（reference 为商品 id），部分交付的退款仍为 `SHOP_REFUND`；
  普通 `/shop buy` 仍为 `SHOP_BUY`。

### 非玩家店主账户结算（MerchantAccountService，1.0.0）

`Bukkit.getServicesManager().load(MerchantAccountService.class)`。账户键只能是非保留的自定义键（例如 `shopkeeper:afu`），不能是 `player:`/`system:`/`escrow:`。

- `setup(key, openingBalance, reason)`：首次开户并发放开店资金，从 `system:MINT` 以同一账本原子转入、记 `reason`（例如 `SHOPKEEPER_OPENING_CAPITAL`）；已有账户不会改余额，因此重入/重放安全。
- `balance(key)` / `hasAccount(key)` / `ensureAccount(key)`：只读真实账本余额；`ensureAccount` 只创建 0 余额账户，不发钱。
- `playerPays(key, playerId, goodsTotal, tax, reason, ref)`：玩家付款；玩家账户、店主账户、`system:TAX` 三方平衡，检查玩家账户冻结与余额。
- `shopPays(key, playerId, grossTotal, tax, reason, ref)`：店主回收付款；店主账上扣 gross，玩家到账 gross-tax，税进 `system:TAX`；检查店主账户余额，不足时失败。
- `refundPlayer(...)`：回收/退款原路退还；`adminFund(...)` 仅管理员从 MINT 注资，作为对账用。
- 所有金额必须非负、最多 `decimalPlaces` 位；每次调用都返回结构化结果，不抛业务异常。本服务只处理资金；真实库存/物品交付由调用方（shopkeeper）在主线程处理并保证失败回滚。

## 构建与部署

```powershell
.\gradlew :plugins:economy:build
python scripts/run_paper.py --build-plugins
python scripts/deploy_paper.py --plugin economy
```

部署后需要重启服务器；日志中出现 `经济系统 已启用` 表示加载成功。
