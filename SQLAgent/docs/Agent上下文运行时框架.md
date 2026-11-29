# Agent 上下文运行时框架

## 1. 定位

当前实现将原来的“最近 8 条消息文本拼接”升级为有状态 Agent 运行时：

- 每个用户请求对应一个 `AgentRun`。
- 每个会话有独立的上下文版本和滚动摘要。
- 工具观察完整持久化。
- 每次模型请求保存脱敏上下文快照。
- 实际 token 用量和估算 token 用量分别记录。
- 近期历史以原生 `user/assistant` 消息注入。
- 较早历史压缩为滚动摘要。

核心调用链：

```text
ChatController
  -> ChatService
      -> AgentRuntimeService
          -> AgentContextBuilder
          -> AgentExecutionPersistence
          -> AgentRunner
              -> DeepSeekService
              -> AgentTool
```

## 2. 组件职责

| 组件 | 职责 |
|---|---|
| `ChatService` | 保存用户消息、附件和最终助手消息，关联 Agent Run |
| `AgentRuntimeService` | 管理一轮 Agent 生命周期、工具集合、上下文构建和错误状态 |
| `AgentContextBuilder` | 按预算组装系统提示、摘要、任务状态、历史观察、近期消息、文档目录和当前附件 |
| `ConversationSummaryService` | 生成或增量更新滚动摘要；模型失败时使用确定性摘要降级 |
| `AgentTokenEstimator` | 估算中英文混合文本、消息、工具定义和图片 token |
| `AgentRunner` | 执行模型决策与工具调用循环，压缩旧工具结果，记录快照和使用量 |
| `AgentExecutionPersistence` | 持久化 Run、观察、快照、任务状态和 token 统计 |
| `AgentContextStateService` | 管理会话上下文版本、摘要版本和上一轮任务状态 |
| `DeepSeekService` | 发送模型请求，解析工具调用和 API 返回的 token usage |

## 3. 执行过程

### 3.1 请求进入

1. 校验会话归属、当前模式和数据源。
2. 加载当前消息附件。
3. 先保存当前用户消息和附件关联。
4. 创建或读取 `agent_context_states`。

先保存用户消息的原因：

- Run 可以稳定关联 `user_message_id`。
- 附件与轮次绑定后不会丢失。
- Agent 失败时仍保留用户输入，便于重试和审计。

### 3.2 组装上下文

1. 排除当前用户消息，读取此前的会话历史。
2. 从后向前选择最多 12 条近期消息，并受独立 token 预算约束。
3. 未被近期窗口选中的消息进入滚动摘要。
4. 更新摘要版本和已覆盖消息位置。
5. 读取上一轮任务状态和最近 8 个工具观察。
6. 读取当前会话文档目录。
7. 对当前文本附件和图片进行预算投影。
8. 增加会话上下文版本。

最终消息顺序：

```text
system: Agent 核心规则与当前模式
system: 滚动摘要
system: 上一轮任务状态
system: 上一轮工具观察
system: 会话文档目录
user/assistant: 近期消息原文
user: 当前问题与当前附件
```

历史和附件使用明确的不可信边界。近期对话保留原生角色，不再全部塞入当前用户消息。

### 3.3 模型与工具循环

1. 保存本次模型请求的脱敏上下文快照。
2. 调用模型，解析最终回答或工具调用。
3. 解析 `usage.prompt_tokens`、`usage.completion_tokens` 和总 token。
4. 追加计划轨迹并刷新工作记忆。
5. 执行工具，将完整工具结果写入 `agent_observations`。
6. 最新一轮工具调用按协议以 `assistant(tool_calls)` 和 `tool` 消息回填。
7. 更早工具轮次压缩为观察摘要，并保留 `observation_id`。
8. 最多执行 8 个模型决策轮次。

工具循环不会无限累积原始结果。完整内容始终可在数据库读取，但模型上下文只接收受预算控制的摘要和必要片段。

### 3.4 结束

Run 状态：

```text
RUNNING
COMPLETED
INCOMPLETE
FAILED
```

- `COMPLETED`：模型给出最终回答。
- `INCOMPLETE`：达到最大工具步数，任务状态和观察仍会保存。
- `FAILED`：模型或上下文调用异常，错误记录到 Run。

结束后：

1. 保存工作记忆、计划轨迹和实际 token 总量。
2. 将最终回答写入助手消息。
3. 把 `assistant_message_id` 回填到 Run。
4. 更新会话的上一轮任务状态，供下一轮使用。

## 4. 上下文持久化模型

### 4.1 `agent_context_states`

每个用户会话一行：

- 上下文版本。
- 摘要版本。
- 滚动摘要。
- 摘要覆盖到的消息 ID 和消息数量。
- 上一轮 Run ID。
- 上一轮任务状态。

### 4.2 `agent_runs`

每次用户请求一行：

- 用户、会话、用户消息和助手消息。
- 上下文版本、摘要版本。
- 执行状态。
- 目标、计划轨迹和工作记忆。
- 模型、输入预算、估算和实际 token。
- 开始、结束时间和错误信息。

