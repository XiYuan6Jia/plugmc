# Dimension Dash 跑酷入口

主服公告 → 六条跑酷赛道开放试跑 → 前往跑酷大厅 → 聊天栏确认。也可用 /dash 或直连 q1.minekuai.com:20105。接受资源包后走进传送门，各赛道独立记录个人最好成绩和榜单。右键第九格下界之星或输入 /back 返回主服。赛道内原来的回大厅道具已移到第五格。控制台用 dash 查看就绪状态。

## 安装与隔离

[Quillmark 原作](https://www.planetminecraft.com/project/dimension-dash/)。当前试跑使用 [公开镜像](https://mcmodshub.com/mod/54916) 的 1.20.2 地形，原压缩包 SHA-256 为 f3a4f22b640b5a886fe78af8e11d9402a3568c2e18a35cd17ebb72c38a97f78d。配套使用作者的 [26.3 数据包](https://github.com/QuillmarkMC/parkour/tree/af78707ff) 和 [26.3 资源包](https://github.com/QuillmarkMC/parkour_rp/tree/bd6e22191)，打包时 pack.mcmeta 与 LICENSE 均在 zip 根目录。仓库不分发第三方地图或资源。

数据包修改所有玩家、配方和进度。单独运行 Paper，禁止放进主服 world。主服插件使用当前 Java、共享 Paper 依赖缓存，子进程堆上限 1800 MiB，处理器数设为 2。预留内存，检查宿主实际占用。子服停止后入口关闭，检查 dimension-dash/logs/latest.log。主服正常关闭时发送 stop 等待保存。

首次安装在服务端根目录新建 dimension-dash/，已有目录请先备份，勿覆盖。包含以下文件。

- paper.path 中只写根目录的 Paper jar 文件名，另放已同意的 eula.txt。
- world/ 保留原地图 level.dat、region、entities 和 data 下的 chunks、scoreboard、command_storage_park、raids 存档，舍弃旧随机序列缓存。world/datapacks/parkour.zip 使用上述数据包。首次启动自动迁移，等待日志 Done。
- pack.zip 为资源包。server.properties 设置 online-mode=true、accepts-transfers=true、white-list=false、gamemode=adventure、force-gamemode=true、allow-flight=true、spawn-protection=0、enable-command-block=false、server-port=20105、require-resource-pack=true。resource-pack 指向 http://q1.minekuai.com:20103/dash.zip，resource-pack-sha1 取实际 ZIP 校验值。lowhp 0.1.3 起，两个资源包共享 HTTP 端口。未启用 lowhp 时由入口插件直接托管该 URL。变更域名时同步更新地址与公告。
- 部署插件后，检查两个端口、资源包哈希和主服 dash 输出，再按公告说明合并 [公告片段](../bulletin/dimension-dash.yml)。未配置 paper.path 时不启动子服。
- 维护前同时检查子服在线人数，停服后完整备份 dimension-dash/world，保留其中的计分板、命令存储和玩家数据。回退时撤下公告入口、停主服并移走入口插件，保留独立目录。

## 返回主服

主服 server.properties 需开启 accepts-transfers=true 并保留 online-mode=true。返回地址使用资源包所在域名和主服监听端口，要求两服共用对外域名，主服公网端口与监听端口相同。主服通过 --add-plugin 将同一个 jar 交给子服，只有子服注册 /back。无需在子服另装插件。

启动时根据 parkour.zip 生成 plugmc-dash-return 数据包，覆盖大厅和赛道的快捷栏发放函数，保留原包及其授权文件。地图升级后核对两处原始槽位、数据包加载顺序和赛道道具。卸载前停服，移走生成的 plugmc-dash-return 目录。

## 螺旋高塔 3

从主服公告或 /spiral 打开入口。子服使用聊天按钮或 /back 回主服，不改高塔快捷栏。原六条赛道仍在 /dash。高塔单独运行，保留相同的资源上限。停服前先检查两台子服的在线人数，停服后分别备份整个世界。

同学间非商业游玩，遵守 [Hielke 使用条款](https://hielkemaps.com/terms-of-service)。从[作者页面](https://hielkemaps.com/maps/parkour-spiral-3)获取 Java 26.3 v1.4.7，ZIP 的 SHA-256 为 bd6d41d79f657ed7ee043a9540ce4781ab12c50828e22f449fa6e4fc18d6902b。地图不入库。

- 在主服根目录 parkour-spiral/ 内放置 paper.path、eula.txt 和独立的 server.properties。world/ 内为原图，首次安装不复制 session.lock 和 uid.dat。禁止覆盖已有世界。
- Paper 无 Axiom 编辑器。首次导入前备份 world/data/minecraft/game_rules.dat 并在 data 中只移除 axiom 命名空间的四个编辑器配置项。保留原版规则。首次启动 Paper 会自动迁移世界。
- 使用与主服同一公网主机。高塔 server-port=20102、online-mode=true、accepts-transfers=true、white-list=false、allow-flight=true、spawn-protection=0、gamemode=adventure、enable-command-block=true。游戏端口走 TCP，语音继续用 UDP 20102。Dimension Dash 资源包需先移到 20103，保留原文件及哈希。
- 一起部署 lowhp 和 dimension-dash，确认三服已就绪、两个资源包可达，按公告维护说明增量合并 [高塔公告](../bulletin/parkour-spiral.yml)。回退时停服后移走高塔目录的 paper.path 即可关闭启动，保留存档。
