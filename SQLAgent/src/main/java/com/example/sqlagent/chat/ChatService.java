package com.example.sqlagent.chat;

import cn.dev33.satoken.stp.StpUtil;
import com.example.sqlagent.agent.AgentRuntimeService;
import com.example.sqlagent.agent.KnowledgeMode;
import com.example.sqlagent.analytics.UsageLedger;
import com.example.sqlagent.attachment.AttachmentService;
import com.example.sqlagent.attachment.ChatAttachment;
import com.example.sqlagent.dto.AgentStepResponse;
import com.example.sqlagent.dto.ChatRequest;
import com.example.sqlagent.dto.ChatResponse;
import com.example.sqlagent.dto.ChatMessageResponse;
import com.example.sqlagent.dto.AttachmentResponse;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ForbiddenException;
import com.example.sqlagent.error.NotFoundException;
import com.example.sqlagent.error.ValidationException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

@Service
public class ChatService {
    private static final Logger log =
            LoggerFactory.getLogger(ChatService.class);

    @Autowired
    private UsageLedger usageLedger;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private ChatSessionRepository chatSessionRepository;

    @Autowired
    private AgentRuntimeService agentRuntimeService;

    @Autowired
    private ChatResultCodec chatResultCodec;

    @Autowired
    private AttachmentService attachmentService;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 发送消息并获取回复
     */
    public ChatResponse sendMessage(ChatRequest request) {
        long userId = StpUtil.getLoginIdAsLong();
        return sendMessageForUser(userId, request, null);
    }