### 4.3 `agent_observations`

每次工具调用一行：

- 工具调用 ID、名称和参数。
- 完整结果。
- 成功状态、摘要和详情。
- 内容字符数和估算 token。

### 4.4 `agent_context_snapshots`

每次模型调用一行：

- Run ID、迭代序号、上下文版本。
- 模型、消息和工具定义。
- 估算和实际 token。
- 请求 SHA-256 哈希。
- 分区预算信息。

图片 Base64 数据在快照中替换为脱敏占位符，原图仍保存在附件存储中。

删除单个会话、批量会话或全部对话时，会同步删除会话上下文状态、Run、工具观察和上下文快照。

## 5. Token 预算

### 5.1 当前默认值

```text
模型窗口              32768
最大输入              24576
输出预留               4096
工具循环预留            4500
系统提示上限            1800
滚动摘要上限            1700
任务状态上限            1000
历史观察上限            1600
近期消息上限            3200
文档目录上限             700
当前输入与附件上限       7000
最多近期消息              12
上一轮观察数量             8
单张图片估算             600
```

`max-input-tokens` 还会受 `context-window-tokens - reserved-output-tokens` 限制，防止配置超过模型窗口。

`reserved-output-tokens` 应与 `DEEPSEEK_MAX_OUTPUT_TOKENS` 保持一致，避免提示预算按 4K 预留而实际请求生成了更多内容。

### 5.2 配置方式

所有预算都可通过环境变量覆盖：

```text
AGENT_CONTEXT_WINDOW_TOKENS
AGENT_CONTEXT_MAX_INPUT_TOKENS
AGENT_CONTEXT_RESERVED_OUTPUT_TOKENS
AGENT_CONTEXT_TOOL_LOOP_RESERVE_TOKENS
AGENT_CONTEXT_SUMMARY_TOKENS
AGENT_CONTEXT_TASK_STATE_TOKENS
AGENT_CONTEXT_PRIOR_OBSERVATION_TOKENS
AGENT_CONTEXT_RECENT_MESSAGES_TOKENS
AGENT_CONTEXT_DOCUMENT_CATALOG_TOKENS
AGENT_CONTEXT_CURRENT_INPUT_TOKENS
AGENT_CONTEXT_MAX_RECENT_MESSAGES
AGENT_CONTEXT_IMAGE_TOKEN_ESTIMATE
AGENT_CONTEXT_OBSERVATION_MODEL_TOKENS
```

### 5.3 方案选择

| 方案 | 输入预算 | 最近消息 | 优点 | 代价 |
|---|---:|---:|---|---|
| 保守 | 24K | 12 | 兼容 32K 模型，延迟和成本较低 | 长任务依赖摘要 |
| 平衡 | 48–64K | 16–20 | 保留更多工具观察和对话 | 成本更高，需确认模型窗口 |
| 长上下文 | 96K | 24–32 | 减少摘要频率 | token 成本、时延和无关信息干扰明显增加 |

当前采用保守方案。若实际模型确认支持 128K 窗口，建议先调整为 64K 输入、再通过评测决定是否继续增大。

### 5.4 估算说明

当前 `rough-v1` 估算器采用：

- 汉字和非 ASCII 字符约 1 token。
- ASCII 字母、数字和常见符号约 4 字符 1 token。
- 图片使用固定预算，不计算 Base64 字符。

API 返回真实 usage 时，快照和 Run 保存实际值；没有 usage 时使用估算值。

## 6. 滚动摘要

触发条件：

- 历史超过近期消息数量上限。
- 近期消息 token 预算只能容纳部分历史。

生成策略：

1. 已有摘要 + 新增被挤出近期窗口的消息。
2. 模型生成紧凑增量摘要。
3. 摘要必须保留目标、约束、工具发现、SQL、失败原因和未完成事项。
4. 模型不可用时生成确定性原文摘要。
5. 摘要受独立 token 上限约束。

摘要版本独立于上下文版本，便于判断内容是否变化。

## 7. 响应中的执行信息

`ChatResponse.agentExecution` 新增：

```text
runId
status
contextVersion
summaryVersion
maxInputTokens
estimatedInputTokens
promptTokens
completionTokens
totalTokens
modelCalls
recentMessages
summarizedMessages
priorObservations
contextTruncated
```

聊天消息保存 `agent_run_id` 和 `agent_context_version`，历史对话导出同步包含这两个字段。

## 8. 已知边界

- 当前仍是单 Agent 工具循环，不是多 Agent 编排。
- 文档检索仍是关键词与定位评分，不是向量检索。
- 跨轮历史图片只保留附件元数据，尚未提供按需视觉重读工具。
- token 估算不是模型官方 tokenizer，边界使用保守预算。
- 摘要生成会增加一次模型调用，主要通过消息数量和 token 阈值控制频率。
- 当前 Run 的 token 统计覆盖 Agent 决策循环调用，摘要生成调用的独立 usage 尚未并入 Run 总量。
- 上下文快照和工具观察尚未配置自动清理周期。
- 没有按用户或租户的 token 配额与费用告警。
