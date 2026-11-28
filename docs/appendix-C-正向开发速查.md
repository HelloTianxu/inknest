# 附录C：正向开发入口速查

> 只导航到权威文档和脚本，不维护第二套注册/重载命令。命令在仓库根目录执行；设备参数自行配置。

| 要做什么 | 入口与边界 |
|---|---|
| 准备本地依赖、最小booklet、注册 | [06](06-UI框架与booklet开发.md#62-正向开发路径java-booklet推荐)，复用本地JDK/自有设备jar |
| 通用jar部署与重载 | [06部署](06-UI框架与booklet开发.md#626-部署与启动)，先备份/测试/hash，重载与整机重启不同 |
| 构建/部署home、apps、sshconfig | [deploy.sh](../sdk/deploy.sh)，只支持这3模块，会重载框架，不是纯构建命令 |
| 锁屏构建/测试 | [19](19-锁屏配置与照片推送.md)、[build-lockscreen.sh](../sdk/build-lockscreen.sh)、[test_lockscreen.sh](../tests/test_lockscreen.sh) |
| 小说构建/测试 | [20](20-小说书架与推送.md#构建部署与回退)、[build-reader.sh](../sdk/build-reader.sh)、[test_reader.sh](../tests/test_reader.sh) |
| 原生阅读返程、默认应用与chrome | [08](08-chrome与导航控制.md)，不要盲改默认app或停止KPP |
| 应用入口安装与中文布局 | [18](18-应用页与程序安装.md) |
| 截图/设备状态 | [shot.sh](../sdk/shot.sh)、[16命令速查](16-常用命令速查.md) |
| 模块/路径映射 | [附录A](appendix-A-文件清单.md) |

```sh
# 离线组件回归，不接触设备
sh tests/test_reader.sh
sh tests/test_lockscreen.sh
# 小说离线打包（需要本地框架依赖）
sh sdk/build-reader.sh
```

预计超过一分钟的框架重载需先说明60–90秒并获同意；不默认整机reboot。测试目录须清理，恢复备份和最终jar按目的保留。一次通过的单元断言不能替代阅读打开、返回目标和辅助菜单的实机检查。