    public ChatResponse sendMessageForUser(
            long userId,
            ChatRequest request,
            Consumer<AgentStepResponse> stepListener
    ) {
        // 第一段：验证会话和请求，并把附件加载成“当前消息投影”。
        ChatSession session = requireOwnedSession(userId, request.getSessionId());
        KnowledgeMode mode = KnowledgeMode.resolve(session.isKnowledgeBaseDisabled(),
                request.getKnowledgeMode(), request.getUseKnowledgeBase());

        String message = request.getMessage() == null
                ? ""
                : request.getMessage().trim();
        List<Long> attachmentIds = request.getAttachmentIds() == null
                ? List.of()
                : request.getAttachmentIds().stream()
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();

        if (message.isBlank() && attachmentIds.isEmpty()) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "消息和附件不能同时为空"
            );
        }

        String prompt = message.isBlank()
                ? "请分析上传的附件，并说明关键信息。"
                : message;

        if (Boolean.TRUE.equals(request.getUseSqlAgent())
                && request.getDataSourceConfigId() == null) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "SQL Agent 模式必须选择数据源"
            );
        }

        AttachmentService.LoadedAttachments attachments =
                attachmentService.loadForAgentMessage(
                        userId,
                        request.getSessionId(),
                        attachmentIds
                );
        // 第二段：先保存用户消息与附件，使 Agent Run 的 user_message_id、
        // 当前消息排除逻辑和失败审计都有稳定依据。
        ChatMessage userMessage = new ChatMessage();
        userMessage.setUserId(userId);
        userMessage.setSessionId(request.getSessionId());
        userMessage.setContent(prompt);
        userMessage.setRole("user");
        userMessage = usageLedger.accept(userMessage, mode);
        try {
            ChatResponse response = completeAcceptedTurn(userId, request, stepListener, message, prompt, attachments, userMessage, mode);
            boolean incomplete = response.getAgentExecution() != null && "INCOMPLETE".equals(response.getAgentExecution().getStatus());
            usageLedger.endTurn(userMessage.getId(), incomplete ? "INCOMPLETE" : "COMPLETED");
            return response;
        } catch (RuntimeException failure) {
            usageLedger.endTurn(userMessage.getId(), "FAILED");
            throw failure;
        }
    }

    private ChatResponse completeAcceptedTurn(long userId, ChatRequest request, Consumer<AgentStepResponse> stepListener,
            String message, String prompt, AttachmentService.LoadedAttachments attachments, ChatMessage userMessage, KnowledgeMode mode) {
        attachmentService.attachToMessage(
                userId,
                attachments.entities(),
                userMessage.getId()
        );

        // 如果是该会话的第一条消息，自动更新会话标题
        if (chatMessageRepository.countInSession(userId, request.getSessionId()) == 1) {
            // 只有刚插入的这一条消息，说明是首条消息
            String titleSource = titleSource(message, attachments.entities());
            String title = titleSource.length() > 30
                    ? titleSource.substring(0, 30) + "..."
                    : titleSource;
            chatSessionRepository.title(userId, request.getSessionId(), title, java.time.LocalDateTime.now());
        }

        // 第三段：AgentRuntime 负责历史摘要、工具循环、上下文快照和 token 统计。
        ChatResponse response = agentRuntimeService.run(
                userId,
                request.getSessionId(),
                userMessage.getId(),
                prompt,
                mode,
                Boolean.TRUE.equals(request.getUseSqlAgent()),
                request.getDataSourceConfigId(),
                attachments.payloads(),
                stepListener
        );

        // 第四段：保存最终回答，并回填 agentRunId/contextVersion，形成消息到 Run 的可追踪链路。
        ChatMessage assistantMessage = new ChatMessage();
        assistantMessage.setUserId(userId);
        assistantMessage.setSessionId(request.getSessionId());
        assistantMessage.setContent(response.getReply());
        assistantMessage.setRole("assistant");
        assistantMessage.setSqlGenerated(response.getSqlGenerated());
        assistantMessage.setSqlResults(chatResultCodec.serialize(response.getSqlResults()));
        assistantMessage.setSqlSuccess(response.getSqlExecutionSuccess());
        assistantMessage.setFromKnowledgeBase(response.getFromKnowledgeBase());
        assistantMessage.setKnowledgeStatus(response.getKnowledgeStatus());
        assistantMessage.setKnowledgeFragments(response.getKnowledgeFragments());
        assistantMessage.setAgentTrace(serializeAgentSteps(
                response.getAgentSteps()
        ));
        if (response.getAgentExecution() != null) {
            assistantMessage.setAgentRunId(
                    response.getAgentExecution().getRunId()
            );
            assistantMessage.setAgentContextVersion(
                    response.getAgentExecution().getContextVersion()
            );
        }
        assistantMessage = chatMessageRepository.save(assistantMessage);
        if (response.getAgentExecution() != null) {
            try {
                agentRuntimeService.attachAssistantMessage(
                        response.getAgentExecution().getRunId(),
                        assistantMessage.getId()
                );
            } catch (RuntimeException exception) {
                log.warn(
                        "Agent Run 关联助手消息失败，聊天内容已保存: runId={}, messageId={}",
                        response.getAgentExecution().getRunId(),
                        assistantMessage.getId(),
                        exception
                );
            }
        }

        // 更新会话的更新时间
        chatSessionRepository.touch(userId, request.getSessionId(), java.time.LocalDateTime.now());

        return response;
    }

    /**
     * 获取会话历史
     */
    public List<ChatMessageResponse> getSessionHistory(Long sessionId) {
        long userId = StpUtil.getLoginIdAsLong();
        return getSessionHistoryForUser(userId, sessionId);
    }

    public List<ChatMessageResponse> getSessionHistoryForUser(
            long userId,
            Long sessionId
    ) {
        requireOwnedSession(userId, sessionId);

        List<ChatMessage> messages = chatMessageRepository
                .findByUserIdAndSessionIdOrderByCreateTimeAsc(userId, sessionId);
        Map<Long, List<AttachmentResponse>> attachments =
                attachmentService.responsesByMessage(
                        userId,
                        messages.stream()
                                .map(ChatMessage::getId)
                                .filter(Objects::nonNull)
                                .toList()
                );

        return messages
                .stream()
                .map(message -> toResponse(
                        message,
                        attachments.getOrDefault(message.getId(), List.of())
                ))
                .toList();
    }

    private ChatMessageResponse toResponse(
            ChatMessage message,
            List<AttachmentResponse> attachments
    ) {
        ChatResultCodec.DecodedSqlResults decoded =
                chatResultCodec.deserialize(message.getSqlResults());

        return ChatMessageResponse.builder()
                .id(message.getId())
                .sessionId(message.getSessionId())
                .role(message.getRole())
                .content(message.getContent())
                .sqlGenerated(message.getSqlGenerated())
                .sqlResults(decoded.rows())
                .sqlResultText(decoded.rawText())
                .sqlResultFormat(decoded.format())
                .sqlExecutionSuccess(message.getSqlSuccess())
                .fromKnowledgeBase(message.getFromKnowledgeBase())
                .knowledgeStatus(message.getKnowledgeStatus())
                .knowledgeFragments(message.getKnowledgeFragments())
                .attachments(attachments)
                .agentSteps(deserializeAgentSteps(message.getAgentTrace()))
                .agentRunId(message.getAgentRunId())
                .agentContextVersion(message.getAgentContextVersion())
                .createTime(message.getCreateTime())
                .build();
    }

    private String serializeAgentSteps(List<AgentStepResponse> steps) {
        if (steps == null || steps.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(steps);
        } catch (Exception exception) {
            log.warn(
                    "Agent 工作流序列化失败，最终回答仍将继续保存",
                    exception
            );
            return null;
        }
    }

    private List<AgentStepResponse> deserializeAgentSteps(String trace) {
        if (trace == null || trace.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(
                    trace,
                    new TypeReference<List<AgentStepResponse>>() {
                    }
            );
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private ChatSession requireOwnedSession(long userId, Long sessionId) {
        if (sessionId == null) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "会话 ID 不能为空"
            );
        }

        ChatSession session = chatSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.SESSION_NOT_FOUND,
                        "会话不存在"
                ));
        if (!Objects.equals(session.getUserId(), userId)) {
            throw new ForbiddenException(
                    ErrorCode.SESSION_ACCESS_DENIED,
                    "无权操作此会话"
            );
        }
        return session;
    }

    private String titleSource(String message, List<ChatAttachment> attachments) {
        if (message != null && !message.isBlank()) {
            return message;
        }
        if (attachments != null && !attachments.isEmpty()) {
            return attachments.get(0).getOriginalName();
        }
        return "新对话";
    }

}
