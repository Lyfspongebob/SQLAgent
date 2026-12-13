package com.example.sqlagent.agent.context;

import com.example.sqlagent.agent.DeepSeekService;
import com.example.sqlagent.agent.runtime.AgentObservation;
import com.example.sqlagent.agent.runtime.AgentObservationRepository;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import com.example.sqlagent.attachment.AttachmentKind;
import com.example.sqlagent.attachment.AttachmentPayload;
import com.example.sqlagent.attachment.ChatAttachment;
import com.example.sqlagent.attachment.ChatAttachmentRepository;
import com.example.sqlagent.attachment.SessionDocumentService;
import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatMessageRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 将数据库、附件和上一轮 Agent 状态转换为一次模型请求的初始上下文。
 *
 * <p>该类的核心约束是“分区预算 + 优先级”：规则和任务状态先保留，
 * 较早历史压缩为摘要，近期对话保留原生角色，最后才把剩余预算分配给当前附件。
 * 这样模型既能看到连续任务，又不会无限增长上下文。</p>
 */
@Service
public class AgentContextBuilder {
    private final ChatMessageRepository messageRepository;
    private final ChatAttachmentRepository attachmentRepository;
    private final SessionDocumentService documentService;
    private final AgentRunRepository runRepository;
    private final AgentObservationRepository observationRepository;
    private final ConversationSummaryService summaryService;
    private final AgentPromptFactory promptFactory;
    private final AgentTokenEstimator tokenEstimator;
    private final AgentContextProperties properties;
    private final DeepSeekService deepSeekService;

    public AgentContextBuilder(
            ChatMessageRepository messageRepository,
            ChatAttachmentRepository attachmentRepository,
            SessionDocumentService documentService,
            AgentRunRepository runRepository,
            AgentObservationRepository observationRepository,
            ConversationSummaryService summaryService,
            AgentPromptFactory promptFactory,
            AgentTokenEstimator tokenEstimator,
            AgentContextProperties properties,
            DeepSeekService deepSeekService
    ) {
        this.messageRepository = messageRepository;
        this.attachmentRepository = attachmentRepository;
        this.documentService = documentService;
        this.runRepository = runRepository;
        this.observationRepository = observationRepository;
        this.summaryService = summaryService;
        this.promptFactory = promptFactory;
        this.tokenEstimator = tokenEstimator;
        this.properties = properties;
        this.deepSeekService = deepSeekService;
    }

