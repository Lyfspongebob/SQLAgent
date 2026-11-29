package com.example.sqlagent.agent.runtime;

import com.example.sqlagent.agent.DeepSeekService;
import com.example.sqlagent.agent.context.AgentContextStateService;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.tool.AgentExecutionState;
import com.example.sqlagent.agent.tool.AgentToolResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Agent 运行时审计与恢复状态的持久化边界。
 *
 * <p>模型调用本身不放在数据库事务中；每一步完成后立即独立落库，
 * 因此即使后续模型或工具失败，已经发生的决策、token 用量和工具观察仍可审计。</p>
 */
@Service
public class AgentExecutionPersistence {
    private static final Logger log =
            LoggerFactory.getLogger(AgentExecutionPersistence.class);

    private final AgentRunRepository runRepository;
    private final AgentObservationRepository observationRepository;
    private final AgentContextSnapshotRepository snapshotRepository;
    private final AgentContextStateService contextStateService;
    private final AgentTokenEstimator tokenEstimator;
    private final ObjectMapper objectMapper;

    public AgentExecutionPersistence(
            AgentRunRepository runRepository,
            AgentObservationRepository observationRepository,
            AgentContextSnapshotRepository snapshotRepository,
            AgentContextStateService contextStateService,
            AgentTokenEstimator tokenEstimator,
            ObjectMapper objectMapper
    ) {
        this.runRepository = runRepository;
        this.observationRepository = observationRepository;
        this.snapshotRepository = snapshotRepository;
        this.contextStateService = contextStateService;
        this.tokenEstimator = tokenEstimator;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AgentRun start(
            Long userId,
            Long sessionId,
            Long userMessageId,
            int contextVersion,
            int summaryVersion,
            String objective,
            String model,
            int maxInputTokens,
            int estimatedInputTokens
    ) {
        // Run ID 使用 UUID，而不是数据库自增 ID，便于日志、快照和助手消息稳定关联。
        AgentRun run = new AgentRun();
        run.setId(UUID.randomUUID().toString());
        run.setUserId(userId);
        run.setSessionId(sessionId);
        run.setUserMessageId(userMessageId);
        run.setContextVersion(contextVersion);
        run.setSummaryVersion(summaryVersion);
        run.setStatus(AgentRunStatus.RUNNING);
        run.setObjective(objective);
        run.setModel(model);
        run.setMaxInputTokens(maxInputTokens);
        run.setEstimatedInputTokens(estimatedInputTokens);
        run.setStartedAt(LocalDateTime.now());
        run.setWorkingMemory(write(Map.of(
                "objective", objective,
                "status", "RUNNING"
        )));
        return runRepository.save(run);
    }

    @Transactional
    public void recordDecision(
            String runId,
            int iteration,
            List<DeepSeekService.AgentToolCall> calls
    ) {
        // planTrace 只记录可审计的决策序列（本轮调用哪些工具），不保存模型隐藏思维过程。
        AgentRun run = require(runId);
        run.setStepCount(run.getStepCount() + 1);
        ArrayNode trace = planTrace(run.getPlanTrace());
        ObjectNode entry = trace.addObject();
        entry.put("iteration", iteration);
        entry.put("type", calls == null || calls.isEmpty()
                ? "final"
                : "tool_calls");
        ArrayNode names = entry.putArray("tools");
        if (calls != null) {
            calls.forEach(call -> names.add(call.name()));
        }
        run.setPlanTrace(write(trace));
        refreshWorkingMemory(run, null, null);
        runRepository.save(run);
    }

    @Transactional
    public AgentObservation recordObservation(
            String runId,
            int iteration,
            int sequence,
            DeepSeekService.AgentToolCall call,
            AgentToolResult result
    ) {
        // content 保存完整工具结果；模型后续只会收到摘要和 observationId，
        // 需要精确内容时可凭 ID 再次读取或重新执行只读工具。
        AgentObservation observation = new AgentObservation();
        observation.setRunId(runId);
        observation.setIteration(iteration);
        observation.setSequence(sequence);
        observation.setToolCallId(call.id());
        observation.setToolName(call.name());
        observation.setArgumentsJson(call.arguments());
        observation.setSuccess(result.success());
        observation.setSummary(result.summary());
        observation.setDetail(result.detail());
        observation.setContent(result.content());
        observation.setContentChars(
                result.content() == null ? 0 : result.content().length()
        );
        observation.setEstimatedTokens(
                tokenEstimator.estimateText(result.content())
        );
        observation.setCreateTime(LocalDateTime.now());
        AgentObservation saved = observationRepository.save(observation);

        AgentRun run = require(runId);
        refreshWorkingMemory(run, null, null);
        runRepository.save(run);
        return saved;
    }

    @Transactional
    public Long captureContext(
            String runId,
            int iteration,
            int contextVersion,
            String model,
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            int estimatedInputTokens,
            Map<String, Integer> sections
    ) {
        // 快照保存发送给模型的脱敏消息和工具定义，requestHash 用于比较两次请求是否一致。
        // 图片 Base64 在 sanitize 中替换为占位符，避免数据库重复存大对象。
        AgentContextSnapshot snapshot = new AgentContextSnapshot();
        snapshot.setRunId(runId);
        snapshot.setIteration(iteration);
        snapshot.setContextVersion(contextVersion);
        snapshot.setModel(model);
        snapshot.setEstimatedInputTokens(estimatedInputTokens);
        snapshot.setMessageCount(messages.size());
        snapshot.setMessagesJson(write(sanitize(messages)));
        snapshot.setToolsJson(write(sanitize(tools)));
        snapshot.setSectionsJson(write(sections));
        snapshot.setRequestHash(hash(
                snapshot.getMessagesJson()
                        + "\n"
                        + snapshot.getToolsJson()
        ));
        snapshot.setCreateTime(LocalDateTime.now());
        AgentContextSnapshot saved = snapshotRepository.save(snapshot);

        AgentRun run = require(runId);
        run.setEstimatedInputTokens(Math.max(
                run.getEstimatedInputTokens(),
                estimatedInputTokens
        ));
        runRepository.save(run);
        return saved.getId();
    }

    @Transactional
    public void recordUsage(
            Long snapshotId,
            String runId,
            DeepSeekService.TokenUsage usage,
            int estimatedPromptTokens,
            int estimatedCompletionTokens
    ) {
        // API 返回 usage 时记录真实值；测试模型或兼容服务未返回 usage 时使用本地估算，
        // 两种口径通过 Run 与 Snapshot 字段保持可追踪。
        DeepSeekService.TokenUsage safeUsage = usage == null
                ? DeepSeekService.TokenUsage.empty()
                : usage;
        int promptTokens = safeUsage.promptTokens() > 0
                ? safeUsage.promptTokens()
                : estimatedPromptTokens;
        int completionTokens = safeUsage.completionTokens() > 0
                ? safeUsage.completionTokens()
                : estimatedCompletionTokens;
        int total = safeUsage.totalTokens() > 0
                ? safeUsage.totalTokens()
                : promptTokens + completionTokens;

        AgentRun run = require(runId);
        run.setPromptTokens(run.getPromptTokens() + promptTokens);
        run.setCompletionTokens(
                run.getCompletionTokens() + completionTokens
        );
        run.setTotalTokens(run.getTotalTokens() + total);
        runRepository.save(run);

        if (snapshotId == null) {
            return;
        }
        snapshotRepository.findById(snapshotId).ifPresent(snapshot -> {
            snapshot.setActualPromptTokens(promptTokens);
            snapshot.setActualCompletionTokens(completionTokens);
            snapshotRepository.save(snapshot);
        });
    }

    @Transactional
    public void complete(
            String runId,
            AgentRunStatus status,
            AgentExecutionState state,
            String finalReply
    ) {
        // 结束时同时更新 Run、计划/工作记忆和会话级 lastTaskState，
        // 让下一轮 Agent 能在不重放全部工具消息的情况下继续任务。
        AgentRun run = require(runId);
        run.setStatus(status);
        run.setCompletedAt(LocalDateTime.now());
        refreshWorkingMemory(run, finalReply, state);
        runRepository.save(run);
        contextStateService.updateLastRun(
                contextStateService.getOrCreate(
                        run.getUserId(),
                        run.getSessionId()
                ).getId(),
                run.getId(),
                run.getWorkingMemory(),
                run.getCompletedAt()
        );
    }

    @Transactional
    public void fail(String runId, Throwable exception) {
        // 失败也保存工作记忆，下一轮可以看到失败原因并决定是否重试。
        AgentRun run = runRepository.findById(runId).orElse(null);
        if (run == null) {
            return;
        }
        run.setStatus(AgentRunStatus.FAILED);
        run.setCompletedAt(LocalDateTime.now());
        run.setErrorMessage(exception == null
                ? "未知错误"
                : Objects.requireNonNullElse(
                        exception.getMessage(),
                        exception.getClass().getSimpleName()
                ));
        refreshWorkingMemory(run, null, null);
        runRepository.save(run);
        contextStateService.updateLastRun(
                contextStateService.getOrCreate(
                        run.getUserId(),
                        run.getSessionId()
                ).getId(),
                run.getId(),
                run.getWorkingMemory(),
                run.getCompletedAt()
        );
    }

    @Transactional
    public void attachAssistantMessage(String runId, Long messageId) {
        runRepository.findById(runId).ifPresent(run -> {
            run.setAssistantMessageId(messageId);
            runRepository.save(run);
        });
    }

    private AgentRun require(String runId) {
        return runRepository.findById(runId)
                .orElseThrow(() -> new IllegalStateException(
                        "Agent 运行记录不存在: " + runId
                ));
    }

    private void refreshWorkingMemory(
            AgentRun run,
            String finalReply,
            AgentExecutionState state
    ) {
        // 工作记忆是跨轮可读的“压缩任务状态”：目标、成功观察、失败观察、
        // 最后 SQL/错误和最终回答摘要。完整原始数据仍分别在 observation 和消息表中。
        List<AgentObservation> observations =
                observationRepository.findByRunIdOrderBySequenceAsc(run.getId());
        int start = Math.max(0, observations.size() - 12);
        List<Map<String, Object>> completed = new ArrayList<>();
        List<Map<String, Object>> failures = new ArrayList<>();
        for (AgentObservation observation : observations.subList(
                start,
                observations.size()
        )) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("tool", observation.getToolName());
            item.put("summary", observation.getSummary());
            item.put("observationId", observation.getId());
            item.put("iteration", observation.getIteration());
            if (observation.isSuccess()) {
                completed.add(item);
            } else {
                failures.add(item);
            }
        }

        Map<String, Object> memory = new LinkedHashMap<>();
        memory.put("objective", run.getObjective());
        memory.put("status", run.getStatus());
        memory.put("completedObservations", completed);
        memory.put("failedObservations", failures);
        memory.put("lastSql", state == null
                ? null
                : state.getSqlGenerated());
        memory.put("lastError", state == null
                ? run.getErrorMessage()
                : state.getSqlErrorMessage());
        memory.put("finalReplyExcerpt", finalReply == null
                ? null
                : tokenEstimator.truncateToTokens(finalReply, 180));
        run.setWorkingMemory(write(memory));
    }

