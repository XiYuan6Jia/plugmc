# shopkeeper

测试服 AI 店主「阿福」：在 Minecraft 里聊天、还价、按玩家 UUID 持久保存记忆。
**自 0.2.0 起，原 `llm-chat` 聊天机器人「小页」的 @npc、进服欢迎、公开聊天接话/吐槽工作已并入同一个阿福店主，不再另设第二个人格。**

## 玩家入口

- `/sk <内容>`（别名 `/shopkeeper`、`/dianzhu`）：私聊店主。例：`/sk 你好`、`/sk 一打火把可以便宜点吗？`
- 公开聊天 `@npc <内容>`：保留以前的入口，但回答来自同一个阿福店主（同一人设、同一记忆、同一价目规则），默认广播回复。
- 公开聊天 `@店主 <内容>` / `@shopkeeper <内容>`：也是找同一个店主，但只私发回复。
- 普通公开聊天（非 @ 触发）会按旧 llm-chat 的概率随机接话（`banter.*`，同一个阿福口吻）；插件公告/部分 `/say` 也可触发（`banter.system-chat`）。
- 进服欢迎：`welcome.*`，沿用旧 llm-chat 的线上默认（全服广播；想私发就设 `broadcast: false`），模板支持 `{player}`、`{online}`、`{name}`；新玩家默认还会额外收到一条快捷键提示（`shopkeeper.join-hint`，默认 false，0.2.0 用欢迎语统一提示）。
- 议价：店主认可后会发一条可点击的「确认购买」报价单（带有效时间），点击或在聊天栏执行 `/sk confirm <编号>` 完成真实扣款购买；`/sk cancel <编号>` 取消。
- `/store` 仍可正常使用系统商店。成交逻辑走 economy 的交易账本、余额、每日限购、交易税和建材银行抵扣。
- **0.3.0 店铺界面**：`/sk` 打开「阿福的铺子」主界面；「我要买」按默认售价直接买，「我要卖」按默认收购价直接卖给店主，均有 1/16/64 快捷按钮；详情页点击「讨价还价」后按提示在聊天栏 `/sk` 出价。`/sk shop`、`/sk buy`、`/sk sell` 也可直接进入对应页面。

## 店主自己的钱包和库存（0.3.0，服务器权威）

- 店主的钱是 economy 账本中的非玩家账户 `shopkeeper:afu`（可用 `shop.account-key` 修改），不是管理员可随意修改的展示数字。首次启用按 `shop.opening-coins`（默认 800.00）从 `system:MINT` 记账转入一次；`merchant.json` 的 `capitalGranted` 标记只发一次，重启不重复发放。
- 库存是 `merchant.json` 中每项商品的真实件数，初始为 0；首次启用按 `shop.starter-stock`（默认 火把64、面包32、煤炭64、铁锭32、铜锭32、石头64、橡木原木64，共 352 件）一次性配给并由 `stockGranted` 标记，之后永不自动补货。关闭 `shop.grant-on-init` 则不配初始库存。
- 默认售价取 economy 目录原价；默认收购价取原价 50%（`BuyPrice`）；每项都有可改的默认价，`/sk` 的详情页、聊天议价都用这个基准。没有资金就不会凭空补贴：玩家卖物前先校验店主钱包够付 gross，再从店主账户扣款；卖完库存不够则拒绝。
- **玩家从店主买**：校验店主实际库存 ≥ 数量、玩家余额 ≥ 货款+3% 税、背包放得下；成功后玩家付钱（货款进店主账户，税进 `system:TAX`），库存扣减并发货。任何一步失败都回滚，不扣钱。
- **玩家卖给店主**：只接受无附魔、无自定义名/lore 的普通物品（防止贵重 NBT 按普通物品回收）；校验背包真实持有数量、店主当前现金 ≥ 货款、店主库存未满；扣除物品后从店主现金付 gross，3% 税从货款扣，净额进玩家钱包，物品入店主库存。
- 聊天议价现在也按同一钱包/库存结算：`buy` 报价被限制在默认售价与最低售价之间，`sell`（玩家卖店主）限制在默认收购价与最低收购价之间；报价单会显示「确认购买」或「确认卖给店主」按钮，点击后仍走真实库存和余额校验。库存不足/店主现金不足/背包不足都会给出原因，报价可保留重试直至过期。
- 账本原因：直购 `SHOPKEEPER_BUY`、直卖 `SHOPKEEPER_BUYBACK`、议价 `SHOPKEEPER_BARGAIN_BUY` / `SHOPKEEPER_BARGAIN_SELL`、开店资金 `SHOPKEEPER_OPENING_CAPITAL`、发货失败退款 `SHOPKEEPER_REFUND`。所有资金都通过 economy 的 `MerchantAccountService` 原子记账；经济 `eco doctor` 仍检查账本合计为 0。
- 注意：economy 1.0.0 新增 `MerchantAccountService`；shopkeeper 0.3.0 会延迟一 tick 寻找 economy 服务，兼容插件启用顺序。**economy 1.0.0 与 shopkeeper 0.3.0 必须一起上传**，同时更新 `plugins/shopkeeper/config.yml` 增加 `shop:` 段（旧配置没有时用默认值，但建议显式上传）。

