# Stocks — 虚拟公司交易所

测试服用的 Paper 插件：让玩家用 `economy` 的**金币**买卖 5 家虚拟公司的股票。官方做市商持续报价，
单人在服也能随时买卖；服务器里的真实活动（挖矿、收获、炼铁、钓鱼、商店/市场/拍卖/收购成交）驱动
公司营收、每股价值和实物分红。**不新增任何货币、代币或积分**。

## 入口

- **服务器菜单 → 交易与经济 → 虚拟公司交易所**（全部交互都在箱子 GUI 里点击完成）。
- 未安装 `server-menu` 时，`/stock` 或 `/stock open` 仅作为打开同一界面的快捷方式。

## 五家公司与真实数据来源

| 代码 | 公司 | 数据来源（服务器真实行为） | 经营收入默认口径 | 分红实物 |
|---|---|---|---|---|
| `FARM` | 金穗农庄 | 复用 `news` 的农作物实时统计（`NewsService.currentPreview()` 的 `crops` 增量） | 普通作物 1.00/个，南瓜/西瓜片 3.00，甘蔗 1.50 | 面包 |
| `MINE` | 深岩矿业 | 复用 `news` 的矿物实时统计（`minerals` 增量） | 煤 0.50、铜 0.80、铁 1.00、金 3.00、红石 0.50、青金石 0.60、绿宝石 6.00、钻石 10.00、石英 0.30、下界金 1.00、远古残骸 25.00、硫磺/朱砂/烈性硫磺 0.50 | 粗金 |
| `STEEL` | 赤炉钢铁 | `FurnaceExtractEvent`：玩家亲手从熔炉/高炉取出的铁锭 | 1.50/个 | 铁锭 |
| `FISH` | 蓝湾渔业 | `PlayerFishEvent(CAUGHT_FISH)`：成功收竿 | 鱼 1.00、宝物 5.00、垃圾 0.20 | 熟鳕鱼 |
| `TRADE` | 远方商行 | `EconomyTransactionEvent`：商店/市场/拍卖/收购的成交类事务 | 成交总额（不含税）× 5% | 绿宝石 |

口径与防刷：

- 矿物/农作物直接复用 `news` 的实时累计值与防刷口径（生存模式挖矿、实际收获才计；创造/命令/自动化不算）。
  插件首次启用时以当前周报累计值为基线，之前的产量不计入；之后每秒读增量；重启时同一周只补计停机期间的新增，
  **不重复计入**；跨周从新周累计重新开始。
- 炼铁只算玩家亲手取出（漏斗自动输出不触发该事件）；钓鱼只认成功收竿的 `CAUGHT_FISH`。
- 商行只认成交类原因：`SHOP_BUY`、`SHOP_BARGAIN`、`SHOP_SELL`、`MARKET_BUY`、`AUCTION_SETTLE`、
  `AUCTION_BUYOUT`、`ORDER_FILL`；`/pay` 转账、上架费、撤单、流拍、退款、**股票买卖本身（`STOCK_BUY`/`STOCK_SELL`）都不算**。
- 可选 `trading.per-player-cycle-cap`：单个玩家每个结算周期对同一公司的收入计入上限（默认 0 不限）。

## 行情与交易规则

- **仅与官方做市商成交**（不做玩家间撮合、不做市价/限价委托、不做空、不融资）。
- 每股价值 `V`：初始为发行价；每笔经营收入 `r` 按 `profit-share`（默认 50%）留存进公司，`V += r×share ÷ 总股本`；
  其余进本周期分红池。每个结算周期扣 `operating-cost`（`V` 不会低于 1.00）。买卖本身不改变 `V`。
