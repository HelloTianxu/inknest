# 附录A：模块与设备路径映射

> 本表汇总仓库各功能模块的许可证、源码位置与 Kindle 设备端安装落点；具体协议与使用方式请参阅对应专题文档。

## 1. 前台 Booklet 与共享 UI 模块

| 模块 / `appId` | 许可证 | 源码位置 | 设备安装路径 | 关联文档 |
|---|---|---|---|---|
| **共享组件库 `com.slisea.inkui`** | MIT | [sdk/src/com/slisea/inkui/](../sdk/src/com/slisea/inkui/) | 随各消费者 Booklet 打包 | [25-InkUI规范](25-InkUI墨水屏界面规范.md) |
| **墨巢 AI `com.slisea.inknestai`** | AGPL-3.0 | 子模块 [inknest-ai/](https://github.com/HelloTianxu/inknest-ai) | `/opt/amazon/ebook/booklet/inknest-ai.jar` | [InkNest AI 文档](https://github.com/HelloTianxu/inknest-ai) |
| 主页 `com.slisea.home` | MIT | [sdk/src/com/slisea/home/](../sdk/src/com/slisea/home/) | `/opt/amazon/ebook/booklet/slisea-home.jar` | [06](06-UI框架与booklet开发.md) · [08](08-chrome与导航控制.md) |
| 应用中心 `com.slisea.apps` | MIT | [sdk/src/com/slisea/apps/](../sdk/src/com/slisea/apps/) | `/opt/amazon/ebook/booklet/slisea-apps.jar` | [18](18-应用页与程序安装.md) |
| SSH 配置 `com.slisea.sshconfig` | MIT | [sdk/src/com/slisea/sshconfig/](../sdk/src/com/slisea/sshconfig/) | `/opt/amazon/ebook/booklet/sshconfig.jar` | [04](04-SSH与远程访问.md) |
| 锁屏配置 `com.slisea.lockscreen` | MIT | [sdk/src/com/slisea/lockscreen/](../sdk/src/com/slisea/lockscreen/) | `/opt/amazon/ebook/booklet/slisea-lockscreen.jar` | [19](19-锁屏配置与照片推送.md) |
| 我的书架 `com.slisea.reader` | MIT | [sdk/src/com/slisea/reader/](../sdk/src/com/slisea/reader/) | `/opt/amazon/ebook/booklet/slisea-reader.jar` | [20](20-小说书架与推送.md) |
| 中国象棋 `com.slisea.chess` | MIT | [sdk/src/com/slisea/chess/](../sdk/src/com/slisea/chess/) | `/opt/amazon/ebook/booklet/slisea-chess.jar` | [21](21-墨巢象棋.md) |
| AI 单词学习器 `com.slisea.words` | MIT（词库 CC BY-SA 4.0） | [sdk/src/com/slisea/words/](../sdk/src/com/slisea/words/) | `/opt/amazon/ebook/booklet/slisea-words.jar` | [22](22-AI单词学习器.md) |
| 早期聊天原型 `com.slisea.chat` | MIT（归档参考） | [sdk/src/com/slisea/chat/](../sdk/src/com/slisea/chat/) | `/opt/amazon/ebook/booklet/slisea-chat.jar` | [23](23-AI聊天.md) · [24](24-Agent核心审查.md) |

设备应用中心发现配置位于 [device/mnt/us/apps/](../device/mnt/us/apps/)；`appreg.db` 增量注册补丁位于 [device/appreg/](../device/appreg/)（墨巢 AI 自身补丁与入口位于 `inknest-ai/device/`）。

## 2. 构建、预览、测试与运维脚本

| 脚本入口 | 功能说明 |
|---|---|
| `sdk/build-{inkui,home,lockscreen,reader,chess,words,chat}.sh` | 各 InkNest 模块离线编译与打包脚本 |
| `tests/test_*.sh` | InkNest 各模块单元与界面几何回归测试 |
| [sdk/deploy.sh](../sdk/deploy.sh) | `home` / `apps` / `sshconfig` 构建、原子推送与框架热重载 |
| [sdk/shot.sh](../sdk/shot.sh) | 从设备 `/dev/fb0` 读取原始帧缓冲并解码为 `1072 × 1448` PNG |
| [scripts/backup.sh](../scripts/backup.sh) · [push.sh](../scripts/push.sh) · [restore.sh](../scripts/restore.sh) | SSH 封装推送与设备备份恢复工具（公共函数位于 [scripts/lib.sh](../scripts/lib.sh)） |
| [scripts/export_public.py](../scripts/export_public.py) | 按白名单与脱敏规则导出公开源码树 |
| `inknest-ai/{build.py,test.py,scripts/deploy.sh}` | 墨巢 AI 子模块的确定性构建、`-Xmx32m` 测试与一键部署工具 |

## 3. 系统守护与应急恢复层

- **稳定守护层**：[device/var/local/kindle-diy/](../device/var/local/kindle-diy/)（`boot.sh`、`lib.sh`、`agent.sh`）与首屏启动作业 [kindle-home.conf](../device/etc/init/kindle-home.conf)。
- **USB 应急防砖层**：[tick.sh](../device/mnt/us/tick.sh)、[tick.cmd](../device/mnt/us/tick.cmd)、[emergency.sh](../device/mnt/us/emergency.sh)，详见 [03-恢复通道与防砖](03-恢复通道与防砖.md)。
