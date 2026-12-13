package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextBuilder;
import com.example.sqlagent.agent.context.AgentContextBundle;
import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentContextRequest;
import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.context.AgentContextStateService;
import com.example.sqlagent.agent.runtime.AgentExecutionPersistence;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import com.example.sqlagent.agent.runtime.AgentRunStatus;
import com.example.sqlagent.agent.tool.AgentExecutionState;
import com.example.sqlagent.agent.tool.AgentTool;
import com.example.sqlagent.agent.tool.AgentToolContext;
import com.example.sqlagent.agent.tool.AgentToolRegistry;
import com.example.sqlagent.attachment.AttachmentPayload;
import com.example.sqlagent.dto.AgentExecutionInfo;
import com.example.sqlagent.dto.AgentStepResponse;
import com.example.sqlagent.dto.ChatResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 一轮 Agent 请求的编排入口。
 *
 * <p>它把“聊天接口”和“模型工具循环”解耦：
 * ChatService 负责消息与附件，AgentRuntimeService 负责上下文版本、Run 生命周期、
 * 工具白名单和最终执行元数据；具体的模型多轮决策交给 AgentRunner。</p>
 */
@Service
public class AgentRuntimeService {
    private final AgentContextBuilder contextBuilder;
    private final AgentContextStateService contextStateService;
    private final AgentExecutionPersistence persistence;
    private final AgentRunRepository runRepository;
    private final AgentToolRegistry toolRegistry;
    private final AgentRunner agentRunner;
    private final AgentContextProperties contextProperties;
    private final DeepSeekService deepSeekService;
    private final ObjectMapper objectMapper;

    public AgentRuntimeService(
            AgentContextBuilder contextBuilder,
            AgentContextStateService contextStateService,
            AgentExecutionPersistence persistence,
            AgentRunRepository runRepository,
            AgentToolRegistry toolRegistry,
            AgentRunner agentRunner,
            AgentContextProperties contextProperties,
            DeepSeekService deepSeekService,
            ObjectMapper objectMapper
    ) {
        this.contextBuilder = contextBuilder;
        this.contextStateService = contextStateService;
        this.persistence = persistence;
        this.runRepository = runRepository;
        this.toolRegistry = toolRegistry;
        this.agentRunner = agentRunner;
        this.contextProperties = contextProperties;
        this.deepSeekService = deepSeekService;
        this.objectMapper = objectMapper;
    }