- 做市库存 `S`：初始 `initial-inventory`；玩家买入 `S -= n`，卖出 `S += n`。创始锁定股 = `总股本 − initial-inventory`，不交易、不分红。
- 报价台阶：`s(n) = (initial-inventory − S ± n) ÷ 总股本`，`mid(n) = V × (1 + price-impact × s(n))`；
  玩家买入第 n 股：`ask(n) = ceil(mid × (1 + half-spread), 0.01)`；卖出第 n 股：`bid(n) = floor(mid × (1 − half-spread), 0.01)`。
  默认 `price-impact = 1.0`、`half-spread = 0.5%`。逐股成交，界面先给逐股价与总额预览。
- 约束：单笔最多 `trading.max-order-shares`（默认 50）股；可买股数受钱包余额、柜台库存、单笔上限、可选持仓上限限制；
  可卖股数受持仓限制；做市专户现金不足时**拒绝收购**并提示；停牌（`halted`）时暂停买卖，经营与分红照常。
- 交易税 `trading.trade-tax-rate` 默认 `0`。若打开：买入在货款外加、卖出从到账里扣，税进 `system:TAX`。
- `trading.max-holding-ratio` 默认 `0`（不限），可设置每玩家最多持有总股本的比例。

## 周期结算与实物分红（只分实物，不分金币）

- 默认每个自然日 00:00（Asia/Shanghai）结算一次；测试期可在 `config.yml` 把 `settlement.period` 改成 `1h`/`4h`/`30m` 等。
  停机错过结算时，开服只补结算**一次**，不按离线周期重复扣。
- 结算顺序：先扣经营成本降低 `V` 并记录参考价（涨跌幅基准）→ 把本周期分红池折成实物份数：
  `总份数 = 分红池 ÷ dividend-unit-value` → 按**结算时各玩家持股占全部玩家持股的比例**分配（做市库存股、创始锁定股不参与）。
- 每人的份额 `= 总份数 × 本人持股 ÷ 玩家持股总数`（8 位小数向下截断）；累计零头 `dividendCarry` 保留到下次，满 1 个才发。
- 没有玩家持股时，本周期分红池**滚存**到下一周期，不清零。
- 发放：结算时在线且实际玩家背包有空位 → 直接进背包并记 `receivedItems`；离线、背包满或发放失败 → 记入 `pendingItems`
  待领，不丢失。玩家下次进服会收到提示，在「我的持仓」或首页点「领取分红」即可；背包放不下的部分继续留在待领。
- 账本只记录真金币：开户启动资金 `STOCK_EXCHANGE_OPENING_CAPITAL`、买入 `STOCK_BUY`、卖出 `STOCK_SELL`、追加做市资金
  `STOCK_EXCHANGE_ADMIN_FUND`。分红是实物，不产生金币分录。

## 默认公司参数

| 参数 | FARM | MINE | STEEL | FISH | TRADE |
|---|---:|---:|---:|---:|---:|
| 总股本 | 200 | 160 | 120 | 80 | 240 |
| 发行价 / 初始 V | 10.00 | 15.00 | 12.00 | 8.00 | 20.00 |
| 做市初始持股 | 120 | 80 | 60 | 40 | 120 |
| 做市专户启动资金（首次一次性由 MINT 转入） | 1500.00 | 5000.00 | 800.00 | 300.00 | 12000.00 |
| 每周期经营成本 | 1.00 | 4.00 | 3.00 | 0.50 | 6.00 |
| 分红品 / 折算价 | 面包 3.00 | 粗金 16.00 | 铁锭 15.00 | 熟鳕鱼 6.00 | 绿宝石 20.00 |

做市专户为 `economy` 账本里的非玩家账户：`exchange:stocks:farm`、`exchange:stocks:mine`、`exchange:stocks:steel`、
`exchange:stocks:fish`、`exchange:stocks:trade`（前缀可在代码构造时改；`MerchantAccountService` 天然允许非保留前缀）。
首次启用时各自按 `market-capital` 从 `system:MINT` 一次性转入并记审计；重启幂等，不重复发放。

## 界面（全部可视化点击，无需指令）