## 旧 llm-chat 合并/停用（0.2.0）

- `chat.disable-legacy-llm-chat: true`（默认）时，shopkeeper 在所有插件启用完成后（下一个主线程 tick）自动停用旧 `llm-chat` 插件实例；日志出现「已停用旧 llm-chat 小页，由 AI 店主接管 @npc/欢迎/接话」。**避免 alias/欢迎/吐槽双发以及按两个 API 计费。**
- 旧 `llm-chat` 的 jar 不必手工删除；被停用后不再监听聊天、不再定时/接收请求。若以后要单独找回旧插件，先设 `chat.disable-legacy-llm-chat: false` 并确保同时只启用一个实现。
- 旧 llm-chat 的 `/npc` 命令由旧插件自己的 `plugin.yml` 注册，Paper 在旧插件 disabled 时会拦截该命令（Folia/Paper 26.3 实测不能只替换 executor）；**请改用 `/sk` 的等价管理命令**：`/sk status`、`/sk clear`、`/sk chat <内容>`、`/sk welcome <玩家>`、`/sk banter <内容>`、`/sk reload`。
- `plugins/llm-chat` 源码也已同步升级到 0.1.3：默认 WorkBuddy 网关 + SSE 流解析；`apiKey` 留空时优先共享 `plugins/shopkeeper/secrets.env` 的 `SHOPKEEPER_API_KEY`（其次环境变量 `SHOPKEEPER_API_KEY` / `WORKBUDDY_API_KEY`），默认人设也改为阿福。它现在只作为**回退/独立使用**的兼容实现，正常线上由 shopkeeper 接管并停用。
- 旧 `plugins/llm-chat/config.json` 不需要删除；它被停用后不会被调用。要让升级版 llm-chat 作为独立回退时也用 WorkBuddy，需把它的 `api.baseUrl` / `api.model` / `api.stream: true` / `apiKey: ""` 更新（仓库的 `build/llm-chat-config-workbuddy.json` 是由旧配置迁移出的无密钥配方；也可直接参考 `plugins/llm-chat/config.example.json`）。

## 测试服配置与密钥