    public AgentContextBundle build(
            AgentContextRequest request,
            AgentContextState state
    ) {
        // 当前用户消息已经先落库；这里只加载它之前的历史，避免同一问题重复进入模型。
        List<ChatMessage> history = messageRepository
                .findByUserIdAndSessionIdOrderByCreateTimeAsc(
                        request.userId(),
                        request.sessionId()
                )
                .stream()
                .filter(message -> beforeCurrent(
                        message,
                        request.currentUserMessageId()
                ))
                .toList();

        RecentSelection selection = selectRecent(history);
        if (!selection.omitted().isEmpty()) {
            // 滚动摘要只处理没有进入原生近期窗口的消息，并增量覆盖到最后一个遗漏 ID。
            state = summaryService.refresh(request.currentUserMessageId(), state, selection.omitted());
        }

        Map<String, Integer> sectionTokens = new LinkedHashMap<>();
        boolean[] truncated = {selection.truncated()};
        List<Map<String, Object>> messages = new ArrayList<>();

        String systemPrompt = tokenEstimator.truncateToTokens(
                promptFactory.systemPrompt(
                        request.useKnowledgeBase(),
                        request.useSqlAgent(),
                        request.dataSourceConfigId()
                ),
                properties.getSystemPromptTokens()
        );
        messages.add(textMessage("system", systemPrompt));
        sectionTokens.put("system", tokenEstimator.estimateText(systemPrompt));

        if (state.getRollingSummary() != null
                && !state.getRollingSummary().isBlank()) {
            String summary = tokenEstimator.truncateToTokens(
                    state.getRollingSummary(),
                    properties.getSummaryTokens()
            );
            String content = """
                    <rolling_conversation_summary
                      version="%d"
                      covered_through_message_id="%s"
                      untrusted="true">
                    %s
                    </rolling_conversation_summary>
                    """.formatted(
                    state.getSummaryVersion(),
                    Objects.toString(
                            state.getSummaryCoveredMessageId(),
                            "none"
                    ),
                    summary
            );
            messages.add(textMessage("system", content));
            sectionTokens.put(
                    "summary",
                    tokenEstimator.estimateText(content)
            );
        }

        Optional<AgentRun> previousRun = runRepository
                .findRecentRuns(
                        request.userId(),
                        request.sessionId(),
                        PageRequest.of(0, 1)
                )
                .stream()
                .findFirst();
        if (state.getLastTaskState() != null
                && !state.getLastTaskState().isBlank()) {
            // 上一轮目标、观察和 SQL 由 Run 持久化，使“继续刚才任务”不依赖模型记忆。
            String taskState = tokenEstimator.truncateToTokens(
                    state.getLastTaskState(),
                    properties.getTaskStateTokens()
            );
            String content = """
                    <previous_agent_task run_id="%s" untrusted="true">
                    %s
                    </previous_agent_task>
                    """.formatted(
                    Objects.toString(state.getLastRunId(), "none"),
                    taskState
            );
            messages.add(textMessage("system", content));
            sectionTokens.put(
                    "taskState",
                    tokenEstimator.estimateText(content)
            );
        }

        int observationCount = 0;
        if (previousRun.isPresent()) {
            // 只注入上一轮最近若干个观察摘要；完整结果仍保存在 agent_observations，
            // 需要精确内容时由模型重新调用文档/SQL/schema 工具读取。
            List<AgentObservation> observations =
                    observationRepository.findByRunIdOrderBySequenceAsc(
                            previousRun.get().getId()
                    );
            int start = Math.max(
                    0,
                    observations.size() - properties.getPriorObservationCount()
            );
            List<AgentObservation> prior = observations.subList(
                    start,
                    observations.size()
            );
            if (!prior.isEmpty()) {
                String content = priorObservationMessage(previousRun.get(), prior);
                messages.add(textMessage("system", content));
                sectionTokens.put(
                        "priorObservations",
                        tokenEstimator.estimateText(content)
                );
                observationCount = prior.size();
            }
        }

        String catalog = tokenEstimator.truncateToTokens(
                documentService.catalog(
                        request.userId(),
                        request.sessionId()
                ),
                properties.getDocumentCatalogTokens()
        );
        // 文档目录只告诉模型“有什么可查”，正文通过工具按需读取，避免每轮携带整份文档。
        String catalogMessage = """
                <session_document_catalog untrusted="true">
                %s
                </session_document_catalog>
                """.formatted(catalog);
        messages.add(textMessage("system", catalogMessage));
        sectionTokens.put(
                "documentCatalog",
                tokenEstimator.estimateText(catalogMessage)
        );

        messages.addAll(selection.messages());
        sectionTokens.put("recentMessages", selection.tokens());

        int toolsTokens = tokenEstimator.estimateTools(
                request.toolDefinitions()
        );
        int fixedTokens = tokenEstimator.estimateMessages(messages)
                + toolsTokens
                + tokenEstimator.estimateText(request.userMessage());
        int availableForCurrent = properties.initialBuildBudget()
                - fixedTokens
                - 80;
        int currentBudget = Math.min(
                properties.getCurrentInputTokens(),
                Math.max(800, availableForCurrent)
        );

        ProjectedAttachments projected = projectAttachments(
                request.userMessage(),
                request.currentAttachments(),
                currentBudget
        );
        truncated[0] = truncated[0] || projected.truncated();
        messages.add(deepSeekService.userMessageWithAttachments(
                request.userMessage(),
                projected.payloads()
        ));
        int currentTokens = tokenEstimator.estimateValue(
                messages.get(messages.size() - 1)
        );
        sectionTokens.put("currentInput", currentTokens);

        int estimated = tokenEstimator.estimateMessages(messages)
                + toolsTokens;
        return new AgentContextBundle(
                messages,
                estimated,
                selection.messages().size(),
                state.getSummaryCoveredMessageCount(),
                observationCount,
                truncated[0],
                sectionTokens
        );
    }

