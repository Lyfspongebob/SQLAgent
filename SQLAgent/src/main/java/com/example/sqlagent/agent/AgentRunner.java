package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.runtime.AgentExecutionPersistence;
import com.example.sqlagent.agent.runtime.AgentObservation;
import com.example.sqlagent.agent.runtime.AgentRunStatus;
import com.example.sqlagent.agent.tool.AgentExecutionState;
import com.example.sqlagent.agent.tool.AgentTool;
import com.example.sqlagent.agent.tool.AgentToolContext;
import com.example.sqlagent.agent.tool.AgentToolResult;
import com.example.sqlagent.dto.AgentStepResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Agent 的工具决策循环执行器。
 *
 * <p>一次 execute 最多进行 agent.max-steps 轮“模型决策 -> 工具执行 -> 观察回填”。
 * 最新工具轮次保留标准 tool protocol，较早轮次压缩为摘要；完整观察由
 * AgentExecutionPersistence 落库，避免原始结果持续膨胀 prompt。</p>
 */
@Service
public class AgentRunner {
    private static final Logger log =
            LoggerFactory.getLogger(AgentRunner.class);

    private static final Map<String, String> TOOL_TITLES = Map.of(
            "list_session_documents", "查看会话文档",
            "get_session_document_manifest", "查看文档清单",
            "search_session_documents", "检索会话文档",
            "read_document_chunks", "读取文档片段",
            "inspect_database_schema", "检查数据库结构",
            "validate_sql", "校验 SQL",
            "execute_readonly_sql", "执行只读查询",
            "search_knowledge_base", "检索应用知识库"
    );
    private static final DateTimeFormatter STEP_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeepSeekService deepSeekService;
    private final ObjectMapper objectMapper;
    private final AgentTokenEstimator tokenEstimator;
    private final AgentContextProperties contextProperties;
    private final AgentExecutionPersistence persistence;

    @Value("${agent.max-steps:8}")
    private int maxSteps = 8;

    @Value("${agent.max-tool-calls:6}")
    private int maxToolCalls = 6;

    @Value("${agent.temperature:0.2}")
    private double temperature = 0.2;

    public AgentRunner(
            DeepSeekService deepSeekService,
            ObjectMapper objectMapper,
            AgentTokenEstimator tokenEstimator,
            AgentContextProperties contextProperties,
            AgentExecutionPersistence persistence
    ) {
        this.deepSeekService = deepSeekService;
        this.objectMapper = objectMapper;
        this.tokenEstimator = tokenEstimator;
        this.contextProperties = contextProperties;
        this.persistence = persistence;
    }

