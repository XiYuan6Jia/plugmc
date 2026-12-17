# llm-chat

聊天栏常驻 NPC：玩家在聊天栏以 `@npc` 开头发言，插件异步请求 OpenAI 兼容接口，
把模型回复广播回聊天栏。玩家进服时发送欢迎语，并对公开聊天按概率触发吐槽。

> 这是 Fabric 时代 [hotplugins/llm-chat](../../hotplugins/llm-chat/README.md) 的 Paper 移植版，
> 配置字段完全兼容，可直接复制旧的 `plugmc-hot/llm-chat.json`。

## 与原版的差异

| 能力 | Fabric 原版 | Paper 版 |
| --- | --- | --- |
| 玩家聊天 | `ServerMessageEvents.CHAT_MESSAGE` | `io.papermc.paper.event.player.AsyncChatEvent` |
| 进服欢迎 | tick 轮询在线玩家 | `PlayerJoinEvent` |
| 系统消息吐槽 | `ServerMessageEvents.GAME_MESSAGE`（成就、公告、`/say`） | 仅 `BroadcastMessageEvent`（插件广播与部分 `/say`）；Paper 没有成就/公告事件 |
| 加载方式 | 热加载（`/plugmc reloadall`） | 普通插件，改代码需重启；改配置用 `/npc reload` |
| 配置文件 | 服务器根目录 `plugmc-hot/llm-chat.json` | 插件数据目录 `plugins/llm-chat/config.json` |

首次启动时，如果发现服务器根目录存在 `plugmc-hot/llm-chat.json` 且新配置不存在，会自动复制一份。

## 构建与运行

```powershell
.\gradlew :plugins:llm-chat:build      # 产物 plugins/llm-chat/build/libs/llm-chat-0.1.0.jar
python scripts/run_paper.py            # 本地开发服，自动装入已构建插件
python scripts/deploy_paper.py --plugin llm-chat --upload-file llm-chat=.local/llm-chat/config.json
```

配置放在服务器端 `plugins/llm-chat/config.json`；参考 [config.example.json](config.example.json)。
**密钥不要写入仓库**，本地放在 `.local/`（已被 gitignore）。

## 配置

| 字段 | 说明 |
| --- | --- |
| `api.baseUrl` | OpenAI 兼容接口根地址，默认 `https://copilot.tencent.com/v2`（WorkBuddy 官方网关，测试服直连） |
| `api.model` | 模型名，默认 `deepseek-v4.1-flash` |
| `api.stream` | 是否 `stream=true`；WorkBuddy 网关只支持流式响应，默认 `true`（非流式 JSON 响应也能解析） |
| `api.apiKey` | API 密钥；留空时优先读取 `plugins/shopkeeper/secrets.env` 的 `SHOPKEEPER_API_KEY`（与 AI 店主共用同一把 WorkBuddy Key），其次环境变量 `SHOPKEEPER_API_KEY` / `WORKBUDDY_API_KEY`，旧 `SILICONFLOW_API_KEY` / `PLUGMC_LLM_API_KEY` 仍兼容 |
| `api.temperature` / `api.maxTokens` / `api.timeoutSeconds` | 生成参数与超时 |
| `api.enableThinking` | Qwen 系模型是否开启思考（默认 `false`，关闭后响应明显更快） |
| `api.systemPrompt` | 系统提示词（NPC 人设） |
| `npc.name` | NPC 名称（仅展示用） |
| `npc.triggerPrefix` | 聊天触发前缀，默认 `@npc`，大小写不敏感 |
| `npc.replyPrefix` | 回复前缀，默认 `[阿福] `（原小页人格已并入店主阿福） |
| `npc.historyTurns` | 保留的历史对话轮数（0 表示不带上下文） |
| `npc.sharedHistory` | `true`（默认）全服共用一段记忆，任何玩家都能接着上文聊；`false` 每个玩家独立记忆 |
| `npc.broadcast` | `true` 广播回复；`false` 只回给提问者 |
| `welcome.enabled` | 是否在玩家进服时发送欢迎语 |
| `welcome.message` | 欢迎语模板，支持 `{player}`、`{online}` 占位符 |
| `welcome.broadcast` | 默认 `false`：欢迎语只发给进服玩家（仅本人可见）；`true` 才全服广播 |
| `banter.enabled` | 是否对公开聊天按概率触发 NPC 吐槽 |
| `banter.systemChat` | 是否把 `BroadcastMessageEvent`（插件广播/部分 `/say`）也纳入吐槽 |
| `banter.ignoreJoinLeave` | 跳过进服/退服消息，避免与欢迎重复（默认 `true`） |
| `banter.chance` | 每条公开消息触发吐槽的概率（0~1，默认 0.12） |
| `banter.cooldownSeconds` | 两次吐槽之间的全局冷却秒数（默认 45） |
| `banter.maxPerWindow` / `banter.windowSeconds` | 时间窗内最多吐槽次数，默认 300 秒内最多 3 次 |
| `banter.minLength` | 触发吐槽的最短消息长度（默认 3） |
| `banter.maxTokens` | 吐槽回复的最大 token 数（默认 80） |
| `banter.broadcast` | `true` 全服广播；`false` 只回给发言玩家 |
| `banter.systemPrompt` | 吐槽用系统提示词（人设与边界） |

