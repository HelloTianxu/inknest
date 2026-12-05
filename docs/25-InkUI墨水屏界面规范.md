# 25 · InkUI 墨水屏确定性界面规范

> **唯一权威入口**：本文件定义 `com.slisea.inkui`（源码位于 `sdk/src/com/slisea/inkui/`，MIT 许可）的几何规范、兼容边界、组件契约与视觉标准。所有基于 InkUI 构建的 Kindle Booklet 界面（包括 [InkNest AI](https://github.com/HelloTianxu/inknest-ai)）均遵循本规范。

---

## 1. 背景与 AGUI 控件兼容策略

Kindle Paperwhite 3 的 Java UI 运行在嵌入式 CVM + `agui.jar`（定制精简版 Swing）之上。标准桌面 Swing 的部分高级组件在设备精简皮肤下存在属性忽略或类型假设差异，因此 `inkui` 采用确定性自绘原语替代易失真的默认控件：

### 1.1 控件替代对照表

| 避免直接使用的桌面写法 | 设备端已知表现 | `inkui` 标准替代组件 |
|---|---|---|
| `JTextPane` / `StyledDocument` 排版富文本或气泡 | 设备底层忽略段落右对齐（`alignment`）、局部粗体与灰阶前景色区分，退化为左对齐纯文本 | 使用 `InkMarkdownView`（基于 CommonMark AST + `Graphics2D` + `FontMetrics` 逐行自绘） |
| 原生 `new JComboBox(...)` | 系统皮肤安装 `ButtonThinBorder` 并强转 `AbstractButton`，重绘时抛出 `ClassCastException` | 2–6 个选项使用 `InkSegBar` 分段单选栏；多选项使用 `InkScaffold` 页内浮层列表 |
| 默认皮肤 `new JButton(...)` | 系统默认内边距较大，窄按钮内中文易被竖排截断，且反色选中态表现不一致 | 统一使用自绘抗锯齿圆角组件 `InkButton` 与 `InkIconButton` |
| `JScrollPane` 纵向/横向滚动条 | 电子墨水屏拖动滚动残影明显；未锁宽子组件易撑破视口 | 采用定高自动分页容器 `InkPageList` / `InkMarkdownView` |
| 将 DPI 字号换算用于组件宽高/间距 | 桌面 `72 DPI` 下正常，真机 `300 DPI` 下宽高间距被缩小 `4.17` 倍 | **几何尺寸统一使用物理像素 `px`**；仅 `InkMetrics.font(px, style)` 内部执行 `px → pt` 转换 |
| 底部常驻输入框直接唤起软键盘 | 原生 X11 软键盘窗口覆盖 `y ≈ 620..1448 px`，遮挡底部输入区与发送键 | 点击提问或重写入口后唤起上半屏 `InkTopComposer`（`y = 0..520 px`） |

---

## 2. 物理几何、坐标系与排版栅格

### 2.1 屏幕与视口尺寸（Paperwhite 3 基准）

- **屏幕可见分辨率**：`1072 × 1448 px`（`/dev/fb0` 行跨度 `1088` 字节，右侧 `16 px` 为硬件行对齐填充；8-bit 灰度）。
- **Booklet 标准 Chrome 样式**：`appreg.db` 中统一登记 `default-chrome-style = T`（保留系统顶部状态栏，不显示原生标题栏与关闭按钮）。
  - **常规视口尺寸**：`1072 × 1347 px`（屏幕起点 `y = 101`）。
  - **全屏自适应补偿**：若容器起点 `y <= 0`（高度 `1448 px`），`InkScaffold` 自动在顶部补偿 `101 px` 安全内边距，避免首行与状态栏重叠。
- **软键盘安全分界线**：
  - 容器相对坐标 **`y_safe_max = 520 px`**（对应屏幕绝对坐标约 `621 px`）。
  - 处于输入态时，编辑框、快捷短语条与操作按钮均布置在 `y ≤ 520 px` 的上半屏安全区内。

### 2.2 字体层级与像素度量表（`InkMetrics`）

所有字号以 300 DPI 屏幕上的目标物理像素字高 `targetPx` 定义，由 `InkMetrics` 根据运行环境 `Toolkit.getDefaultToolkit().getScreenResolution()` 自动换算点值，实际折行与行距统一读取 `Graphics.getFontMetrics()` 实测值：

| 语义层级 | 常量名 | 目标像素字高 (`px`) | 字体族与字重 | 推荐行高 (`px`) | 典型用途 |
|---|---|---|---|---|---|
| 页面主标题 | `FONT_H1` | `40 px` | `SansSerif BOLD` | `54 px` | 顶栏应用名/会话标题、空状态主标题 |
| 区块/列表主标题 | `FONT_H2` | `32 px` | `SansSerif BOLD` | `46 px` | Markdown H1/H2、会话列表项标题、卡片头 |
| 正文主阅读字 | `FONT_BODY` | `28 px` | `SansSerif PLAIN/BOLD` | `42 px`（1.5x） | AI 回复正文、用户消息正文、编辑框文字 |
| 次要说明/按钮字 | `FONT_UI` | `24 px` | `SansSerif BOLD/PLAIN` | `34 px` | 顶底栏按钮、折叠思考正文、列表摘要 |
| 等宽代码/元信息 | `FONT_MONO` / `FONT_META` | `22 px` | `Monospaced` / `SansSerif` | `32 px` | 代码块、表格紧凑列、Token 统计、状态栏提示 |

### 2.3 四级墨水灰阶与圆角几何语言

`inkui` 限定高对比 **4 级灰阶调色板**，并配合开启 `VALUE_ANTIALIAS_ON` 的四档圆角半径，兼顾墨水屏清晰度与柔和现代观感：

- `INK_WHITE` (`#FFFFFF`)：全局画布底色、次级按钮底色、展开态思考正文底色、助手阅读区底色。
- `INK_LIGHT` (`#EEEEEE`)：用户消息圆角气泡底色、代码块底纹、行内代码胶囊底色、思考折叠条底纹、表格表头底纹。
- `INK_MUTED` (`#555555`)：时间戳、模型名、思考区辅助文字、次要分隔线。
- `INK_BLACK` (`#000000`)：正文、主标题、控件描边（`1.4 ~ 1.8 px` 抗锯齿圆角实线）、主操作按钮反色填充底（配纯白文字）。
- **四档统一圆角半径**：
  - `RADIUS_BUBBLE = 22 px`：用户对话自适应宽度圆角气泡、列表空状态提示卡（跨页分页时自动保持顶/底单侧圆角过渡）；
  - `RADIUS_CARD = 14 px`：可折叠思考过程卡片、围栏代码块卡片、工具审批卡片、`InkTopComposer` 编辑框；
  - `RADIUS_BTN = 12 px`：`InkButton` 主/次按钮、`InkIconButton` 图标外框、`InkSegBar` 分段选择器外框；
  - `RADIUS_PILL = 18 px`：`SUBTLE` 胶囊按钮、列表徽标、消息头部行内动作胶囊（`重写`、`重新生成`、`回滚至此`、`撤回`、`‹`/`›`）。

### 2.4 触控热区与安全属性
- **页面左右基准内边距**：`PAD_X = 24 px`（内容有效宽度 `1024 px`）。
- **最小触控热区**：常用可点击图标/按钮热区不小于 `60 ~ 64 px`；标准单行列表项高度 `96 ~ 112 px`。
- **关闭 Swing HTML 解析**：内部所有 `JLabel` / `AbstractButton` 均默认设置 `putClientProperty("html.disable", Boolean.TRUE)`，防止外部输入中的 `<html>` 标签触发 Swing HTML 渲染器。

---

## 3. 核心组件职责

```text
sdk/src/com/slisea/inkui/
├── InkMetrics.java        # 物理 px 常量、圆角参数、DPI 自适应字体工厂、灰阶调色板与离屏渲染工具
├── InkLabel.java          # 默认禁用 HTML 解析的高对比标签
├── InkScaffold.java       # 三段式页面骨架（80px Header + 定高 Body + 80px Footer + 页内 Overlay 浮层栈）
├── InkButton.java         # 自绘圆角文字按钮（SECONDARY / PRIMARY / SUBTLE）
├── InkSegBar.java         # 单行与多行网格圆角分段单选器
├── InkIconButton.java     # 自绘单色几何矢量图标按钮
├── InkPageList.java       # 零滚动条定高自动分页列表
├── InkMarkdownView.java   # CommonMark AST + Graphics2D 分页排版引擎（圆角气泡、折叠思考、代码、表格、工具卡）
└── InkTopComposer.java    # 上半屏（y <= 520px）防软键盘遮挡输入面板
```

### `InkMarkdownView` 关键特性
1. **自适应圆角用户气泡与书刊级助手排版**：用户消息按内容宽度自适应（上限 `82%` 视口宽）右对齐绘制圆角气泡；助手消息采用全宽 `1024 px` 阅读排版，消息头部均支持挂载行内操作胶囊（`重写`、`重新生成`、`回滚至此`、`撤回` 及多分支 `‹`/`›` 切换）。
2. **思考流自动收起与按需展开**：流式推理阶段默认展开显示左侧引导竖线与实时文本；正文开始输出后自动折叠为单行摘要条，点击热区即可就地展开或收起并重算分页。
3. **完备 CommonMark + GFM 支持**：支持分级标题（H1/H2 底部分隔线）、粗斜体、删除线、引用块、任务列表、行内代码胶囊、等宽折行代码块与自适应列宽表格（超宽多列表自动转为逐行卡片布局）；内置单文档 `64 KiB` 与 AST `48` 层深度保护，并在 AGUI 环境下自动过滤字库缺失的彩色 Emoji 码点（`U+1F000..U+1FAFF`）。

---

## 4. 视觉基准样张（`docs/assets/inkui-gallery/`）

组件库通过 `sh tests/test_inkui.sh`（`-Xmx32m` 堆上限 + 设备 `rt.jar/agui.jar` 引导类路径 + 43 项几何与点击热区回归断言）持续验证，并配套 5 张 `1072 × 1448` 标准视觉基准图：

1. **[01-home-list.png](assets/inkui-gallery/01-home-list.png)**：墨巢 AI 会话中心——顶栏、圆角分段筛选栏 `InkSegBar`、定高分页列表 `InkPageList` 与底部分页条。
2. **[02-chat-reading.png](assets/inkui-gallery/02-chat-reading.png)**：多轮对话阅读页——右对齐圆角提问气泡、折叠态思考摘要、工具完成卡片、代码块、GFM 表格与底部快选胶囊栏。
3. **[03-chat-thinking-open.png](assets/inkui-gallery/03-chat-thinking-open.png)**：展开态思考卡片与页内待审批工具卡片（`允许执行` / `拒绝`）。
4. **[04-top-composer-kbd.png](assets/inkui-gallery/04-top-composer-kbd.png)**：上半屏 `InkTopComposer` 输入态（`496 px` 高），叠加 `y = 620..1448 px` 软键盘安全参考线。
5. **[05-inpage-selector-overlay.png](assets/inkui-gallery/05-inpage-selector-overlay.png)**：挂载于顶栏下方的页内模型与思考强度切换浮层。