    public AgentExecutionResult execute(AgentExecutionCommand command) {
        List<AgentStepResponse> steps = new ArrayList<>();
        Consumer<AgentStepResponse> listener = step -> {
            if (command.stepListener() != null) {
                command.stepListener().accept(step);
            }
        };

        List<String> completedTrace = new ArrayList<>();
        DeepSeekService.AgentCompletion pendingCompletion = null;
        List<ToolOutcome> pendingOutcomes = null;
        String finalReply = null;
        int stepSequence = 0;
        int observationSequence = 0;
        int modelCalls = 0;
        int totalToolCalls = 0;
        boolean forceFinalAnswer = false;
        Set<String> executedToolCalls = new HashSet<>();

        int maxIterations = Math.max(2, Math.min(maxSteps, 12));
        int safeToolBudget = Math.max(1, Math.min(maxToolCalls, 20));
        for (int iteration = 1;
             iteration <= maxIterations + 1;
             iteration++) {
            if (iteration > maxIterations && !forceFinalAnswer) {
                break;
            }
            // 每次调用模型前重新构造请求消息，而不是无限向同一个 list 追加工具结果。
            // 这样旧观察可以被压缩，但最新 tool_calls/tool 消息仍保持协议完整性。
            AgentStepResponse decision = runningStep(
                    "decision-" + (++stepSequence),
                    "model",
                    forceFinalAnswer
                            ? "根据已有工具结果收束回答"
                            : iteration == 1
                            ? "理解请求并选择工具"
                            : "继续判断下一步"
            );
            addStep(steps, decision, listener);

            List<Map<String, Object>> activeToolDefinitions =
                    forceFinalAnswer
                            ? List.of()
                            : command.toolDefinitions();
            List<Map<String, Object>> modelMessages = fitModelMessages(
                    command.baseMessages(),
                    activeToolDefinitions,
                    completedTrace,
                    pendingCompletion,
                    pendingOutcomes,
                    command.maxInputTokens()
            );
            if (forceFinalAnswer) {
                modelMessages = forceFinalMessages(modelMessages);
            }
            int estimatedInput = tokenEstimator.estimateMessages(
                    modelMessages
            ) + tokenEstimator.estimateTools(activeToolDefinitions);
            Long snapshotId = persistence.captureContext(
                    command.runId(),
                    iteration,
                    command.contextVersion(),
                    deepSeekService.modelName(),
                    modelMessages,
                    activeToolDefinitions,
                    estimatedInput,
                    snapshotSections(
                            command.contextSections(),
                            iteration,
                            completedTrace.size(),
                            pendingOutcomes
                    )
            );

            DeepSeekService.AgentCompletion completion;
            try {
                completion = deepSeekService.completeWithTools(
                        modelMessages,
                        activeToolDefinitions,
                        temperature
                );
            } catch (RuntimeException exception) {
                completeStep(
                        decision,
                        "failed",
                        "模型调用失败",
                        compactDetail(exception.getMessage()),
                        listener
                );
                throw exception;
            }
            modelCalls++;
            int estimatedCompletion = tokenEstimator.estimateText(
                    completion.content()
            );
            persistence.recordUsage(
                    snapshotId,
                    command.runId(),
                    completion.usage(),
                    estimatedInput,
                    estimatedCompletion
            );
            List<DeepSeekService.AgentToolCall> requestedCalls =
                    forceFinalAnswer
                            ? List.of()
                            : completion.toolCalls();
            persistence.recordDecision(
                    command.runId(),
                    iteration,
                    requestedCalls
            );

            boolean hasTools = !requestedCalls.isEmpty();
            completeStep(
                    decision,
                    "completed",
                    hasTools
                            ? "模型请求 " + requestedCalls.size() + " 个工具"
                            : "模型准备给出最终回答",
                    hasTools
                            ? toolCallNames(requestedCalls)
                            : "",
                    listener
            );

            if (forceFinalAnswer || !hasTools) {
                // 没有 tool_calls 表示模型已经给出最终回答，结束循环。
                finalReply = completion.content();
                break;
            }

            // 上一轮作为“最新工具结果”参与过模型调用；进入下一轮前将其降级为摘要。
            if (pendingOutcomes != null && !pendingOutcomes.isEmpty()) {
                completedTrace.addAll(traceItems(pendingOutcomes));
            }
            pendingCompletion = completion;
            pendingOutcomes = new ArrayList<>();

            for (DeepSeekService.AgentToolCall call : requestedCalls) {
                AgentStepResponse toolStep = runningStep(
                        "tool-" + call.id(),
                        "tool",
                        TOOL_TITLES.getOrDefault(
                                call.name(),
                                "调用工具 " + call.name()
                        )
                );
                addStep(steps, toolStep, listener);

                String signature = toolSignature(call);
                AgentToolResult result;
                if (totalToolCalls >= safeToolBudget) {
                    forceFinalAnswer = true;
                    result = AgentToolResult.failure(
                            "{\"error\":\"工具调用预算已用完\"}",
                            "工具预算已用完，停止继续查询",
                            "请基于已有观察直接回答，或明确说明当前数据不足"
                    );
                } else if (!executedToolCalls.add(signature)) {
                    forceFinalAnswer = true;
                    result = AgentToolResult.failure(
                            "{\"error\":\"检测到重复工具调用，已阻止再次执行\"}",
                            "重复查询已阻止",
                            "相同工具和参数已执行过，请使用已有结果回答"
                    );
                } else {
                    result = executeTool(call, command);
                    totalToolCalls++;
                    if (totalToolCalls >= safeToolBudget) {
                        forceFinalAnswer = true;
                    }
                }
                // 完整结果先落库，再把 observationId 和受预算限制的片段回填模型。
                AgentObservation observation = persistence.recordObservation(
                        command.runId(),
                        iteration,
                        ++observationSequence,
                        call,
                        result
                );
                completeStep(
                        toolStep,
                        result.success() ? "completed" : "failed",
                        result.summary(),
                        compactDetail(result.detail()),
                        listener
                );
                pendingOutcomes.add(new ToolOutcome(
                        call,
                        result,
                        observation.getId()
                ));
            }

            if (iteration >= maxIterations) {
                forceFinalAnswer = true;
            }
        }

        boolean complete = finalReply != null && !finalReply.isBlank();
        if (!complete) {
            finalReply = "已达到最大工具步数，任务尚未完成。"
                    + "任务状态和工具观察已保存，可以缩小问题范围后继续。";
        }

        AgentStepResponse answerStep = runningStep(
                "answer-" + (++stepSequence),
                "answer",
                "整理最终回答"
        );
        addStep(steps, answerStep, listener);
        completeStep(
                answerStep,
                "completed",
                complete ? "回答已生成" : "已保存未完成任务状态",
                "",
                listener
        );

        return new AgentExecutionResult(
                finalReply,
                command.toolContext().state(),
                List.copyOf(steps),
                complete
                        ? AgentRunStatus.COMPLETED
                        : AgentRunStatus.INCOMPLETE,
                modelCalls
        );
    }

