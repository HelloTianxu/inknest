# CommonMark Java 0.21.0

上游仓库：https://github.com/commonmark/commonmark-java （许可证：BSD-2-Clause）。本目录固定维护兼容 Java 8 的 `0.21.0` 原始源码。

包含核心解析器（`commonmark`）以及 GFM 表格（`ext-gfm-tables`）、GFM 删除线（`ext-gfm-strikethrough`）、任务列表（`ext-task-list-items`）共四个模块；原始许可证文本位于同目录，源包摘要见 `manifest.json`。源码保持原样未修改，离线构建时一并打包 `entities.properties` 资源与许可证文件。

项目中的 `InkMarkdownView` 与 `RichMarkdownView` 基于该解析器生成的 AST 进行 Kindle 原生 `Graphics2D` 排版与定高分页绘制；内联 HTML 按字面纯文本显示，外部图片与链接不自动发起网络请求。