- 数据目录：服务器 `plugins/shopkeeper/`。首次启动生成 `config.yml`；`memory.json`、`offers.json` 为持久记忆和报价单。
- 临时使用的是主管提供的 WorkBuddy 官方网关测试服直连凭据（`https://copilot.tencent.com/v2`，模型 `deepseek-v4.1-flash`）。该网关**只支持 `stream=true`**，shopkeeper 与升级后的 llm-chat 均已按 SSE 读取并拼接 `delta.content`。
- **密钥不入库**：只在插件数据目录的 `secrets.env`（`SHOPKEEPER_API_KEY=...`，不入 git），或服务器环境变量 `SHOPKEEPER_API_KEY`。config.yml 的 `api.api-key` 保持空。本地凭据在 `.local/shopkeeper/workbuddy.env`，由部署脚本转为 `secrets.env` 上传，不写进日志。
- 线上 0.1.0 部署时已经上传 `plugins/shopkeeper/secrets.env` 且验证可用；0.2.0 无需更换 Key（同一个 `SHOPKEEPER_API_KEY`）。
- 换新 Key：编辑服务器 `plugins/shopkeeper/secrets.env`，把 `SHOPKEEPER_API_KEY=` 后面替换为新 key，执行 `/sk reload`（或重启）。无需改配置、无需重新构建。llm-chat 0.1.3 的共享 Key 读取也指向该文件。
- 如把 API 从 WorkBuddy 换成其他 OpenAI 兼容服务：改 `config.yml` 的 `api.base-url` 和 `api.model`；非流式 JSON 响应插件也兼容。

## 讨价还价规则（服务器权威）

- 模型只负责自然语言和给出 `offer`；插件校验商品 id / 数量 / 价格并**强制收敛到 `[最低可接受单价, 原价]`**。
- 默认最大让价 15%（原价 12.00 → 底价 10.20）；单笔原价总额上限 1200 金币、数量上限 256。按单价让价，最后总价含 economy 原样的 3% 交易税，四舍五入规则由 `ShopCatalogService.taxFor`/`bargainBuy` 服务器计算。
- 报价单 120 秒有效；同一报价单只能确认一次；每人每个商品每日最多还价 4 次（由 `OfferBook` 持久化）。
- 真实扣款与发货只在点击确认时由 `ShopCatalogService.bargainBuy(...)` 同步完成：校验余额、每日限购、权限、商店开关、背包空间，复用 `SHOP_BARGAIN` 账本原因，背包部分容量不足按现有部分退款逻辑处理。
- 超过 `max-ticket`、目录外商品、模型乱报价都不会成交。模型提示词明确禁止虚构成交、赠送、赊账、绕限购等。

## 每周 AI 上架与定价（0.4.0）

- 购买页现在只展示 **有库存且 `listed=true`** 的商品；`stock` 归零时购买页立即不显示（0.5.0 起 `listed` 作为 AI 意愿保留，由 `stock>0` 过滤），卖光不会再显示缺货占位。卖场详情页也不买未上架项；卖场 AI 文本目录同样只列可买的。
- `MerchantBook.Entry` 新增 `listed`、`soldQty`（玩家从店主买入的数量）、`boughtQty`（店主从玩家回收的数量）。旧 `merchant.json` 首次升级时，把所有当前有库存的商品先上架（`migrateListings`），保证上线瞬间店铺不空；之后完全交给 AI 周复盘。
- 新增 `WeeklyReviewer` + `WeeklyReview`：商店自带的每周 AI 复盘。每隔一段时间检查 ISO 周（Asia/Shanghai）；发现本周尚未复盘就异步调用 WorkBuddy，输入：
  - 每种有库存商品的当前库存、当前售价/收购价、上周店主卖出/回收数量；
  - `EconomyTransactionEvent` 记录的全服系统商店 `SHOP_BUY`/`SHOP_BARGAIN` 成交次数（`globalTradeEventsThisWeek`）；
  - `NewsService` 的最近已发布周报或本周预览：矿物开采、农作物产量统计。
- AI 返回 `{summary, items:[{item, listed, sell, buy, reason}]}`；服务器强制校验：
  - 只能从有库存商品选择上架，最多 `weekly.max-listed` 种（默认 24）；
  - 售价限制在目录原价的 `[min-sell-factor, max-sell-factor]`（默认 0.85–1.15），收购价限制在 `[min-buyback-factor, max-buyback-factor]`（默认 0.30–0.55），且 buy < sell；
  - 全部下架/空/非法 JSON 视为无效，不应用（下次重试，每 5 分钟最多一次）。