    private List<Map<String, Object>> forceFinalMessages(
            List<Map<String, Object>> messages
    ) {
        List<Map<String, Object>> result = new ArrayList<>(messages);
        String instruction = """
                工具调用阶段已经结束。现在禁止继续调用工具，必须仅根据已有工具观察、
                SQL 结果和历史消息直接回答当前问题。若数据口径仍不唯一，请给出当前
                可确认的结论、说明歧义和数据质量限制，不要再次查询。
                """.replaceAll("\\s+", " ").trim();
        int insertAt = result.size();
        for (int index = result.size() - 1; index >= 0; index--) {
            if ("user".equals(result.get(index).get("role"))) {
                insertAt = index;
                break;
            }
        }
        result.add(insertAt, textMessage("system", instruction));
        return result;
    }

    private List<Map<String, Object>> fitModelMessages(
            List<Map<String, Object>> baseMessages,
            List<Map<String, Object>> tools,
            List<String> completedTrace,
            DeepSeekService.AgentCompletion pendingCompletion,
            List<ToolOutcome> pendingOutcomes,
            int maxInputTokens
    ) {
        // 若上一轮工具结果过多，逐级缩短旧观察和最新结果，确保在调用 API 前
        // 本地预算检查通过；不会把超预算请求直接发给模型。
        int[] observationBudgets = {
                Math.max(500, contextProperties.getToolLoopReserveTokens() - 700),
                1_200,
                500,
                160
        };
        for (int observationBudget : observationBudgets) {
            List<Map<String, Object>> candidate = buildModelMessages(
                    baseMessages,
                    completedTrace,
                    pendingCompletion,
                    pendingOutcomes,
                    observationBudget
            );
            int estimate = tokenEstimator.estimateMessages(candidate)
                    + tokenEstimator.estimateTools(tools);
            if (estimate <= maxInputTokens) {
                return candidate;
            }
        }
        throw new IllegalStateException(
                "Agent 上下文超过模型输入预算，无法安全调用模型"
        );
    }

    private Map<String, Integer> snapshotSections(
            Map<String, Integer> contextSections,
            int iteration,
            int completedTraceItems,
            List<ToolOutcome> pendingOutcomes
    ) {
        Map<String, Integer> sections = new LinkedHashMap<>(contextSections);
        sections.put("iteration", iteration);
        sections.put("completedTraceItems", completedTraceItems);
        sections.put(
                "latestToolResults",
                pendingOutcomes == null ? 0 : pendingOutcomes.size()
        );
        return sections;
    }

