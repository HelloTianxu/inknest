# 早期聊天原型多轮工具重放设计记录（归档参考）

> [!NOTE]
> 本文档归档早期轻量原型（`com.slisea.chat`）在引入推理模型多轮工具调用时的协议重放（`SCH2`）设计笔记。主力多协议 Agent 状态机与分支消息树架构请参阅 **[InkNest AI 架构文档](https://github.com/HelloTianxu/inknest-ai/blob/main/docs/ARCHITECTURE.md)**。

---

## 1. 背景问题

在支持推理链（如 `reasoning_content`）的模型执行多步工具调用时，若客户端仅持久化最终的用户提问与助手总结文本，后续轮次或重新打开历史会话时将丢失中间的 `tool_calls` ID 配对及原始推理字段，导致协议校验失败或上下文失真。

---

## 2. `SCH2` 重放规范要点

1. **不可变协议快照（`ChatReplay`）**：在 `AiClient.Message` 中附加版本化重放结构，完整记录每一模型子轮的 `reasoning_content`、`content`、`tool_calls` 以及紧随其后的 `tool` 结果消息，并在加载阶段校验工具调用 ID 配对与模型标识一致性。
2. **向后兼容存储（`ChatStore`）**：支持平滑读取旧版纯文本 `SCH1` 会话记录，仅在包含多步重放元数据的回合写入 `SCH2` 格式，单会话总体积控制在 `256 KiB` 预算内。
3. **阶段边界通知（`onRoundStart`）**：在工具子轮切换时显式通知视图层重置当前轮次的流式缓冲，避免将工具调用前的过渡说明与最终回答混排。
4. **工具异常优雅降级**：当外部网页检索发生超时或访问受限时，抛出受控的 `ToolUnavailableException`，引导模型基于已有信息如实总结，并在同轮次自动收敛后续重复联网调用。