- 成功后保存 `lastPriceReviewWeek` / `lastPriceReviewSummary`，归零本周交易计数；同一周不重复复盘。`/sk weekly` 查看上次复盘、`/sk weekly now` 管理员手动触发、`/sk listed` 查看当前上架清单。`weekly.enabled` 可关。
- 周复盘基于当前周 ISO 周；news 插件未安装时仍会按时间每周复盘，只是没有新闻产出数据（无新闻统计时只用库存/交易量）。装上 news 0.1.0 后自动使用它的 `NewsService`。
- 首启/升级后第一个 ticker（约 60 秒内）会对当前周执行首次复盘：如果 WorkBuddy 正常返回，它会决定本周上架哪些有货商品并调整价格；如果 API 失败会保留原价原上架状态，后续重试。

## 0.4.1：报价链接改为交易菜单 + 非 JSON 回复兜底

- 店主给报价时聊天栏的链接从「直接扣款确认」改为 `[打开报价单并确认购买]` / `[打开报价单并确认出售]`，点击执行 `/sk offer <编号>` 打开报价交易菜单：显示商品、数量、商定单价、货款、交易税、实付/到手、有效期，有「确认购买/确认卖给店主」与「取消报价」按钮。确认仍走原 `OfferBook.claim` 一次性扣款/发货流程。`/sk confirm <编号>` 仍可直接使用。
- 模型偶尔返回纯文本时不再只发「回复格式异常」：先自动追加一条纠正消息重试一次转成合法 JSON（max_tokens 至少 700）；仍失败就按纯文本回复展示，不丢回复。纯文本中若同时出现目录商品名、数量、明确单价（如「10个石头，单价1.62」），`Brain.plainFallback` 会保守解析为报价并照常 clamp/校验；没有明确数量价格则只聊天、不生成订单。
- `api.max-tokens` 默认从 420 提到 900，每轮追加 JSON 格式提醒，减少输出被截断导致的解析失败。

## 0.5.0–0.5.2：收购由 AI 每周决策，店主自负盈亏

- **不再默认回收全部 776 种商品**：`sellable=true` 只是历史字段；现在唯一的收购依据是 `MerchantBook.Entry.buyback=true` + `buyLimit`。第一次加载 0.5.0 时 `migrateBuybacks()` 会关掉旧的“全员自动回收”、清空 `lastPriceReviewWeek`，让 weekly ticker 在几秒内重新请 AI 生成本周收购清单；在 AI 返回前收购关闭（不会沿用旧规则）。
- 每周 AI 复盘的 prompt 增加了全部 776 种目录候选（id / 名称 / 原价 / 库存 / 是否上架 / 上周售出回收 / 全局成交），要求同一个 JSON 多返回 `buybacks`：`[{"item":"stone","sell":1.90,"buy":1.10,"max":16,"reason":"..."}]`。prompt 明确：**你自负盈亏，收货的钱立刻从现金账户扣除，卖不出去就是你的亏损，不能指望服务器兜底；只能收有把握按高于收购价卖出的货；开裂铁砧这类没销路/冷门/溢出的货哪怕玩家想卖也绝不收；不讨好顾客收垃圾**。
- 服务器强制校验 `buybacks`：商品必须存在于目录；`sell` 夹到原价 0.85–1.15×，`buy` 夹到 0.30–0.55×；且 **buy ≤ floor(sell×0.85)**（留税与利润）；低于最低收购价则丢弃。`max` 必填正整数，最多 64 件/周，缺失或非法丢弃。每条 buyback 自动加入上架集合并占 `max-listed` 名额（与 items 合计 ≤24）；超出名额跳过。空数组 `[]` 表示本周不收购任何货；只有 buybacks 没有 items 也是合法结果。
- 所有玩家入口统一拦截：
  - `/sk` →「我要卖」只列出 `buyback=true` 且本周额度（`buyLimit - boughtQty`）还没用完的商品；不再显示全量 776 种。没有可收的货时显示“阿福本周不收购”。
  - 卖货详情只显示能收的数量（1/16/64，额度不足的快捷按钮隐藏）；lore 显示商定收购价与本周剩余额度。
  - 聊天议价卖店主：`merchantBounds` 对未列入 buyback 的商品不生成报价；`createOffer` 检查收购额度和数量；`MerchantService.sell` 在真正扣物/付款前再次强制校验，防止绕过。
  - 成交后店主现金按 gross 扣、库存真实增加、`boughtQty` 增加；额度用完本周不能再收；下周复盘重新决策并归零计数。
