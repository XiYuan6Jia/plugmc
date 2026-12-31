# 活动与典礼管理

从管理员菜单进入「活动与典礼管理」。初次启用生成筹备中的 `honors_2026`。玩家从活动公告、跨年菜单或 `/ceremony guest` 加入。详见 [现场手册](年度荣誉盛典现场操作手册.md) 和 [逐章稿件](主持稿.md)。

- 依赖 hub、newyear、arcade、economy、news。管理员权限为 `ceremony.admin`，默认 OP。控制台 `ceremony check` 查看进度，`ceremony stats` 只读检查六类数据覆盖，不输出个人名次。
- 新活动从 `config.yml` 的 steps 和 prizes 模板创建。模板每一行按中文分号分隔，不要在段落里再写中文分号。已创建的场次用游戏内编辑保存，重启不会套用新模板覆盖。正式场、常驻队伍和验收记录写入 `registry.json`，临时文件落盘后原子替换。保留整个数据目录与玩家存档的同时点备份。模板按首届年会撰写，新场次需校订文案、年份和时间。
- 发奖先登记待领记录，再把物品、永久称号和回执写入同一玩家存档，最后确认发放。收据已存在的重试只对账。不得分开恢复公告、典礼与玩家角色的历史快照来重发奖励。
- 对局和云工坊角色不得参与直接传送或领取。典礼不会停止小游戏，不会调用正式跨年演出。舞台仅适用于有岁华城标记的 hub，Z 正方向为观众区，非空异种方块会阻止安装。
- 音乐使用 newyear 附加包。可用对应名称的 Ogg Vorbis 文件放入 `plugins/newyear/music/` 覆盖。原计划时长为 honors_intro 16 秒、honors_gold 12 秒、honors_quiet 12 秒、honors_play 13 秒、honors_wait 19 秒，honors_clap、honors_cheer、honors_drum 各 4 秒。更换时若长度不同，需同步 SoundDesk 的 LENGTH 并重新构建。背景音乐与音效都受个人静音限制。
- 执行 `./gradlew :plugins:ceremony:build build`，联测后部署四个模块。确认新年自检通过再由控制台执行 `bulletin release ceremony` 发布专题和日程，重复调用不新增条目。