    public ChatResponse run(
            long userId,
            Long sessionId,
            Long currentUserMessageId,
            String userMessage,
            KnowledgeMode knowledgeMode,
            boolean useSqlAgent,
            Long dataSourceConfigId,
            List<AttachmentPayload> currentAttachments,
            Consumer<AgentStepResponse> stepListener
    ) {
        // 工具列表由当前请求模式决定：文档与 SQL 校验始终可用，
        // 数据源工具和知识库工具按本轮配置动态加入。
        boolean useKnowledgeBase = knowledgeMode != KnowledgeMode.OFF;
        List<AgentTool> enabledTools = enabledTools(
                useKnowledgeBase,
                dataSourceConfigId
        );
        List<Map<String, Object>> toolDefinitions = toolDefinitions(
                enabledTools
        );

        AgentContextState state = contextStateService.getOrCreate(
                userId,
                sessionId
        );
        // 上下文构建可能触发历史摘要；摘要成功后再分配本轮 contextVersion，
        // 避免摘要生成失败时留下没有 Run 的孤立版本号。
        AgentContextRequest contextRequest = new AgentContextRequest(
                userId,
                sessionId,
                currentUserMessageId,
                userMessage,
                useKnowledgeBase,
                useSqlAgent,
                dataSourceConfigId,
                currentAttachments,
                toolDefinitions
        );
        AgentContextBundle context = contextBuilder.build(
                contextRequest,
                state
        );
        state = contextStateService.beginContextVersion(state.getId());
        state = contextStateService.get(state.getId());

        AgentRun run = persistence.start(
                userId,
                sessionId,
                currentUserMessageId,
                state.getContextVersion(),
                state.getSummaryVersion(),
                userMessage,
                deepSeekService.modelName(),
                contextProperties.effectiveInputBudget(),
                context.estimatedInputTokens()
        );

        // AgentExecutionState 只属于本轮工具调用，用来收集 SQL、知识库结果等
        // 结构化输出；跨轮任务状态则由 Run 的 workingMemory 持久化。
        AgentExecutionState executionState = new AgentExecutionState();
        executionState.setKnowledgeStatus(useKnowledgeBase ? "NOT_USED" : "OFF");
        AgentToolContext toolContext = new AgentToolContext(
                userId,
                sessionId,
                currentUserMessageId,
                dataSourceConfigId,
                executionState
        );
        AgentRunner.AgentExecutionResult result;
        try {
            // AgentRunner 内部可能多次调用模型和工具，但持久化边界仍以当前 Run 为中心。
            result = agentRunner.execute(
                    new AgentRunner.AgentExecutionCommand(
                            run.getId(),
                            state.getContextVersion(),
                            context.messages(),
                            toolDefinitions,
                            enabledTools,
                            toolContext,
                            contextProperties.effectiveInputBudget(),
                            context.sectionTokens(),
                            stepListener,
                            knowledgeMode == KnowledgeMode.REQUIRED ? userMessage : null
                    )
            );
            persistence.complete(
                    run.getId(),
                    result.status(),
                    result.state(),
                    result.finalReply()
            );
        } catch (RuntimeException exception) {
            persistence.fail(run.getId(), exception);
            throw exception;
        }

        AgentRun completedRun = runRepository.findById(run.getId())
                .orElse(run);
        AgentExecutionInfo executionInfo = AgentExecutionInfo.builder()
                .runId(run.getId())
                .status(completedRun.getStatus().name())
                .contextVersion(completedRun.getContextVersion())
                .summaryVersion(completedRun.getSummaryVersion())
                .maxInputTokens(completedRun.getMaxInputTokens())
                .estimatedInputTokens(completedRun.getEstimatedInputTokens())
                .promptTokens(completedRun.getPromptTokens())
                .completionTokens(completedRun.getCompletionTokens())
                .totalTokens(completedRun.getTotalTokens())
                .modelCalls(result.modelCalls())
                .recentMessages(context.recentMessageCount())
                .summarizedMessages(context.summarizedMessageCount())
                .priorObservations(context.priorObservationCount())
                .contextTruncated(context.truncated())
                .build();

        AgentExecutionState finalState = result.state();
        return ChatResponse.builder()
                .reply(result.finalReply())
                .sqlGenerated(finalState.getSqlGenerated())
                .sqlResults(finalState.getSqlResults())
                .sqlExecutionSuccess(finalState.getSqlExecutionSuccess())
                .sqlErrorMessage(finalState.getSqlErrorMessage())
                .errorCode(finalState.getErrorCode())
                .fromKnowledgeBase(finalState.getFromKnowledgeBase())
                .knowledgeStatus(finalState.getKnowledgeStatus())
                .knowledgeFragments(finalState.getKnowledgeFragments())
                .knowledgeBaseContent(finalState.getKnowledgeBaseContent())
                .knowledgeBaseError(finalState.getKnowledgeBaseError())
                .agentSteps(result.steps())
                .agentExecution(executionInfo)
                .build();
    }

    public void attachAssistantMessage(String runId, Long messageId) {
        if (runId != null && messageId != null) {
            persistence.attachAssistantMessage(runId, messageId);
        }
    }

    private List<AgentTool> enabledTools(
            boolean useKnowledgeBase,
            Long dataSourceConfigId
    ) {
        // 白名单而不是黑名单：注册表新增工具时，必须显式加入这里才会暴露给模型。
        Set<String> enabledNames = new HashSet<>(Set.of(
                "list_session_documents",
                "get_session_document_manifest",
                "search_session_documents",
                "read_document_chunks",
                "validate_sql"
        ));
        if (dataSourceConfigId != null) {
            enabledNames.add("inspect_database_schema");
            enabledNames.add("execute_readonly_sql");
            enabledNames.add(DatabaseEvidence.READ);
        }
        if (useKnowledgeBase) {
            enabledNames.add("search_knowledge_base");
        }
        return toolRegistry.all().stream()
                .filter(tool -> enabledNames.contains(tool.name()))
                .toList();
    }

    private List<Map<String, Object>> toolDefinitions(
            List<AgentTool> tools
    ) {
        // OpenAI 兼容接口使用 function schema。description 和 parameters
        // 会直接影响模型是否选对工具，因此统一从 AgentTool 实现中生成。
        List<Map<String, Object>> definitions = new ArrayList<>();
        for (AgentTool tool : tools) {
            Map<String, Object> definition = new LinkedHashMap<>();
            definition.put("type", "function");
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", tool.name());
            function.put("description", tool.description());
            function.put("parameters", tool.parameters(objectMapper));
            definition.put("function", function);
            definitions.add(definition);
        }
        return definitions;
    }
}