- `listed` 现在只表示“AI 愿意出售”，不再在库存归零时被清掉；购买页始终按 `stock>0 && listed` 过滤，零库存绝不显示。AI 批准收购但当前零库存的商品，等玩家卖给店主后库存为正就会出现在购买页，实现“收了就能卖”。
- 说明：`items[].buy` 现在只是给在售商品标的参考价，不会让店主收购任何东西，真正收购只看 buybacks。
- 零成交/零热度时，prompt 仍允许 AI 选择“少量、低价、易卖的日用品”做小额度试收（例如 2~5 种、每种最多 6~8 件）验证需求，而不是一律全拒；AI 仍可独立决定空 buybacks（`[]`）表示一件也不收。`/sk selftest` 新增收购清单不变量检查（buyback 必须有 1..64 额度、sellable+listed、buyPrice 为正且 ≤0.85×sellPrice；未批准的条目 sellable 必须为 false）。
- 测试：`WeeklyReviewTest` 扩展到覆盖非库存商品被 AI 批准收购、盈利缓冲/丢弃、max 上限、占 max-listed 名额、空 buybacks 清空上周收购清单；`MerchantBookTest` 覆盖迁移关闭旧全员收购、applyPriceReview 写入/清空 buyback 与 buyLimit、额度/计数重置。shopkeeper 共 24 项测试全过。
- 线上 2026-12-26 03:32 真实 AI 复盘结果：AI 选择小额度试收 3 种——铁锭（max 4 / 收购 14.00 / 转售 28.50）、火把（max 8 / 0.45 / 0.95）、面包（max 6 / 2.75 / 5.80）；`chipped_anvil`（开裂铁砧）、`cracked_*` 等 773 种未批准商品 `buyback=false`、`sellable=false`、收购页不出现，`/sk selftest` 收购清单不变量 0 异常。

## 0.6.0：向阿福推销（主动开价 + 理由，AI 决定接受/还价/拒绝）