| 页面 | 能做什么 |
|---|---|
| 交易所首页（`/stock`） | 看 5 家公司现价、涨跌、本周期营收/分红池、本人持股；进公司详情、我的持仓、经营快报、领取分红；管理员可见「交易所管理」入口 |
| 公司详情 | 买一/卖一、现价、每股价值、参考价、柜台库存与专户现金、经营与分红说明、最近影响该公司的快报、我的持仓；按钮：买入、卖出、看日K线（聊天栏）、返回 |
| 买入/卖出数量页 | `-10/-5/-1/+1/+5/+10` 步进、按余额/持仓/库存/单笔上限自动取「最大」、逐股价格预览与预计总额、确认成交/取消 |
| 我的持仓 | 各公司持股、买入均价、当前卖出价、市值、浮动盈亏、分红零头、已领实物、待领实物；一键领取全部 |
| 经营快报 | 服务器真实活动记录（分页，28 条/页），可看到自己做的事如何给公司带来营收 |
| 交易所管理（OP） | 各公司状态；立即结算全部；对账自检；重载配置；进入单家公司可停牌/复牌、追加 100/500/1000/5000 做市资金、单独结算 |

**K 线**：公司详情/买入卖出页点「查看日 K 线（聊天栏）」，只给点击的玩家在聊天栏发送：
标题（现价、涨跌幅、最近 N 个交易日）+ 价格刻度与蜡烛图（`█` 实体 / `│` 影线，红涨绿跌黄平盘）+ 日期轴 + 当日开高低收/成交量/营收。
K 线按自然日（北京时间）聚合，每天一根，最多保留 `kline.max-days`（默认 30）根；没有成交/事件的日子不补假数据。

## 管理命令（仅供控制台/OP 运维；玩家无需使用）

`stock` 命令的玩家入口只打开界面；运维子命令：

| 命令 | 作用 |
|---|---|
| `/stock admin status` | 各公司报价、库存、专户、周期营收/分红池、下次结算与 news 联动状态 |
| `/stock admin doctor` | 对账：股份守恒（柜台 + 玩家 + 锁定 = 总股本）、专户余额非负 |
| `/stock admin settle` | 立即执行一次全局周期结算并发放实物 |
| `/stock admin reload` | 热重载运行参数与事件单价；股本/初始库存/初始价值/分红品/启动资金等结构字段变更会拒绝并提示重启 |
| `/stock admin halt <代码> [原因]` / `resume <代码>` | 停牌 / 复牌 |
| `/stock admin fund <代码> <金额>` | 从 MINT 向某公司做市专户追加资金（记审计） |
| `/stock admin kline <代码>` | （玩家/控制台可读）聊天栏输出该公司的 K 线 |
| `/stock admin grant <在线玩家> <代码> <股数>` | 以当前逐股报价替该玩家买入（测试辅助，仍走真实账本） |

## 配置 `plugins/stocks/config.yml`

主要键：`settlement.period/auto-settle`、`trading.half-spread/trade-tax-rate/trade-revenue-rate/max-order-shares/max-holding-ratio/per-player-cycle-cap`、
`kline.max-days`、`feed.news-poll-seconds/feed.capacity`、`records.global-trades/per-player-history`，以及 `companies.<CODE>` 各字段。
所有金额使用 `economy` 的 `decimal-places`；行情/份额计算用 `BigDecimal`，不闭用浮点。

## 数据与一致性

- 数据目录 `plugins/stocks/`：`state.json`（公司、玩家持仓、K 线、快报、news 增量基线、下次结算时间、成交序号）与 `backup/`（最近 14 份）。
  写入采用临时文件 + 原子替换；`state.json` 损坏时拒绝加载并报错，不覆盖旧数据。
- 所有状态修改在主线程同步完成。每次成交/领取/结算/管理操作后立即保存；另有 30 秒定时保存与停用保存。
- 真金币全部走 `economy` 的 `MerchantAccountService` 复式记账接口（`setup` 幂等开户、`playerPays`、`shopPays`、`adminFund`）；
  股票/持仓/分红池只存在 `stocks` 自己的 `state.json`。
