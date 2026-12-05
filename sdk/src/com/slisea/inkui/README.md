# `com.slisea.inkui` — Kindle 墨水屏确定性 UI 组件库

本目录为面向 Kindle Java Booklet（AGUI）环境设计的共享确定性 UI 组件库，采用 **MIT License** 授权，详细设计规范见 [docs/25-InkUI墨水屏界面规范.md](../../../../../docs/25-InkUI墨水屏界面规范.md)。

## 组件清单

| 类文件 | 职责说明 |
|---|---|
| `InkMetrics.java` | `1072 × 1448` / `1347` 物理像素几何常量、四档统一圆角半径、`72 / 300 DPI` 自适应字体工厂、4 级灰阶调色板、码点安全折行与离屏帧渲染工具 |
| `InkLabel.java` | 默认关闭 Swing HTML 引擎的安全纯文本标签组件 |
| `InkButton.java` | 自绘抗锯齿圆角按钮（`SECONDARY` 白底黑框 / `PRIMARY` 黑底白字 / `SUBTLE` 紧凑胶囊），规避固件默认皮肤的内边距与截断缺陷 |
| `InkIconButton.java` | 自绘 `≥ 64 × 64 px` 单色几何矢量图标按钮（菜单、返回、新建、设置、更多、模型、思考、联网、翻页） |
| `InkSegBar.java` | 单行或多行网格圆角分段单选器（替代在精简 AGUI 下触发类型转换异常的原生 `JComboBox`） |
| `InkPageList.java` | 零滚动条定高自动分页列表（自适应视口高度切页，支持行内状态徽标与右侧独立更多热区） |
| `InkScaffold.java` | 三段式标准页面骨架（`80 px` 顶栏 + 定高 `Body` + `80 px` 底栏 + 不销毁底层视图的页内 `Overlay` 浮层栈） |
| `InkMarkdownView.java` | CommonMark 0.21 AST 与多轮对话分页排版引擎（自适应圆角提问气泡、可折叠思考卡片、工具审批卡、代码块、GFM 自适应表格与行内轮次胶囊，内置 48 层栈深度保护与缺失 Emoji 过滤） |
| `InkTopComposer.java` | 高度锁定 `496 px ≤ 520 px` 的上半屏防软键盘遮挡输入面板（支持快捷短语胶囊与附件挂载） |

## 测试与构建

```sh
# 离线 -Xmx32m 单元测试与设备 rt.jar/agui.jar 引导类路径校验
sh tests/test_inkui.sh

# 构建独立 inkui 组件包
sh sdk/build-inkui.sh
```

## 许可边界

- **许可证**：MIT License。
- **单向依赖原则**：可供 `sdk/src/com/slisea/*` 与 [InkNest AI](https://github.com/HelloTianxu/inknest-ai)（AGPL-3.0）共同复用，本包内部仅依赖 Java 8 标准图形接口与 `org.commonmark`（BSD-2-Clause）。
