# shopkeeper

测试服 AI 店主「阿福」：在 Minecraft 里和玩家私聊、还价、按玩家 UUID 持久保存记忆。

## 玩家入口

- `/sk <内容>`（别名 `/shopkeeper`、`/dianzhu`）：和店主说话。例：`/sk 你好`、`/sk 一打火把可以便宜点吗？`
- 议价：店主认可后会发一条可点击的「确认购买」报价单（带有效时间），点击或在聊天栏执行 `/sk confirm <编号>` 完成真实扣款购买；`/sk cancel <编号>` 取消。
- `/store` 仍可正常使用系统商店。成交逻辑走 economy 的交易账本、余额、每日限购、交易税和建材银行抵扣。
- 新玩家进服时仅本人看到一条入口提示（可配置关闭）。

## 测试服配置与密钥

- 数据目录：服务器 `plugins/shopkeeper/`。首次启动生成 `config.yml`；`memory.json`、`offers.json` 为持久记忆和报价单。
- 临时使用的是主管提供的 WorkBuddy 官方网关测试服直连凭据（`https://copilot.tencent.com/v2`，模型 `deepseek-v4.1-flash`）。该网关**只支持 `stream=true`**，插件已按 SSE 读取并拼接 `delta.content`。
- **密钥不入库**：只在插件数据目录的 `secrets.env`（`SHOPKEEPER_API_KEY=...`，不入 git），或服务器环境变量 `SHOPKEEPER_API_KEY`。config.yml 的 `api.api-key` 保持空。本地凭据在 `.local/shopkeeper/workbuddy.env`，由部署脚本转为 `secrets.env` 上传，不写进日志。
- 换新 Key：编辑服务器 `plugins/shopkeeper/secrets.env`，把 `SHOPKEEPER_API_KEY=` 后面替换为新 key，执行 `/sk reload`（或重启）。无需改配置、无需重新构建。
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
- 管理命令（OP / `plugmc.shopkeeper.admin`）：`/sk status`、`/sk reload`、`/sk memory <玩家|UUID>`、`/sk forget <玩家|UUID>`、`/sk selftest`。`/sk chat <内容>` 供管理员自己测试。
- 频率限制：每人 3 秒冷却、每人每日最多 80 次模型请求、全服每分钟 20 次模型请求（`limits.*`），超过会提示稍后再来；网络请求不会在服务器主线程执行。
- 网络/API 失败时只发简短中文提示并记录不含密钥的错误摘要；不会泄露提示词、API 响应正文或密钥。

## 构建与测试

```powershell
.\gradlew :plugins:economy:test :plugins:economy:build :plugins:shopkeeper:test :plugins:shopkeeper:build
```

- `plugins/economy` 升到 0.9.0：新增 `ShopCatalogService`（只读目录、`bargainBuy` 受控议价购买、`taxFor`），普通 `ShopService.buy` 行为保持，议价单账本 `SHOP_BARGAIN`。**部署 shopkeeper 必须同时更新 economy jar。**
- 测试：economy 66 tests + shopkeeper 5 tests（纯逻辑，JUnit 5），0 failures / 0 errors。
- 部署：`python scripts/deploy_paper.py --plugin economy --plugin shopkeeper --upload-file shopkeeper=<secrets.env绝对路径>`。上传 secrets.env 需要手工生成（只含 `SHOPKEEPER_API_KEY=...`，local `.local/` 不入 git）。
- 注意：远程测试服需能访问 `https://copilot.tencent.com/v2`（WorkBuddy 官方网关，直连不经过本机 3190 桥）。若测试服无法直连，需换一个公网可访问的 OpenAI 兼容网关/新 Key。

## 文件速查

- `ShopkeeperPlugin`: 入口、限流、异步 LLM 回调、确认按钮、命令、经济事件。
- `LlmClient`: 支持 WorkBuddy SSE 与普通 JSON。
- `Brain`: 严格解析 JSON、报价钳制、memory/sharedFacts 防护。
- `PromptBuilder`: 人设、价目、规则、记忆拼装。
- `MemoryStore` / `OfferBook`: 原子 JSON 持久化、UUID 记忆、防重复确认。
- `Store` / `Secrets`: 配置/密钥加载，只读环境变量或数据目录 secrets.env，不打印密钥。
- 测试：`LlmClientTest`、`BargainRulesTest`。
