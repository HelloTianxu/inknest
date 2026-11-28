# 附录A：当前模块与文件映射

> 这是索引，不是另一套安装手册。实现以链接源码为准；参数/验收分别归对应专题。
> 本地自有固件jar、密钥、备份与构建产物不等于公开项目包含这些材料。

## 前台应用

| 模块 / id | 源码 | 设备jar | 权威专题 |
|---|---|---|---|
| 主页 `com.slisea.home` | [HomeBooklet](../sdk/src/com/slisea/home/HomeBooklet.java)、[LunarCalendar](../sdk/src/com/slisea/home/LunarCalendar.java) | `/opt/amazon/ebook/booklet/slisea-home.jar` | [UI开发](06-UI框架与booklet开发.md)、[导航](08-chrome与导航控制.md) |
| 应用页 `com.slisea.apps` | [AppsBooklet](../sdk/src/com/slisea/apps/AppsBooklet.java) | `/opt/amazon/ebook/booklet/slisea-apps.jar` | [18](18-应用页与程序安装.md) |
| SSH配置 `com.slisea.sshconfig` | [SshConfigBooklet](../sdk/src/com/slisea/sshconfig/SshConfigBooklet.java) | `/opt/amazon/ebook/booklet/sshconfig.jar` | [04](04-SSH与远程访问.md) |
| 锁屏配置 `com.slisea.lockscreen` | [源码目录](../sdk/src/com/slisea/lockscreen/) | `/opt/amazon/ebook/booklet/slisea-lockscreen.jar` | [19](19-锁屏配置与照片推送.md) |
| 墨巢书架 `com.slisea.reader` | [源码目录](../sdk/src/com/slisea/reader/) | `/opt/amazon/ebook/booklet/slisea-reader.jar` | [20](20-小说书架与推送.md) |
| 墨巢象棋 `com.slisea.chess` | [源码目录](../sdk/src/com/slisea/chess/) | `/opt/amazon/ebook/booklet/slisea-chess.jar` | [21](21-墨巢象棋.md) |

设备应用入口为 [lockscreen/app.conf](../device/mnt/us/apps/lockscreen/app.conf) 与 [reader/app.conf](../device/mnt/us/apps/reader/app.conf)、[chess/app.conf](../device/mnt/us/apps/chess/app.conf)。DGX监控/系统信息/网络诊断占位入口和脚本已从当前源码移除；主页真实系统面板未删除。原生reader不是新的自制阅读排版器，格式关联仍属于 `com.lab126.booklet.reader`。

## 构建与测试入口

| 入口 | 当前范围 |
|---|---|
| [deploy.sh](../sdk/deploy.sh) | home/apps/sshconfig，构建+推送+重载；不能传reader/lockscreen |
| [build-home.sh](../sdk/build-home.sh)、[test_home.sh](../tests/test_home.sh) | 主页仅构建；内存统计与居中布局独立测试，临时目录清理 |
| [build-lockscreen.sh](../sdk/build-lockscreen.sh) | 锁屏离线构建，保留build目录和jar |
| [build-reader.sh](../sdk/build-reader.sh) | 小说离线构建，临时编译目录清理，保留reader.jar |
| [test_lockscreen.sh](../tests/test_lockscreen.sh) | 独立照片/原生锁屏文件组件测试 |
| [test_reader.sh](../tests/test_reader.sh) | 独立存储/HTTP与文件URI测试，不含原生返回动作自动测试 |
| [build-chess.sh](../sdk/build-chess.sh) | 象棋离线构建，优先使用设备AGUI签名检查 |
| [test_chess.sh](../tests/test_chess.sh)、[test_chess_ui.sh](../tests/test_chess_ui.sh) | 规则、AI、界面交互、存档；无需专有SDK |
| [shot.sh](../sdk/shot.sh) | 设备framebuffer抓屏 |

`sdk/lib/` 是本地自有设备框架依赖（当次约591 jar），数量不是兼容标准；公开仓库不再分发。历史settings补丁源码/产物不保证存在于公开导出，不应用死链接当安装输入。

## 稳定层、配置与恢复

- [boot.sh](../device/var/local/kindle-diy/boot.sh)、[lib.sh](../device/var/local/kindle-diy/lib.sh)、[agent.sh](../device/var/local/kindle-diy/agent.sh) → `/var/local/kindle-diy/`。dropbear/hostkey是设备私有材料，不公开。
- [launcher目录](../device/mnt/us/launcher/) → `/mnt/us/launcher/` 易变配置与agent副本；`apps.conf`已退役，不参与当前应用发现。
- [kindle-home.conf](../device/etc/init/kindle-home.conf) → 框架就绪后一次性首屏启动；原生kppmainapp作业保留，不用该自制作业替代。
- [tick.sh](../device/mnt/us/tick.sh)、[tick.cmd](../device/mnt/us/tick.cmd)、[emergency.sh](../device/mnt/us/emergency.sh) → USB应急通道，详见 [03](03-恢复通道与防砖.md)。emergency为一次性机制，源码存在不等于设备仍有待执行文件。
- [appreg补丁目录](../device/appreg/) → 注册源码；不是整份设备数据库。
- [backup.sh](../scripts/backup.sh)、[push.sh](../scripts/push.sh)、[restore.sh](../scripts/restore.sh) → 恢复工具；全量操作不能替代模块化部署审核。

## 用户数据与证据

- `/mnt/us/lockscreen/photos`：用户照片；`/var/local/custom_screensavers`：原生自定义锁屏配置，所有权边界见19。
- `/mnt/us/documents/InkNest`：小说正文与系统产生的附属目录，数据不入Git。
- `/mnt/us/diag`：诊断、日志、恢复资料。`reader-rollback`是本次有意保留的设备回退资料，不公开。
- [apps.png](apps.png)：两应用中文标题修复的实机截图，不含配对码或用户正文。
- `/tmp`分析副本与测试构建属于临时文件，研发完成应清理，不写进手册作为永久依赖。

## 公开导出

[export_public.py](../scripts/export_public.py) 按白名单/脱敏规则导出源码，排除凭据与固件副本。开发仓库和公开快照不是自动双向同步：文档修改后需单独审核导出，不能声称GitHub已更新。许可与历史资料边界见 [PUBLICATION](../PUBLICATION.md)。