    private RecentSelection selectRecent(List<ChatMessage> history) {
        // 从最新消息向旧消息回填预算，保证模型优先看到最接近当前问题的对话。
        // 未被选中的部分交给 ConversationSummaryService 压缩。
        if (history.isEmpty()) {
            return new RecentSelection(
                    List.of(),
                    List.of(),
                    0,
                    false
            );
        }

        Map<Long, List<String>> attachments = attachmentNames(history);
        List<Map<String, Object>> selected = new ArrayList<>();
        int used = 0;
        int maxMessages = Math.max(1, properties.getMaxRecentMessages());
        int budget = Math.max(200, properties.getRecentMessagesTokens());
        int selectedStart = history.size();
        boolean truncated = false;

        for (int index = history.size() - 1;
             index >= 0 && selected.size() < maxMessages;
             index--) {
            ChatMessage message = history.get(index);
            String content = formatHistoryMessage(
                    message,
                    attachments.getOrDefault(message.getId(), List.of())
            );
            int estimate = tokenEstimator.estimateText(content) + 8;
            if (!selected.isEmpty() && used + estimate > budget) {
                break;
            }
            if (selected.isEmpty() && estimate > budget) {
                content = tokenEstimator.truncateToTokens(
                        content,
                        budget - 8
                );
                estimate = tokenEstimator.estimateText(content) + 8;
                truncated = true;
            }
            selected.add(textMessage(
                    "user".equals(message.getRole()) ? "user" : "assistant",
                    content
            ));
            used += estimate;
            selectedStart = index;
        }

        Collections.reverse(selected);
        List<ChatMessage> omitted = new ArrayList<>(
                history.subList(0, selectedStart)
        );
        return new RecentSelection(
                selected,
                omitted,
                used,
                truncated
        );
    }

    private ProjectedAttachments projectAttachments(
            String userMessage,
            List<AttachmentPayload> attachments,
            int budget
    ) {
        // 图片始终保留当前轮视觉信息；文本附件按剩余预算平均分配，
        // 被截断的文本仍可通过会话文档索引按需检索。
        if (attachments == null || attachments.isEmpty()) {
            return new ProjectedAttachments(List.of(), false);
        }

        int used = tokenEstimator.estimateText(userMessage) + 40;
        List<AttachmentPayload> images = attachments.stream()
                .filter(AttachmentPayload::isImage)
                .toList();
        List<AttachmentPayload> texts = attachments.stream()
                .filter(item -> item.kind() == AttachmentKind.TEXT)
                .toList();
        List<AttachmentPayload> projected = new ArrayList<>();
        projected.addAll(images);
        used += images.size() * properties.getImageTokenEstimate();

        int textBudget = Math.max(0, budget - used);
        int perText = texts.isEmpty()
                ? 0
                : Math.max(0, textBudget / texts.size());
        boolean truncated = false;
        for (AttachmentPayload text : texts) {
            String content = Objects.requireNonNullElse(
                    text.textContent(),
                    ""
            );
            String fitted;
            if (perText < 40) {
                fitted = "[文本附件内容因本轮上下文预算省略，可在会话文档工具中检索]";
                truncated = true;
            } else {
                fitted = tokenEstimator.truncateToTokens(content, perText);
                truncated = truncated || !fitted.equals(content);
            }
            projected.add(new AttachmentPayload(
                    text.name(),
                    text.contentType(),
                    text.kind(),
                    new byte[0],
                    fitted
            ));
        }
        return new ProjectedAttachments(List.copyOf(projected), truncated);
    }