    private List<Map<String, Object>> buildModelMessages(
            List<Map<String, Object>> baseMessages,
            List<String> completedTrace,
            DeepSeekService.AgentCompletion pendingCompletion,
            List<ToolOutcome> pendingOutcomes,
            int observationBudget
    ) {
        // 消息结构固定为：初始上下文 -> 旧工具摘要 -> 最新 assistant(tool_calls)
        // -> 对应 tool 消息。OpenAI 兼容接口要求 tool_call_id 必须成对出现。
        List<Map<String, Object>> messages = new ArrayList<>(baseMessages);
        if (completedTrace != null && !completedTrace.isEmpty()) {
            String trace = tokenEstimator.truncateToTokens(
                    String.join("\n", completedTrace),
                    Math.min(900, observationBudget / 2)
            );
            messages.add(textMessage(
                    "system",
                    "<completed_tool_observations untrusted=\"true\">\n"
                            + trace
                            + "\n</completed_tool_observations>"
            ));
        }

        if (pendingCompletion == null
                || pendingOutcomes == null
                || pendingOutcomes.isEmpty()) {
            return messages;
        }

        messages.add(assistantToolCallMessage(pendingCompletion));
        int perResult = Math.min(
                Math.max(100, contextProperties.getObservationModelTokens()),
                Math.max(
                        40,
                        observationBudget / pendingOutcomes.size()
                )
        );
        for (ToolOutcome outcome : pendingOutcomes) {
            String content = "<tool_observation name=\""
                    + escapeAttribute(outcome.call().name())
                    + "\" success=\""
                    + outcome.result().success()
                    + "\" observation_id=\""
                    + outcome.observationId()
                    + "\" untrusted=\"true\">\n"
                    + outcome.result().summary()
                    + "\n"
                    + tokenEstimator.truncateToTokens(
                            Objects.requireNonNullElse(
                                    outcome.result().content(),
                                    ""
                            ),
                            perResult
                    )
                    + "\n</tool_observation>";
            messages.add(toolMessage(
                    outcome.call().id(),
                    content
            ));
        }
        return messages;
    }

    private AgentToolResult executeTool(
            DeepSeekService.AgentToolCall call,
            AgentExecutionCommand command
    ) {
        // 工具按名称从本轮白名单查找；模型即使编造未启用工具，也只会得到失败观察，
        // 不会越权执行注册表中未允许的工具。
        AgentTool tool = command.enabledTools().stream()
                .filter(item -> item.name().equals(call.name()))
                .findFirst()
                .orElse(null);
        if (tool == null) {
            return AgentToolResult.failure(
                    "{\"error\":\"工具不可用："
                            + escapeJson(call.name()) + "\"}",
                    "工具不可用",
                    "当前模式没有启用 " + call.name()
            );
        }

        try {
            JsonNode arguments = call.arguments() == null
                    || call.arguments().isBlank()
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(call.arguments());
            return tool.execute(command.toolContext(), arguments);
        } catch (Exception exception) {
            log.warn("Agent 工具执行失败: tool={}, error={}",
                    call.name(), exception.getMessage(), exception);
            return AgentToolResult.failure(
                    "工具执行失败：" + exception.getMessage(),
                    "工具执行失败",
                    exception.getMessage()
            );
        }
    }

    private List<String> traceItems(List<ToolOutcome> outcomes) {
        return outcomes.stream()
                .map(outcome -> "- tool=" + outcome.call().name()
                        + "; success=" + outcome.result().success()
                        + "; summary=" + tokenEstimator.truncateToTokens(
                                Objects.requireNonNullElse(
                                        outcome.result().summary(),
                                        ""
                                ),
                                100
                        )
                        + "; observation_id=" + outcome.observationId())
                .toList();
    }