## 命令

| 命令 | 权限 | 作用 |
| --- | --- | --- |
| `/npc status` | `plugmc.npc` | 查看接口、模型、密钥掩码、记忆模式与会话数 |
| `/npc clear` | `plugmc.npc` | 清空对话记忆（共享记忆模式下清空全服共享上下文） |
| `/npc chat <内容>` | `plugmc.npc` | 通过命令直接对话（便于控制台测试） |
| `/npc welcome <玩家名>` | `plugmc.npc.admin` | 手动发送欢迎语（离线名称只写入日志） |
| `/npc banter <内容>` | `plugmc.npc.admin` | 手动触发一次吐槽（跳过概率与冷却） |
| `/npc reload` | `plugmc.npc.admin` | 重新读取 `config.json` |

`/npc` 默认所有人可用，管理员子命令默认仅 OP（`plugmc.npc.admin`）。

## 行为说明

- `@npc` 触发的正常对话不会触发吐槽，NPC 自己的回复也不会递归触发。
- 随机吐槽针对公开信息：玩家公开聊天 + `BroadcastMessageEvent`；通过后还要满足全局冷却、
  时间窗上限与"同时只有一个吐槽请求"。
- 启用后公开聊天内容会发送到配置的 LLM 接口，请在服务器上向玩家说明。
- 回复通过 Adventure `Component` 逐玩家发送，不经过聊天事件，因此不会自触发。

聊天栏用法：`@npc 你好，介绍一下你自己`。

## WorkBuddy 与店主合并（2026-12-17）

旧 llm-chat 的聊天、欢迎、吐槽已并入同一个 AI 店主插件 `plugins/shopkeeper`（`/sk` 私聊 + `@npc` 公开聊天是同一个阿福）。
在线部署时 shopkeeper 默认停用旧 llm-chat 插件（`chat.disable-legacy-llm-chat: true`），避免双回复。
本插件本次只做 WorkBuddy 接入兼容，供独立使用或回退：默认 `deepseek-v4.1-flash`、支持 SSE；
`api.baseUrl` / `api.model` 若仍是旧的 SiliconFlow 值，需在 `plugins/llm-chat/config.json` 中更新（或直接使用 shopkeeper 的统一配置）。
**密钥不入库：本地 `.local/llm-chat/config.json` 不入 git；不要将 WorkBuddy Key 粘贴到示例或聊天/日志。**

构建：`./gradlew :plugins:llm-chat:build`（会运行 `LlmClientTest`）。
