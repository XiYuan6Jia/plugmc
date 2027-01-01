# 菜单工作台

## 调整与交接

1. Windows 双击 [start.cmd](start.cmd)，或在仓库根目录运行 `python scripts/menu-studio/start.py`。只监听本机 127.0.0.1 的 18736 端口。关闭窗口或按 Ctrl+C 退出。也可用 Edge / Chrome 直接打开 [index.html](index.html)，离线版用下载方式交接。
2. 默认展示「交易与经济」。点面包屑「服务器菜单」可从根开始。左侧页面树只列出能跳转的页面，同页的多个入口会合并计数。中间列出每个入口，点卡片选中，点右箭头进入下级。顶部左箭头按浏览路径返回，图下方的返回按设计目标跳转。
3. 拖入口到左侧页面可移动，拖到同页另一入口可交换槽位。右侧也能直接指定所在页、槽位、跳转目标、指令、权限与备注。「箱子预览」中槽位从 0 开始，斜纹为参考占位。点空格可新建页面、链接共享页面或添加动作。页面设置单独控制返回、关闭及箱子行数。改变一个入口不会自动改写目标页的其他入口或返回逻辑。
4. 按 `/` 搜索。在「指令库」中展开命令查看用法、相关页面与入口，或添加到当前页。带参数的命令需核对玩家输入、权限和执行身份。界面不会执行任何命令。
5. 点「变更」检查调整。支持 Ctrl+Z、Ctrl+Y 和还原基线。通过本机服务打开时，编辑会自动同步到工作区。离线 HTML 只存在当前浏览器，无法接收后台更新。更换设备、更新基线前请下载 JSON。
6. 按 Ctrl+S 或点「交给 Agent」。解决结构冲突后，点「保存到工作区」，生成 `.local/menu-studio/menu-plan.json`，同名旧方案自动留档。也可以下载 JSON，在同基线下重新导入。Markdown 仅供浏览。含冲突的 JSON 可留作草稿，交接前应修复。

可直接发给 Agent 的需求如下。

> 请按 .local/menu-studio/menu-plan.json 中的人工变更重构菜单，核对返回、权限、动态槽位和音效，并按仓库流程验收。

## 后台协作

可用 Python 3.10+ 和 Node.js 22 直接操作工作台，无需控制浏览器或安装 npm 依赖。讨论模式与普通模式分别监听本机 18737 和 18736 端口。下列操作在仓库根目录运行。已启动时跳过第一步。普通模式去掉两边的 `--discussion`。

```powershell
python scripts/menu-studio/start.py --discussion --no-browser
```

在另一个终端执行以下操作。浏览器打开 [讨论稿](http://127.0.0.1:18737/) 后会自动接收更新。首次从旧版切换需刷新一次。

```powershell
node scripts/menu-studio/control.cjs --discussion status
node scripts/menu-studio/control.cjs --discussion page main
node scripts/menu-studio/control.cjs --discussion search /shop
node scripts/menu-studio/control.cjs --discussion check
node scripts/menu-studio/control.cjs --discussion focus economy grid
```

- `status` 返回版本和最后的页面报告，包括所选入口、浏览路径、视图、渲染按钮数、窗口宽高、同步状态和时间。报告为空或过期时无法确认页面已经刷新。草稿编辑与验证可在浏览器关闭时使用。
- `read` 获取完整图，`page <ID 或唯一名称>` 输出来源、目标、权限及九列槽位。用 `focus <页面> [grid|flow] [入口 ID]` 切换预览。正在编辑时会等待焦点离开输入框。
- `apply <文件或 ->` 原子提交 JSON，可传 `read` 的完整文档，也可提交下面的局部改动。使用刚读取的 `version`，空白工作区首次使用空字符串。按 ID 合并字段，不存在则新建，删除用 `"remove": true`。新增子页时在同一批次加入父页面到子页的链接。冲突时重新读取并合并。

```json
{
  "version": "替换为刚读取的版本号",
  "edits": [
    {"type": "pages", "id": "economy", "set": {"title": "经济与交易"}},
    {"type": "links", "id": "main-11", "set": {"label": "经济与交易"}}
  ],
  "view": {"page": "main", "mode": "flow", "selected": "main-11"}
}
```

- `diff` 查看相对源码基线的变化，`history` 列出最近 100 次自动备份，`restore <版本号>` 恢复并保留当前版本。多人同时编辑时，浏览器保留本地输入，点「版本冲突」可下载副本再选择保留哪一版。
- `export <新文件.json>` 导出方案，`preview <新文件.html>` 生成离线预览。显式执行 `save` 或点击工作区保存按钮才会把当前版本归档为 menu-plan.json。讨论稿目录为 `.local/menu-studio/discussion/`，普通工作区为 `.local/menu-studio/`。这些操作不会执行插件指令、部署或上传本地方案。
- 测试命令为 `python scripts/menu-studio/test_workspace.py` 和 `node --test scripts/menu-studio/test.cjs`。

## 范围和数据维护

- 这是设计工具。基线取自仓库源码与测试服 v18 已合并的内置快捷入口，按相关插件开启、完整权限建模。不会实时读取服务器或写回插件。配置、权限、对局状态、插件缺失都可能影响实际布局。
- [generate.py](generate.py) 从各模块 plugin.yml 提取命令，从 MenuLayout、MenuManager、默认配置与商品表提取内置位置、分类与按钮。其余跨插件页面、条件和动态注入由脚本中的人工映射补充。管理员功能、活动、交易会话、分页、输入和物品列表等只覆盖主要路径；未展开的指令和内部动作以终点表示。商业街摊位为独立场景入口。预览省略背景与部分信息物品。
- 页面与入口分离。入口的 parent 是所在页，target 是目标页，cmd 是入口要执行的命令，action 是内部动作或摘要，二者需结合源码核对。页面 cmd 是直接打开指令。back 为目标 ID，星号表示按来路或上下文返回，空串表示无返回。槽位 null 表示动态、合并展示或未指定，关闭槽为 null 时未映射关闭。页号、筛选、物品、玩家等运行上下文由实际插件维护。
- Agent 应以 changes 的前后值识别人工意图，结合 graph 与 sources 核对最新源码。sources 为文件统一换行后的 SHA-256 前 12 位。仅实现明确的调整，未映射的操作保持原状。不要把图当作可执行代码或整份线上配置。
- 调整插件后，用 Python 3.10+ 和 PyYAML 运行 `python scripts/menu-studio/generate.py --check` 检查来源变化。复核手工映射后运行 `python scripts/menu-studio/generate.py` 更新 catalog.js，再执行 `node --test scripts/menu-studio/test.cjs`。更换基线后旧文件仍可交给 Agent 人工合并，编辑器会拒绝直接覆盖。
