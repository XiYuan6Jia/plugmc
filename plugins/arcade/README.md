# 小游戏中心

## 首装与回退

- Paper 26.3 build 229，Java 25。先停写或确认无人在线，保存并核对整个 level、玩家 NBT、进度、统计、服务端配置与插件目录备份。先在隔离服用已有玩家档试跑。
- 从官方稳定版安装 [Multiverse-Core 5.9.0](https://github.com/Multiverse/Multiverse-Core/releases/tag/5.9.0) 和 [Multiverse-Inventories 5.3.7](https://github.com/Multiverse/Multiverse-Inventories/releases/tag/5.3.7)。首次启动前把 setup 下两个目录放入服务端 plugins/。已存在配置时先比较，禁止覆盖已有分组。两个插件一起升级时重验分享事件和配置版本。
- Core 提供多世界基础服务和分组依赖。关闭自动导入、出生点覆盖、模式及飞行强制等选项。主世界、下界、末地由 Paper 管理，主城由 hub 管理，巨构由数据包及 megastructures 管理。历史目录不主动导入。用管理员菜单的「世界与维度管理」查看 Bukkit 实际加载世界，Core 的列表只含主动托管世界。
- [MVI 分组](https://mvplugins.org/inventories/how-to/advanced-group-config/) 按 Bukkit 世界名匹配。default 保持生存共享，arcade_* 单列。禁用按模式切换和进服覆盖。云工作区沿用 cloudmachine 角色存档。在云工作区或游戏边界取消 MVI 的配置档交换，防止多个插件各恢复一次。不要手动切分生存组或为副本打开 Core 自动加载。
- /arcade check 检查配置和事件挂接。仅允许管理已登记的 arcade_pillars 空壳，检查目录和随机登记标记，拒绝未知同名世界。永不删除存档。后台命令不要绕过房间直接传送、重载、导入或删除世界。
- 回退前先撤离全部玩家，确认没有待恢复会话并保存，停服后移走 arcade、Multiverse-Inventories、Multiverse-Core 三个 jar，保留数据和备份。正常生存数据一直留在 Paper 玩家档中。遇到不一致先停写、核对档案和记录，不要把旧备份直接覆盖到现服。

## 隔离回归

用合成账号在无第三方世界插件时保存 17 颗钻石、22 级，旧版工坊另存 9 颗绿宝石。另一个账号持有 11 铁锭。首装后跨五个世界依次通过 probe 的状态输出和只读原版命令检查数量、等级。连续点两次加载与卸载，每次用 arcade check 留下记录。继续旧设计、退出、重进、踢出重连，另一账号旁观专利档案并返回。用 python scripts/check_arcade_migration.py 本地日志 --cloud 核对结果。测试只在隔离服执行。

分组说明详见 [工坊角色迁移](../cloudmachine/README.md)。云机器 0.1.1 与 arcade 使用同一套分组事件和物品序列化代码。回退 Multiverse 时同时回退云机器版本，先确认所有玩家回到主服。

## 玩家与管理

- 服务器菜单 → 小游戏中心。也可以右键主城大厅 (5, 65, 8)、东市游艺楼 (77, 65, -3) 的灯牌，或使用 /arcade。金币游艺保持原先的规则与经济。
- 创建房间 → 选游戏 → 公开、私人或仅限邀请。公开房直接加入，私人房由房主同意，仅邀请房不在场外列表。邀请有效 90 秒。房主能点成员进行移除或移交，改参数后大家重新准备。全员准备后房主点开始。等待时可照常活动，开局前收起光标物品并下车。首版共享一个运行席位，可同时有多个等待室。
- 菜单或 /arcade leave 离开，/arcade hub 先恢复再回城。倒计时退出会取消整局，开局后退出按淘汰处理。完整结算只记战绩。/arcade games、list、room、stats 兼容菜单各页。
- 管理员菜单 → 小游戏管理（/arcade admin），可以停开新局、检查成员和恢复记录、停掉单局或通知后全员回城。/arcade stop 仅停止运行中的房间，/arcade check 输出当前状态。管理员菜单 → 小游戏中心建设验收，独立保存 38 项。更换地图前先关闭接待、结束对局、检查待恢复为零。
- 只有经过审核并调用 ArcadeService.register 的适配器能开局。房间名单和参数只读，适配器的 prepare、spawn、tick、out、close 只接触发放的实例及参与者。准备失败时必须在适配器内部回滚未交接的资源。GameResultEvent 提供唯一房间号、游戏、名次与时长，按房间号做幂等处理，插件本身不发奖。其他系统可查询 ArcadeService.playing 或 isInstance，独立插件也可读取玩家 arcade:session 标记。
- sessions/<房间>/<UUID>.json 保存入场前的不可变快照，同目录日志记录保存、入场、恢复与异常。玩家档同时保存带校验值的凭据。标记仍在时按槽替换，完整恢复后清标记并同步保存。只有磁盘 pending 而玩家档已无标记时不重复发货。校验异常保留原件、隔离玩家并阻止新局。核对玩家档与原始备份后再让其登录。严禁把旧快照手工发放到已恢复背包。
- 离线回归可用 scripts/check_arcade_rounds.py 日志路径 局数 参赛人数，校验合成客户端的赛前赛后快照、场外样本、名次和卸载结果。