- 与服务端其他插件的关系：`depend: [economy]`、`softdepend: [news, server-menu]`。
  若 `news` 未启用，FARM/MINE 的新闻驱动自动关闭（界面状态提示 `news 联动：关`），其他三家公司照常；
  `server-menu` 通过 `ServicesManager` 的 `StockMenuService` 打开交易所首页。
- 对账：`/stock admin doctor` 检查每家股份守恒与专户余额；`/eco doctor` 继续检查整个 economy 账本合计为 0。

## 财经新闻数据源（`news 0.2.0+`）

`stocks 0.1.1` 通过 `ServicesManager` 注册只读接口 `FinanceNewsSource`（`com.xiyuan.plugmc.news.api`），
`news` 的「财经新闻」板块用它按自然日区间生成真实数据新闻（不调用大模型、不预测）：

- **行情综述**：区间内涨/跌/平公司数、有成交公司数、合计成交量/成交额、合计经营收入、待分红池、最好/最弱公司、停牌数。
- **公司新闻**（每家一条）：区间起止价/涨跌幅/最高最低、区间经营收入、累计经营收入、当前周期营收与分红池、区间成交量/额、当前买一/卖一、柜台库存、专户现金、停牌风险、经营来源说明。
- **分红公告**：区间内最近一次结算；实际派发时写明实物与件数（`Company.lastCycleDistributed` 记录真实发放量），无人持股时说明滚存。

数据全部来自 `MarketEngine` 的真实状态（日 K 线、公司周期/累计营收、`lastSettledAt`/`lastCycleRevenue`/`lastCycleDividendPool`/`lastCycleDistributed`、最新报价、停牌），生成过程**只读**、不修改任何行情或账本。
`news` 在周一结算时把财经新闻随周报快照持久化；启用本功能前已发布的周报（如测试服 W51，12-14 至 12-20）由 `news` 自动回溯补上（当时无成交/营收，新闻如实写「0 涨 5 跌、本期无成交、经营收入 0.00」）。
`stocks` 未启用时 `news` 仍能正常工作，只是财经板块显示暂无数据；`stocks` 的股票/经营/分红逻辑本身不依赖该新闻接口。

## 构建、测试与部署

```powershell
.\gradlew :plugins:stocks:test
.\gradlew :plugins:stocks:build :plugins:server-menu:build
```

2026-12-19 首次上线（测试服）：`stocks 0.1.0` + `server-menu 0.6.1`；5 个做市专户开户共 19,600.00 金币启动资金
（FARM 1500 / MINE 5000 / STEEL 800 / FISH 300 / TRADE 12000），首次启动日志逐家打印「做市专户开户 … 仅首次发放」，
`stock admin status`、`stock admin doctor`、`eco doctor` 全部通过。

2026-12-23 财经新闻上线：`stocks 0.1.1` + `news 0.2.0` + `server-menu 0.6.2`；`stocks` 新增只读财经数据源与
`lastCycleDistributed` 结算派发记录，`news` 新增「财经新闻」首页入口/列表/详情/聊天栏与 `/news finance [周]`，
已有 W51 周报自动补 6 条财经快照（真实数据：无成交、无营收、仅经营成本导致 5 家全跌）。

## 当前版本范围与已知限制

- 第一版只做官方做市；不支持玩家间挂单、限价单、做空、融资。
- 默认每日结算；测试期可在配置改成更短周期后重启生效。
- `economy` 的 `/eco stats` 未单独列出 `exchange:stocks:*` 专户（可在 `stock admin status` 与 `/eco audit` 流水里看到）。
- K 线是聊天栏文本蜡烛图（方块字符），不是图形窗口；每根日 K 线需要真实成交或营收/结算价事件驱动。
- 不提供排行榜、活动、比赛（按需求第一版不做）；分红只发实物，不发金币。