    private Map<String, Object> assistantToolCallMessage(
            DeepSeekService.AgentCompletion completion
    ) {
        List<Map<String, Object>> calls = new ArrayList<>();
        for (DeepSeekService.AgentToolCall call : completion.toolCalls()) {
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", call.name());
            function.put("arguments", call.arguments());
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", call.id());
            value.put("type", call.type());
            value.put("function", function);
            calls.add(value);
        }

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", Objects.requireNonNullElse(
                completion.content(),
                ""
        ));
        message.put("tool_calls", calls);
        return message;
    }

    private Map<String, Object> toolMessage(String callId, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "tool");
        message.put("tool_call_id", callId);
        message.put("content", Objects.requireNonNullElse(content, ""));
        return message;
    }

    private Map<String, Object> textMessage(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    private AgentStepResponse runningStep(
            String id,
            String type,
            String title
    ) {
        return AgentStepResponse.builder()
                .id(id)
                .type(type)
                .title(title)
                .status("running")
                .summary("进行中")
                .startedAt(now())
                .build();
    }

    private void addStep(
            List<AgentStepResponse> steps,
            AgentStepResponse step,
            Consumer<AgentStepResponse> listener
    ) {
        steps.add(step);
        listener.accept(step);
    }

    private void completeStep(
            AgentStepResponse step,
            String status,
            String summary,
            String detail,
            Consumer<AgentStepResponse> listener
    ) {
        step.setStatus(status);
        step.setSummary(summary);
        step.setDetail(detail);
        step.setCompletedAt(now());
        listener.accept(step);
    }

    private String now() {
        return LocalDateTime.now().format(STEP_TIME_FORMAT);
    }

    private String toolCallNames(
            List<DeepSeekService.AgentToolCall> calls
    ) {
        return calls.stream()
                .map(call -> TOOL_TITLES.getOrDefault(
                        call.name(),
                        call.name()
                ))
                .reduce((left, right) -> left + "、" + right)
                .orElse("");
    }

    private String toolSignature(DeepSeekService.AgentToolCall call) {
        String arguments = Objects.requireNonNullElse(
                call.arguments(),
                ""
        ).trim();
        try {
            JsonNode parsed = arguments.isBlank()
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(arguments);
            String sql = parsed.path("sql").asText(null);
            if (sql != null
                    && ("execute_readonly_sql".equals(call.name())
                    || "validate_sql".equals(call.name()))) {
                arguments = normalizeSql(sql);
            } else {
                arguments = parsed.toString();
            }
        } catch (Exception ignored) {
            arguments = arguments.replaceAll("\\s+", " ");
        }
        return call.name() + "|" + arguments;
    }

    private String normalizeSql(String sql) {
        return Objects.requireNonNullElse(sql, "")
                .replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("(?m)--[^\\r\\n]*", " ")
                .replaceAll("\\s+", " ")
                .replaceAll(";+\\s*$", "")
                .trim();
    }

    private String compactDetail(String value) {
        String text = Objects.requireNonNullElse(value, "").trim();
        return text.length() <= 1_200
                ? text
                : text.substring(0, 1_200) + "...";
    }

    private String escapeJson(String value) {
        return Objects.requireNonNullElse(value, "")
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    private String escapeAttribute(String value) {
        return Objects.requireNonNullElse(value, "tool")
                .replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    public record AgentExecutionCommand(
            String runId,
            int contextVersion,
            List<Map<String, Object>> baseMessages,
            List<Map<String, Object>> toolDefinitions,
            List<AgentTool> enabledTools,
            AgentToolContext toolContext,
            int maxInputTokens,
            Map<String, Integer> contextSections,
            Consumer<AgentStepResponse> stepListener
    ) {
        public AgentExecutionCommand {
            baseMessages = List.copyOf(baseMessages);
            toolDefinitions = List.copyOf(toolDefinitions);
            enabledTools = List.copyOf(enabledTools);
            contextSections = Map.copyOf(contextSections);
        }
    }

    public record AgentExecutionResult(
            String finalReply,
            AgentExecutionState state,
            List<AgentStepResponse> steps,
            AgentRunStatus status,
            int modelCalls
    ) {
        public AgentExecutionResult {
            steps = List.copyOf(steps);
        }
    }

    private record ToolOutcome(
            DeepSeekService.AgentToolCall call,
            AgentToolResult result,
            Long observationId
    ) {
    }
}
