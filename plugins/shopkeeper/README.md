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

- `plugins/economy` 0.9.0：新增 `ShopCatalogService`（只读目录、`bargainBuy` 受控议价购买、`taxFor`），普通 `ShopService.buy` 行为保持，议价单账本 `SHOP_BARGAIN`。**必须与 shopkeeper 同时更新 economy jar。**
- `plugins/shopkeeper` 0.2.0：合并旧 llm-chat 聊天工作到同一阿福店主；`plugins/llm-chat` 0.1.3：WorkBuddy SSE + 共享 Key + 阿福人设兼容回退。
- 测试：economy 66 + shopkeeper 7 + llm-chat 6 = 79 tests，0 failures / 0 errors（JUnit 5）。本地隔离 Paper 26.3 启动冒烟：shopkeeper 0.2.0 启动后下一 tick 成功停用旧 llm-chat 0.1.2，`/sk selftest` 通过，进程正常关闭。
- 2026-12-17 23:02 测试服已上线：shopkeeper 0.2.0 + llm-chat 0.1.3 + economy 0.9.0；日志确认旧 llm-chat 被自动停用，`/sk selftest` 通过、无 ERROR/Exception。新版 `llm-chat-config.json` 部署后为 WorkBuddy 直连、stream true、apiKey 空、共享 `shopkeeper/secrets.env`。
- 部署清单（SFTP/面板文件管理器）：上传 `economy-0.9.0.jar`（若线上仍是 0.8.0）、`shopkeeper-0.2.0.jar`（替换 `shopkeeper-0.1.0.jar`）；更新 `plugins/shopkeeper/config.yml` 为 0.2.0 新默认（含 chat/welcome/banter，当前线上 0.1.0 的 config 无自定义，直接覆盖即可）；`secrets.env` 沿用已上传的 59 位 WorkBuddy key。可选：上传 `llm-chat-0.1.3.jar`（替换 0.1.2）及 `build/llm-chat-config-workbuddy.json`（重命名为 `plugins/llm-chat/config.json`，apiKey 空、stream true）作为独立回退。上传后重启。
- 重启验收：日志出现 `Enabling shopkeeper v0.2.0`、`原聊天并入=llm-chat(@npc)`、`已停用旧 llm-chat`、`Done (...)`；无 ERROR/Exception；控制台 `/sk selftest` 通过、`/sk status` 显示模型 WorkBuddy 与 Key 已配置；`/sk help` 展示 clear/chat/welcome/banter。

## 文件速查

- `ShopkeeperPlugin`: 入口、限流、异步 LLM 回调、确认按钮、命令、经济事件、合并后的聊天/欢迎/公开接话。
- `LlmClient`: 支持 WorkBuddy SSE 与普通 JSON。
- `Brain`: 严格解析 JSON、报价钳制、memory/sharedFacts 防护。
- `PromptBuilder`: 人设、价目、规则、记忆拼装；`BanterText` 纯文本接话清理。
- `MemoryStore` / `OfferBook`: 原子 JSON 持久化、UUID 记忆、防重复确认。
- `Store` / `Secrets`: 配置/密钥加载，只读环境变量或数据目录 secrets.env，不打印密钥。
- 测试：`LlmClientTest`、`BargainRulesTest`。