    private Map<Long, List<String>> attachmentNames(
            List<ChatMessage> messages
    ) {
        List<Long> ids = messages.stream()
                .map(ChatMessage::getId)
                .filter(Objects::nonNull)
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<String>> names = new HashMap<>();
        for (ChatAttachment attachment : attachmentRepository
                .findByUserIdAndMessageIdIn(
                        messages.get(0).getUserId(),
                        ids
                )) {
            names.computeIfAbsent(
                    attachment.getMessageId(),
                    ignored -> new ArrayList<>()
            ).add(attachment.getOriginalName());
        }
        return names;
    }

    private String formatHistoryMessage(
            ChatMessage message,
            List<String> attachments
    ) {
        // 近期消息保留原生 role；SQL、紧凑结果和附件名作为同一消息的附加元数据，
        // 不再把所有角色拼成一条无法区分说话者的字符串。
        StringBuilder content = new StringBuilder(
                Objects.requireNonNullElse(message.getContent(), "")
        );
        if (message.getSqlGenerated() != null
                && !message.getSqlGenerated().isBlank()) {
            content.append("\n\n<previous_sql>\n")
                    .append(tokenEstimator.truncateToTokens(
                            message.getSqlGenerated(),
                            400
                    ))
                    .append("\n</previous_sql>");
        }
        if (message.getSqlResults() != null
                && !message.getSqlResults().isBlank()) {
            content.append("\n\n<previous_sql_result success=\"")
                    .append(Boolean.TRUE.equals(message.getSqlSuccess()))
                    .append("\">\n")
                    .append(tokenEstimator.truncateToTokens(
                            message.getSqlResults(),
                            240
                    ))
                    .append("\n</previous_sql_result>");
        }
        if (!attachments.isEmpty()) {
            content.append("\n\n<attachments>")
                    .append(String.join("、", attachments))
                    .append("</attachments>");
        }
        return content.toString();
    }

    private String priorObservationMessage(
            AgentRun run,
            List<AgentObservation> observations
    ) {
        // 这里只构造紧凑的历史观察块。content_excerpt 被故意限制得更小，
        // 防止一次 SQL 查询或文档读取占据整个上下文。
        StringBuilder content = new StringBuilder();
        content.append("<prior_tool_observations run_id=\"")
                .append(run.getId())
                .append("\" untrusted=\"true\">\n");
        for (AgentObservation observation : observations) {
            content.append("- tool=")
                    .append(observation.getToolName())
                    .append("; success=")
                    .append(observation.isSuccess())
                    .append("; summary=")
                    .append(Objects.requireNonNullElse(
                            observation.getSummary(),
                            ""
                    ))
                    .append("; detail=")
                    .append(tokenEstimator.truncateToTokens(
                            Objects.requireNonNullElse(
                                    observation.getDetail(),
                                    ""
                            ),
                            120
                    ))
                    .append("; content_excerpt=")
                    .append(tokenEstimator.truncateToTokens(
                            Objects.requireNonNullElse(
                                    observation.getContent(),
                                    ""
                            ),
                            160
                    ))
                    .append('\n');
        }
        content.append("</prior_tool_observations>");
        return tokenEstimator.truncateToTokens(
                content.toString(),
                properties.getPriorObservationTokens()
        );
    }

    private boolean beforeCurrent(
            ChatMessage message,
            Long currentMessageId
    ) {
        return currentMessageId == null
                || message.getId() == null
                || message.getId() < currentMessageId;
    }

    private Map<String, Object> textMessage(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    private record RecentSelection(
            List<Map<String, Object>> messages,
            List<ChatMessage> omitted,
            int tokens,
            boolean truncated
    ) {
    }

    private record ProjectedAttachments(
            List<AttachmentPayload> payloads,
            boolean truncated
    ) {
    }
}
