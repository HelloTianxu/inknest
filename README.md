<div align="center">

![InkNest banner](docs/assets/inknest-banner.svg)

# InkNest · 墨巢

### 给闲置 Kindle 一个新家，让电子墨水屏长出原生应用生态

**墨巢 AI Agent · 万年历与系统监控 · 手机照片锁屏 · 本地书架 · 中国象棋 · AI 单词学习器 · InkUI 组件库**

[![Device](https://img.shields.io/badge/device-Kindle%20Paperwhite%203-1d2624)](docs/01-设备与固件基线.md)
[![UI SDK](https://img.shields.io/badge/UI%20SDK-InkUI%20300%20DPI-425c50)](docs/25-InkUI墨水屏界面规范.md)
[![AI Agent](https://img.shields.io/badge/Agent-InkNest%20AI%20%E5%A2%A8%E5%B7%A2%20AI-425c50)](https://github.com/HelloTianxu/inknest-ai)
[![Local First](https://img.shields.io/badge/architecture-Local--First-63786b)](#开始使用)
[![License](https://img.shields.io/badge/license-MIT-1d2624)](LICENSE)

[核心模块](#核心模块) · [墨巢 AI Agent](#墨巢-ai--墨水屏原生-ai-agent) · [界面预览](#界面预览) · [应用指南](#应用指南) · [InkUI 组件库](#inkui-墨水屏组件库) · [开始使用](#开始使用) · [技术文档](docs/README.md)

</div>

---

## 为什么是墨巢（InkNest）

电子墨水屏拥有极佳的静态阅读舒适度与超长待机体验，但原生系统封闭的功能边界往往让旧款 Kindle 沦为抽屉里的吃灰设备。

**InkNest（墨巢）** 是面向已越狱 Kindle 构建的开源原生应用工作台与研发套件。它**直接运行于 Kindle 原生固件与 Java Booklet 框架之上**，无需刷入第三方系统，完整保留原生阅读器排版、磁吸合盖锁屏与超低功耗休眠机制，同时赋予设备桌面常显日历、局域网无线传图传书、离线博弈对局、间隔记忆背词以及功能完备的 **墨水屏原生 AI Agent**。

---

## 核心模块

| 模块 | 功能亮点 |
|---|---|
| 🤖 **[墨巢 AI (InkNest AI)](https://github.com/HelloTianxu/inknest-ai)** | 独立演进的旗舰墨水屏 AI Agent：支持 OpenAI / Responses / Claude / Gemini 四大流式协议、圆角气泡与 CommonMark/GFM 分页排版、思考自动折叠、对话分支/重写/回滚、MCP 工具链、长期记忆与手机 Web 协同配网 |
| 🗓 **万年历与监控主页** | 公历/农历/干支/生肖月历视图，同屏展示 CPU、负载、可用内存、电量、运行时长、存储余量与局域网地址 |
| 🧩 **墨巢应用中心** | 统一紧凑分页启动器，通过极简目录配置（`/mnt/us/apps/<id>/app.conf`）即可扩展自定义应用 |
| 🖼 **手机照片锁屏** | 同一 WiFi 下手机浏览器选图、裁剪与 16 阶灰度优化，一键设为 Kindle 原生休眠锁屏壁纸 |
| 📚 **我的书架** | 局域网无线推送高达 `256 MiB` 书籍（TXT / MOBI / AZW3 / PDF），无缝调用原生阅读器并注入顶部「返回书架」快捷动作 |
| ♟ **中国象棋** | 专为黑白屏设计的双圈/实心高对比棋盘，支持同机双人对弈与三档离线 Alpha-Beta 搜索 AI，内置悔棋、翻转与自动续局 |
| 📖 **AI 单词学习器** | 每日定量计划、艾宾浩斯式间隔复习、A–Z 滑块生词本；整合 7,954 词离线解析词库并支持在线流式 AI 助记扩展 |
| 🎨 **InkUI 界面微内核** | 全项目共享的 300 DPI 物理像素确定性 UI 组件库（`com.slisea.inkui`），彻底解决精简版 Swing 排版失真与软键盘遮挡难题 |
| 🛟 **防砖守护与研发工具** | 提供只读分区安全挂载、原子部署、`/dev/fb0` 原始帧抓屏解码及多通道应急恢复工具链 |

---

## 墨巢 AI · 墨水屏原生 AI Agent

> **独立仓库**：**[github.com/HelloTianxu/inknest-ai](https://github.com/HelloTianxu/inknest-ai)**（同时作为子模块集成于本仓库 `inknest-ai/` 目录）

针对电子墨水屏刷新率与嵌入式 `45 MiB` 内存边界深度定制，**墨巢 AI（InkNest AI）** 让 Kindle 成为一台安静、专注、无通知干扰的随身 AI 思考终端：

- **流式推理与书刊级分页**：支持四大主流大模型原生 SSE 流式输出；推理阶段自动展开思考卡片，正文输出时自动折叠为摘要条；支持标题、列表、代码块与自适应多列表格的定高无滚动条翻页阅读。
- **灵活的多轮对话演进**：每轮消息均内嵌柔和圆角操作胶囊，支持**提问重写重发**、**多分支重新生成**（`‹` / `›` 自由切换不同回复）、**历史轮次精准回滚**与单轮撤回。
- **上半屏无遮挡输入与手机配网**：提问与重写编辑器严格驻留于屏幕上半区（`y ≤ 520 px`），原生中文软键盘弹出时零遮挡；复杂的 API Key、系统提示词、角色卡与 MCP 服务配置均可通过局域网手机网页一键完成。

| 会话中心与多维筛选 | 圆角气泡、折叠思考与多分支切换 |
| :---: | :---: |
| ![墨巢 AI 会话中心](docs/assets/showcase/agent-hub.png) | ![墨巢 AI 多轮对话](docs/assets/showcase/agent-chat.png) |

| SSE 实时流式推理输出 | 上半屏提问重写与中文输入法协同 |
| :---: | :---: |
| ![墨巢 AI 流式生成](docs/assets/showcase/agent-streaming.png) | ![墨巢 AI 上半屏输入](docs/assets/showcase/agent-composer.png) |

完整的协议支持矩阵、MCP 工具接入、长期记忆配置及独立构建部署流程请参阅 **[InkNest AI 项目主页](https://github.com/HelloTianxu/inknest-ai)**。

---

## 界面预览

以下为墨巢内置工作台与应用套件在 Kindle Paperwhite 3（`1072 × 1448`，300 DPI）上的实机运行画面：

| 万年历与系统监控主页 | 墨巢应用中心 |
| :---: | :---: |
| ![万年历与系统状态](docs/assets/showcase/home.png) | ![墨巢应用列表](docs/assets/showcase/apps.png) |

| 我的书架与原生阅读联动 | 中国象棋黑白高对比棋盘 |
| :---: | :---: |
| ![我的书架](docs/assets/showcase/reader.png) | ![中国象棋对局](docs/assets/showcase/chess.png) |

| AI 单词学习器首页 | 手机照片锁屏配置 |
| :---: | :---: |
| ![AI 单词学习器](docs/assets/showcase/words.png) | ![照片锁屏配置](docs/assets/showcase/lockscreen.png) |

---

## 应用指南

### 手机照片 → Kindle 锁屏
1. 在 Kindle 打开 **墨巢应用 → 锁屏配置 → 开启照片接收**。
2. 手机连接同一 WiFi，用浏览器访问屏幕显示的地址并输入 8 位随机配对码。
3. 选择照片，调整「铺满裁剪」或「完整显示」后推送（浏览器端自动完成 `1072 × 1448` 缩放与灰度转换）。
4. 在 Kindle 点击 **刷新照片 → 设为锁屏**，合盖或按电源键即可呈现自定义锁屏画面。  
详见 [锁屏配置与照片推送说明](docs/19-锁屏配置与照片推送.md)。

### 我的书架（无线传书与原生阅读闭环）
1. 打开 **墨巢应用 → 我的书架 → 开启小说接收**，在同一 WiFi 下用手机或电脑浏览器输入配对码上传 TXT / MOBI / AZW / AZW3 / PDF 书籍（TXT 自动识别 UTF-8 与 GB18030 编码并流式落盘）。
2. 点击 **阅读** 直接调起 Kindle 原生阅读器享受完整排版；轻点阅读页顶部唤出工具栏，点击 **返回书架** 即可一键回到墨巢书架。
3. 点击每本书旁的 **管理**，支持修改书架显示名，或连同 `.sdr` 阅读记录一并清理。  
详见 [我的书架与推送架构说明](docs/20-小说书架与推送.md)。

### 中国象棋
- 支持 **同机双人对弈** 与 **完全离线人机对弈**（入门 / 标准 / 进阶三档搜索深度，可选执红或执黑）。
- 针对电子墨水屏优化视觉反馈：红方双圈白子、黑方实心黑子，四角标指示选中与可吃目标，上一手仅加粗起始点至落点间的直线网格，清爽无残影。
- 每次落子、悔棋或退出均在后台原子保存进度，重开应用自动续局。  
详见 [中国象棋设计说明](docs/21-墨巢象棋.md)。

### AI 单词学习器
- **四大核心模式**：每日定量新词、到期优先复习、支持右侧 A–Z 滑动快速索引的 10 词定高生词本、随机抽查学习。
- **按需索引离线词库**：整合 Ceelog / 威威的 `DictionaryByGPT4`（7,954 词条，CC BY-SA 4.0），索引常驻而正文按需随机读取，内存占用极低。
- **可选在线 AI 助记**：配置自有 OpenAI 兼容接口后，可针对任意生词流式生成深度词源与场景助记，并一键保存至本地离线词库。  
详见 [AI 单词学习器说明](docs/22-AI单词学习器.md)。

---

## InkUI 墨水屏组件库

本项目提炼并开源了面向 Kindle `agui.jar` 的轻量确定性 UI 组件包 **`com.slisea.inkui`**（位于 `sdk/src/com/slisea/inkui/`，MIT 许可）：

- **物理像素坐标系**：所有尺寸、间距与圆角半径统一采用 300 DPI 物理像素，仅在字体构造阶段自动换算点值，兼顾桌面预览与真机像素级一致。
- **核心原语**：`InkScaffold`（三段式骨架与页内浮层栈）、`InkMarkdownView`（CommonMark AST 分页排版与圆角气泡渲染）、`InkPageList`（零滚动条自动切页列表）、`InkTopComposer`（上半屏防键盘遮挡输入器）、`InkButton` / `InkIconButton` / `InkSegBar`。  
详见 [InkUI 墨水屏界面规范](docs/25-InkUI墨水屏界面规范.md)。

---

## 开始使用

### 1. 硬件与开发环境
- **验证基线**：已越狱并具备 root SSH 访问权限的 **Kindle Paperwhite 3（固件 `5.16.2.1.1`）**。
- **本地工具链**：JDK 17+（编译目标 Java 8）、Python 3.9+。
- **框架依赖准备**：从本人持有的 Kindle 提取只读框架 jar（如 `kaf.jar`、`agui.jar` 等）放入本地忽略目录 `sdk/lib/`，仓库不分发任何专有固件文件。

### 2. 克隆仓库（含墨巢 AI 子模块）

```sh
git clone --recurse-submodules https://github.com/HelloTianxu/inknest.git
cd inknest
```

### 3. 运行测试、构建与部署

```sh
# 运行各模块离线单元测试
sh tests/test_inkui.sh
sh tests/test_home.sh
sh tests/test_lockscreen.sh
sh tests/test_reader.sh
sh tests/test_chess.sh
sh tests/test_chess_ui.sh

# 构建各 Booklet 模块（需先在 sdk/lib/ 准备设备框架签名 jar）
sh sdk/build-inkui.sh
sh sdk/build-home.sh
sh sdk/build-lockscreen.sh
sh sdk/build-reader.sh
sh sdk/build-chess.sh
sh sdk/build-words.sh

# 部署设备连接参数示例
export KINDLE_HOST=<your-kindle-ip>
export KINDLE_PORT=2222
export KINDLE_KEY=~/.ssh/your_kindle_key
```

部署前请先执行 `./scripts/backup.sh` 备份设备关键配置，并阅读 [设备与固件基线](docs/01-设备与固件基线.md)、[恢复通道与防砖指南](docs/03-恢复通道与防砖.md) 及 [Booklet 开发与热重载指南](docs/06-UI框架与booklet开发.md)。若需构建与部署 **墨巢 AI**，请进入 `inknest-ai/` 子模块目录执行 `./scripts/deploy.sh --reload`。

---

## 扩展自定义应用

只需在设备 `/mnt/us/apps/<app-id>/` 下创建 `app.conf`，即可在「墨巢应用」中自动注册启动入口：

```ini
NAME=我的墨水屏应用
DESC=简短描述应用核心用途
EXEC=lipc-set-prop com.lab126.appmgrd start app://com.example.myapp
```

详细规范见 [应用页与程序安装协议](docs/18-应用页与程序安装.md)。

---

## 项目结构

```text
inknest/
├── inknest-ai/              # 墨巢 AI 独立子模块 (https://github.com/HelloTianxu/inknest-ai)
├── sdk/
│   ├── src/com/slisea/      # 内置 Booklet 源码与共享 UI 组件库 (inkui / home / apps / reader / chess / words / lockscreen)
│   ├── resources/           # 手机无线传图与传书前端页面资源
│   └── build-*.sh           # 各模块离线构建、部署与抓屏脚本
├── device/                  # 设备启动守护、防砖恢复脚本、appreg 注册补丁与应用入口配置
├── scripts/                 # 备份、恢复与公开仓库白名单导出工具
├── tests/                   # 离线单元与界面几何回归测试套件
├── third_party/             # 第三方开源组件与词库转换工具及许可声明
└── docs/                    # Kindle 系统逆向笔记、UI 规范与模块架构文档全集
```

---

## 路线图

- [x] 共享电子墨水屏确定性 UI 组件库（`com.slisea.inkui`）
- [x] 旗舰墨水屏原生 AI Agent 客户端（[InkNest AI · 墨巢 AI](https://github.com/HelloTianxu/inknest-ai)）
- [ ] 天气预报、待办清单与阅读摘录看板
- [ ] 本地相册管理与多图轮播锁屏
- [ ] 图形化模块安装、升级与统一偏好中心
- [ ] 更多 Kindle 机型与高版本固件适配

欢迎提交 Issue、PR 或分享你的墨水屏改造方案。参与开发前建议先阅读 [研发总纲](docs/00-研发总纲与开发流程.md) 与 [技术文档中心](docs/README.md)。

---

## 安全提示与开源许可

- 修改嵌入式系统分区存在一定风险，操作前请务必备份设备并确认应急恢复通道可用。
- 局域网照片与书籍推送采用 HTTP 协议，请仅在可信局域网内按需开启，切勿将设备服务暴露至公网。
- **InkNest（墨巢）** 主工程原创源码与文档采用 **[MIT License](LICENSE)** 开源；子模块 **[InkNest AI](https://github.com/HelloTianxu/inknest-ai)** 采用 **AGPL-3.0-only** 许可证；第三方词库与依赖遵循各自原始许可证（详见 [PUBLICATION.md](PUBLICATION.md)）。
- Amazon、Kindle 及相关标识为 Amazon.com, Inc. 或其关联公司的商标，本项目与 Amazon 无任何官方关联。
