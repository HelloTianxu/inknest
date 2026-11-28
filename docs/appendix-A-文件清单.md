# 附录 A：本机文件清单

> 属于《Kindle 开发文档》系列。索引见 [README](README.md)。

```
/var/local/kindle-diy/          守护稳定层
├── boot.sh                     守护主脚本
├── lib.sh                      探测函数库
├── agent.sh  → /mnt/us/launcher/agent.sh
├── dropbear                    二进制
├── hostkey                     主机密钥
├── boot.log / agent.log        日志
└── webui/page.html             widget 入口页

/mnt/us/launcher/               易变层
├── boot.sh / lib.sh / agent.sh
├── tick.sh                     自检脚本
├── launcher.sh                 FBInk DIY 界面（未启用）
└── config.conf                 配置

/mnt/us/tick.sh                 应急命令执行器（幂等、有界重试、定长日志）
/mnt/us/tick.cmd                应急命令文件（日常为空）
/mnt/us/emergency.sh            一次性开机修复脚本（执行后自删除）

/mnt/us/kindle-diy/etc/         开机修复用的 upstart 配置源
├── kppmainapp.conf             原生内容（exec KPPMainApp）
├── kindle-home.conf            framework_ready 后清历史栈并拉起主页
└── kindle-tick.conf            应急命令通道作业

/mnt/us/apps/                   自制程序安装目录（应用页扫描这里）
└── <app-id>/app.conf           NAME / DESC / EXEC

/mnt/us/diag/                   诊断输出
├── boot.log / agent.log        守护日志
├── tick.log / tick.status      tick 通道日志与状态
└── tick.last.cmd               最后一次执行的应急命令

/mnt/us/webui/                  Web 配置界面
├── handler.sh                  HTTP handler
├── snapshot.sh                 静态快照生成
└── app/                        widget 应用目录
    ├── config.xml
    └── index.html

/etc/init/
├── kindle-diy.conf             自建作业
├── kindle-home.conf            主页拉起（清历史栈 + startdefault）
├── kindle-tick.conf            应急命令通道
├── kppmainapp.conf             原生（必须保持 exec KPPMainApp）
└── appmgrd.conf                已追加覆盖逻辑（mesquite 备用方案）

sdk/                            Kindle 开发 SDK（正向开发用）
├── lib/                        591 个框架 jar（编译 classpath）
├── booklet/settings.jar        设置应用（含补丁）
├── deploy.sh                   编译+打包+部署+热重载
├── shot.sh                     抓屏渲染
├── home.jar                    主页 booklet 产物
├── apps.jar                    应用页 booklet 产物
├── sshconfig.jar               SSH 配置 booklet 产物
└── src/
    ├── com/slisea/home/{HomeBooklet,LunarCalendar}.java
    ├── com/slisea/apps/AppsBooklet.java
    ├── com/slisea/sshconfig/SshConfigBooklet.java
    └── com/amazon/kindle/settings/view/help/HelpDisplayController.java
```