    private ArrayNode planTrace(String current) {
        if (current == null || current.isBlank()) {
            return objectMapper.createArrayNode();
        }
        try {
            JsonNode parsed = objectMapper.readTree(current);
            return parsed.isArray()
                    ? (ArrayNode) parsed
                    : objectMapper.createArrayNode();
        } catch (Exception ignored) {
            return objectMapper.createArrayNode();
        }
    }

    private Object sanitize(Object value) {
        JsonNode node = objectMapper.valueToTree(value);
        return sanitizeNode(node);
    }

    private JsonNode sanitizeNode(JsonNode node) {
        if (node == null) {
            return objectMapper.nullNode();
        }
        if (node.isArray()) {
            ArrayNode array = objectMapper.createArrayNode();
            node.forEach(item -> array.add(sanitizeNode(item)));
            return array;
        }
        if (node.isObject()) {
            ObjectNode object = objectMapper.createObjectNode();
            if ("image_url".equals(node.path("type").asText())) {
                object.put("type", "text");
                object.put(
                        "text",
                        "[图片已从上下文快照脱敏，原附件仍保存在会话中]"
                );
                return object;
            }
            node.properties().forEach(entry -> {
                if ("url".equals(entry.getKey())
                        && entry.getValue().asText()
                                .startsWith("data:image/")) {
                    object.put(
                            entry.getKey(),
                            "[image-data-omitted]"
                    );
                } else {
                    object.set(
                            entry.getKey(),
                            sanitizeNode(entry.getValue())
                    );
                }
            });
            return object;
        }
        return node;
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            log.warn("Agent 上下文序列化失败", exception);
            return "{}";
        }
    }

    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            return null;
        }
    }

}
