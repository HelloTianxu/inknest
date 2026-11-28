<div align="center">

![InkNest banner](docs/assets/inknest-banner.svg)

# InkNest · 墨巢

### 给闲置 Kindle 一个新家，让墨水屏长出更多应用。

**万年历 · 系统监控 · 应用工作台 · 手机照片锁屏 · 墨巢书架**

![device](https://img.shields.io/badge/device-Kindle%20Paperwhite%203-222222)
![local first](https://img.shields.io/badge/local--first-425c50)
![license](https://img.shields.io/badge/license-MIT-425c50)

[功能](#功能) · [照片锁屏](#手机照片--kindle锁屏) · [墨巢书架](#墨巢书架) · [开始使用](#开始使用) · [开发文档](docs/README.md)

</div>

## 不只是换一张壁纸

InkNest 是面向已越狱 Kindle 的开源应用工作台，将日历、系统信息、照片锁屏和本地书架带到墨水屏上。

项目基于 Kindle 原有系统构建，沿用原生阅读器、锁屏和休眠机制，无需替换系统固件。手机和电脑可以通过局域网浏览器推送照片与书籍，无需云账号。

## 功能

| 功能 | 说明 |
|---|---|
| 🗓 万年历主页 | 月历、日期、星期、农历与生肖 |
| 📊 系统状态面板 | CPU、负载、内存、电量、运行时长、存储和网络信息 |
| 🧩 应用工作台 | 统一应用入口，支持通过目录配置安装扩展应用 |
| 🖼 手机照片锁屏 | 浏览器上传、裁剪和灰度处理，将照片设为原生锁屏图 |
| 📚 墨巢书架 | 书籍推送、原生阅读、图书详情、显示名重命名，以及正文和阅读记录删除 |
| 📱 浏览器推送 | 同一 WiFi 下通过手机或电脑操作，无需安装客户端 |
| 🔐 SSH 配置 | 管理开关，查看连接地址、端口、监听状态与日志 |
| 🛟 开发与恢复工具 | 提供备份、模块构建、部署、抓屏与应急恢复工具 |

## 界面预览

| 万年历与系统监控 | 锁屏配置 |
|---|---|
| ![Calendar and monitoring](docs/home.png) | ![Lockscreen settings](docs/lockscreen.png) |

## 手机照片 → Kindle锁屏

1. Kindle 打开 **应用 → 锁屏配置 → 开启照片接收**。
2. 手机与 Kindle 连接同一 WiFi，浏览器访问设备显示的地址。
3. 输入配对码，选择照片，调整「铺满裁剪」或「完整显示」。
4. 推送后，在 Kindle 上点击 **刷新照片 → 设为锁屏**。

照片在浏览器中完成缩放和灰度处理，再直接传送到设备。接收窗口限时开放，离开应用后关闭；上传时请保持 Kindle 唤醒并连接 WiFi。

[照片锁屏使用说明](docs/19-锁屏配置与照片推送.md)

## 墨巢书架

1. Kindle 打开 **应用 → 墨巢书架 → 开启小说接收**。
2. 在同一 WiFi 下，用浏览器访问设备显示的地址并输入配对码。
3. 选择本地书籍上传，或使用有权下载的文件直链。
4. 在 Kindle 上点击 **刷新书架 → 阅读**，使用原生阅读器；退出时点击 **返回书架**。

通过每本书旁的「管理」入口，可以查看详情、修改书架显示名或删除图书。重命名不会移动正文文件；删除时默认同时清理对应阅读记录，也可选择保留。

支持的格式、上传限额、编码要求及直链下载限制见[墨巢书架使用说明](docs/20-小说书架与推送.md)。EPUB 需先转换为支持的格式；加密书籍仍受原生阅读器与授权限制。

## 开始使用

### 设备与环境

- **支持基线：Kindle Paperwhite 3（2015），固件 5.16.2.1.1**。
- 设备需已越狱，并具备 root 和 SSH 访问能力；本项目不提供自动越狱。
- 其他型号和固件尚未验证，部署前请确认兼容性。
- 开发环境使用 JDK 17，以 `--release 8` 编译。构建脚本默认使用 macOS/Homebrew 路径，其他环境需调整工具路径。

### 构建与部署

构建所需的 Kindle 框架 jar 应从自己拥有的设备准备到 `sdk/lib/`，仓库不分发亚马逊固件或框架二进制。请优先复用本地依赖。

```sh
# 组件测试
sh tests/test_lockscreen.sh
sh tests/test_reader.sh

# 构建应用（需先准备本地框架依赖）
sh sdk/build-lockscreen.sh
sh sdk/build-reader.sh

# 配置自己的设备连接参数
export KINDLE_HOST=<kindle-ip>
export KINDLE_PORT=2222
export KINDLE_KEY=$HOME/.ssh/your-kindle-key
```

项目采用源码构建、按模块部署的方式。部署前请备份设备，并阅读[设备基线](docs/01-设备与固件基线.md)、[恢复指南](docs/03-恢复通道与防砖.md)和[booklet 开发指南](docs/06-UI框架与booklet开发.md)。不要在未确认兼容性的设备上直接执行全量恢复脚本。

## 开发扩展应用

在设备的应用目录中添加配置，即可创建入口：

```text
/mnt/us/apps/my-app/
├── app.conf
└── run.sh
```

```ini
NAME=我的墨水屏应用
DESC=一句话说明它能做什么
EXEC=sh /mnt/us/apps/my-app/run.sh
```

应用页再次进入时会扫描目录。`EXEC` 是本地命令，不是沙箱，请只安装可信代码。图形应用可基于 Java booklet 和现有框架接口开发。

[应用安装格式](docs/18-应用页与程序安装.md) · [UI 开发](docs/06-UI框架与booklet开发.md) · [导航与 chrome](docs/08-chrome与导航控制.md)

## 项目结构

```text
sdk/src/com/slisea/    Java 应用源码
sdk/resources/        浏览器页面等资源
sdk/                  构建、部署与抓屏工具
device/               设备脚本、应用入口和注册补丁
scripts/              备份、恢复与发布工具
tests/                组件测试
docs/                 使用说明与开发文档
legacy/               旧版实现归档
```

## 路线图与贡献

- [ ] 服务器监控与更多信息面板
- [ ] 天气、待办和阅读摘录
- [ ] 照片预览与相册管理
- [ ] 应用安装、升级与统一设置
- [ ] 跨平台构建和模块化安装工具
- [ ] 更多设备适配与性能优化

欢迎提交 Issue、分享使用场景或贡献代码。开发前请阅读[开发文档](docs/README.md)与[设计原则](docs/17-设计原则.md)。

## 安全与许可

- 系统修改与部署存在风险，请保留备份及可用的恢复通道。
- 照片和书籍传输使用明文 HTTP，仅适用于可信局域网。不要将上传或 SSH 端口暴露到公网。
- 「删除正文及阅读记录」不等于闪存安全擦除，也不清除系统索引、备份或云端副本。
- 请勿提交密钥、设备数据库或私人内容。发布范围与第三方材料说明见 [PUBLICATION.md](PUBLICATION.md)。

InkNest 原创代码与文档采用 [MIT License](LICENSE)。Amazon、Kindle 及其他商标属于各自权利人；本项目与 Amazon 无隶属关系或官方背书。第三方组件遵循各自许可证。