- **新入口**：`/sk` 主菜单槽 16「向阿福推销」、收购空列表与收购详情的「向阿福推销」按钮，或 `/sk pitch` 命令。流程全部可点击：从背包选商品（只列商店目录里的普通无 NBT 物品）→ 选数量（上限 = 背包数量、单笔 256、仓库剩余、maxTicket/原价）→ 选开价方式：按上限开价 / 按本周收购价开价（若已批准）/ 自定义价格+理由。
- **即使收购页没写也可以推销**：`buyback=false` 或本周额度用完都可以走推销；玩家选「自定义价格 + 推销理由」后，在下一条聊天栏输入 `1.50 这石头成色好，肯定好卖`（第一个数字是每件开价，后面是理由）；这句话被插件拦截取消广播，不会进入公共聊天或 @npc，只用于这次推销，120 秒内有效。
- **AI 独立决定**：`PitchEvaluator` 生成中文提示词，阿福按“自负盈亏”判断（当前库存、本周 soldQty/boughtQty、全服成交次数、新闻产出、转售价、店主现金、物品值不值）给出 `accept` / `counter` / `reject` + 简短回复 + reason。接受/还价后会生成一张 `pitch=true` 的 sell 报价单，带可点击的 `[打开报价单并确认出售]` → 报价单详情显示开价、推销理由、商定单价、货款/税/到手与「确认卖给店主」按钮；只有确认且 `sellPitch` 全部真实校验通过才扣物付款。
- **服务器硬上限，防止被玩家说动亏本**：玩家可以开任何价（当作谈判起点），但 AI 最终能接受/还价的收购单价上限 = `maxAccept = bargain.floorFor(当前转售价)`（默认转售价的 85%，即保留约 15% 毛利）；`PitchEvaluator.parse` 若模型对超上限开价回复 accept，会强制降级为 counter 并按 maxAccept 出价、替换为准确报出上限的文案；counter 价被夹到 ≤ maxAccept；`MerchantService.sellPitch` 成交前再次强制校验单价 ≤ maxAccept。
- **真实结算与再上架**：推销成功走 `sellPitch`（与 `sell` 相同的现金/背包/仓库/转账/回滚校验，但跳过本周 buyback 与收购额度检查），仍 `recordBuy` 累加成交量；成功后 `markListedForPitch` 把该商品 listed=true，玩家收到钱（扣 3% 税，从货款扣），收来的货进入真实库存并能在购买页按当前转售价卖回给其他玩家，不会砸在手里；如果仓库满/店主现金不够/背包无物/价格超限会在生成报价或确认时明确拒绝。
- **限流与次数**：推销和普通 /sk 对话共享 3 秒冷却、每人每日 80 次、全服每分钟 20 次、同时最多 8 个在途；每次推销成功后 `OfferBook.dailyOffers` 也消耗该商品当日议价次数（默认 4 次），防刷。
- 新测试 `PitchEvaluatorTest` 19 项：accept@ask、超 max 时降级 counter、counter 夹价、counter≥ask→accept、reject、无效 JSON/缺价、默认文案、buildPrompt 含自负盈亏/maxAccept/不可信数据/商品动态数据。shopkeeper 总测试 24→43 项，全部通过。

## 聊天与记忆

- 每个顾客的对话历史按 UUID 保存，最多 `conversation-turns` 轮；长期记忆 `facts` 最多 `per-user-fact-limit` 条，由模型按固定 JSON 输出，过滤/限长后写入 `memory.json`。玩家改名不影响 UUID 档案。
- **记忆互通**（用户 2026-12-17 要求）：默认 `share-user-memories: true`。所有顾客的长期 `facts` 汇总成共享记忆块送给每位顾客的模型上下文，因此店主能记住每个用户的偏好并沿用（这是店主的记忆互通，不是公开聊天原文，也不直接公开别人的余额/密钥）。`shared-user-memory-limit` 控制上限；不希望交叉可改为 `false`。
- `sharedFacts` 是模型提炼的店铺公共记忆（所有玩家共享），与个人 `facts` 分开存放。**不会把任何人的聊天原文复制到别人上下文**。
- 店主会记住最近在本店/系统商店的成交（按 UUID），下次对话可回顾；成交记录与个人长期记忆都在 `memory.json`。
- 公开 @npc 与私聊 `/sk` 共用同一个店主的人设、店铺规则、个人记忆和互通记忆。公开 @npc 回复广播给全服（`chat.broadcast: true`）；私聊与 @店主回复只发给本人。公开聊天接话只发一句纯文本，不走 JSON 报价单。
- 管理命令（OP / `plugmc.shopkeeper.admin`）：`/sk status`、`/sk clear`、`/sk chat <内容>`、`/sk welcome <玩家>`、`/sk banter <内容>`、`/sk reload`、`/sk memory <玩家|UUID>`、`/sk forget <玩家|UUID>`、`/sk selftest`。
- 频率限制：每人 3 秒冷却、每人每日最多 80 次模型请求、全服每分钟 20 次模型请求（`limits.*`），超过会提示稍后再来；网络请求不会在服务器主线程执行。`banter` 仍沿用旧 llm-chat 的概率/45 秒冷却/300 秒最多 3 次/单人并发限制。
- 网络/API 失败时只发简短中文提示并记录不含密钥的错误摘要；不会泄露提示词、API 响应正文或密钥。

## 构建与测试

```powershell
.\gradlew :plugins:economy:test :plugins:economy:build :plugins:llm-chat:test :plugins:llm-chat:build :plugins:shopkeeper:test :plugins:shopkeeper:build
```

