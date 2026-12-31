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
