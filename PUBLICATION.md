# 开源发布范围与许可证说明

InkNest（墨巢）公开仓库通过 [scripts/export_public.py](scripts/export_public.py) 按白名单规则构建导出，确保源码树结构清晰、许可证边界明确且不包含任何设备私有凭据或专有二进制文件。

## 1. 模块许可证边界

| 模块 / 目录 | 许可证 | 说明 |
|---|---|---|
| `sdk/src/com/slisea/*`（含共享 UI 组件库 `inkui/`）、`device/`、`docs/`、`tests/` | **MIT License** | InkNest 原创系统底座、各内置 Booklet 应用与文档 |
| `inknest-ai/`（Git Submodule → [HelloTianxu/inknest-ai](https://github.com/HelloTianxu/inknest-ai)） | **AGPL-3.0-only** | 独立演进的旗舰墨水屏 AI Agent 项目 **墨巢 AI（InkNest AI）**，通过标准 Git Submodule 方式关联引用，保持 MIT 主仓库与 AGPL-3.0 子项目的清晰隔离 |
| `third_party/DictionaryByGPT4/` 及生成的离线词库内容 | **CC BY-SA 4.0** | AI 单词学习器词条源自 Ceelog / 威威的 DictionaryByGPT4。仓库包含离线转换脚本与 `NOTICE.md` 署名声明；分发生成的词库文件时须保留署名与相同方式共享条款 |
| `third_party/commonmark-java/`、`third_party/jsoup/`、`third_party/ljg-skill-explain-words/` | **BSD-2-Clause / MIT** | 随源码树保留原始版权声明与许可证文件 |

## 2. 本地环境准备（不随仓库分发）

- **设备私有凭据**：SSH 密钥、API Key、设备序列号、私人照片、阅读记录与本地备份快照均通过 `.gitignore` 排除，仅保存在开发者本机。
- **平台编译签名库**：编译所需的 Kindle 框架类库（`sdk/lib/*.jar`）由设备所有者从本人持有的 Kindle 提取至本地目录供交叉编译使用，仓库不分发任何 Amazon 固件或专有框架二进制文件。

## 3. 局域网服务安全建议

- 照片推送（`8081` 端口）、书架推送（`8082` 端口）及墨巢 AI 局域网配网台虽内置随机配对码或访问令牌校验，但底层采用局域网 HTTP 传输，请仅在受信任的家庭或个人 WiFi 环境中使用，切勿将设备端口映射至公网。

## 4. 白名单导出命令

```sh
python3 scripts/export_public.py --out <目标导出目录>
```