- `plugins/economy` 1.0.0（原 0.9.0 的 `ShopCatalogService` 保持）：新增 `MerchantAccountService`（非玩家店主账户开户/查余额/玩家付款/店主付款/退款，全走同一账本 `commitEntries`，账户键禁止 `player:`/`system:`/`escrow:`）。**必须与 shopkeeper 同时更新 economy jar。**
- `plugins/shopkeeper` 0.3.0：在 0.2.0 合并旧 llm-chat 聊天工作之上增加真实店主钱包/库存、GUI 直购与直收、议价买入与回收；`plugins/llm-chat` 0.1.3 保持 WorkBuddy SSE + 共享 Key + 阿福人设兼容回退。
- 0.4.0 新增：`WeeklyReviewTest` 2 项，`MerchantBookTest` 增设 listed/零库存自动下架断言，shopkeeper 共 14 项；总共 **104 tests**，0 failures / 0 errors（JUnit 5，另 include economy/news/llm-chat 旧测试）。
- 测试：economy 71（新增 MerchantAccountServiceTest 5 项）+ shopkeeper 14 + llm-chat 6 + news 13 = **104 tests**，0 failures / 0 errors（JUnit 5）。本地隔离 Paper 26.3 启动冒烟：economy 1.0.0 + shopkeeper 0.3.0 延迟一 tick 绑定成功；店主开户 $800.00，首次配给 352 件，重启后余额/库存不变（不重复发放）；`/sk status`、`/sk selftest` 通过。
- 2026-12-17 23:02 测试服已上线：shopkeeper 0.2.0 + llm-chat 0.1.3 + economy 0.9.0；日志确认旧 llm-chat 被自动停用，`/sk selftest` 通过、无 ERROR/Exception。新版 `llm-chat-config.json` 部署后为 WorkBuddy 直连、stream true、apiKey 空、共享 `shopkeeper/secrets.env`。
- 部署清单（面板文件管理器，SFTP 持续认证失败已放弃）：上传 `economy-1.0.0.jar`（替换线上 economy 0.9.0）、`shopkeeper-0.3.0.jar`（替换线上 shopkeeper 0.2.0）；更新 `plugins/shopkeeper/config.yml` 为 0.3.0 新默认（含 `shop:` 段；旧 config 没有 `shop:` 时会用默认值，但建议覆盖以显式配置 `opening-coins: 800.00` 与首配 `starter-stock`）；`secrets.env` 沿用已上传的 59 位 WorkBuddy key，不改。`llm-chat-0.1.3.jar` 与 config 保持不动。上传后重启（先确认 0 在线）。
- 重启验收：日志出现 `Enabling economy v1.0.0`、`Enabling shopkeeper v0.3.0`、`店主开户: account=shopkeeper:afu 账面余额=$800.00`、`店主首次配给库存 352 件`、`已停用旧 llm-chat`、`Done (...)`；无 ERROR/Exception；控制台 `/sk selftest` 通过、`/sk status` 显示 `店主账户: shopkeeper:afu | 现金 $800.00 | 库存 7种/352件`；`eco doctor` 账本合计 0。再次重启应收敛为不出现开户/首配日志、余额和库存仍不变。

## 文件速查

- `ShopkeeperPlugin`: 入口、限流、异步 LLM 回调、确认按钮、命令、经济事件、合并后的聊天/欢迎/公开接话。
- `LlmClient`: 支持 WorkBuddy SSE 与普通 JSON。
- `Brain`: 严格解析 JSON、报价钳制、memory/sharedFacts 防护。
- `PromptBuilder`: 人设、价目、规则、记忆拼装；`BanterText` 纯文本接话清理。
- `MemoryStore` / `OfferBook`: 原子 JSON 持久化、UUID 记忆、防重复确认。
- `Store` / `Secrets`: 配置/密钥加载，只读环境变量或数据目录 secrets.env，不打印密钥。
- 测试：`LlmClientTest`、`BargainRulesTest`。
