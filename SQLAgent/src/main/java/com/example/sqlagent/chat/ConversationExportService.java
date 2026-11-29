package com.example.sqlagent.chat;

import com.example.sqlagent.dto.AttachmentResponse;
import com.example.sqlagent.dto.ChatMessageResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConversationExportService {

    private final ChatSessionRepository chatSessionRepository;
    private final ChatService chatService;
    private final ObjectMapper objectMapper;

    public ConversationExportService(
            ChatSessionRepository chatSessionRepository,
            ChatService chatService,
            ObjectMapper objectMapper
    ) {
        this.chatSessionRepository = chatSessionRepository;
        this.chatService = chatService;
        this.objectMapper = objectMapper;
    }

    public byte[] export(long userId) {
        List<Map<String, Object>> conversations = chatSessionRepository
                .findByUserIdOrderByPinnedDescUpdateTimeDesc(userId)
                .stream()
                .map(session -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", session.getId());
                    item.put("title", session.getTitle());
                    item.put("pinned", session.getPinned());
                    item.put("createTime", formatTime(session.getCreateTime()));
                    item.put("updateTime", formatTime(session.getUpdateTime()));
                    item.put(
                            "messages",
                            chatService.getSessionHistoryForUser(
                                    userId,
                                    session.getId()
                            ).stream()
                                    .map(this::messageExport)
                                    .toList()
                    );
                    return item;
                })
                .toList();

        Map<String, Object> document = new LinkedHashMap<>();
        document.put("format", "sql-agent-conversation-export");
        document.put("version", 1);
        document.put("exportedAt", formatTime(LocalDateTime.now()));
        document.put("conversationCount", conversations.size());
        document.put("conversations", conversations);

        try {
            return objectMapper
                    .writerWithDefaultPrettyPrinter()
                    .writeValueAsBytes(document);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("生成历史对话导出文件失败", exception);
        }
    }

    private Map<String, Object> messageExport(ChatMessageResponse message) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", message.getId());
        item.put("sessionId", message.getSessionId());
        item.put("role", message.getRole());
        item.put("content", message.getContent());
        item.put("sqlGenerated", message.getSqlGenerated());
        item.put("sqlResults", message.getSqlResults());
        item.put("sqlResultText", message.getSqlResultText());
        item.put("sqlResultFormat", message.getSqlResultFormat());
        item.put("sqlExecutionSuccess", message.getSqlExecutionSuccess());
        item.put("fromKnowledgeBase", message.getFromKnowledgeBase());
        item.put("attachments", message.getAttachments() == null
                ? List.of()
                : message.getAttachments().stream()
                        .map(this::attachmentExport)
                        .toList());
        item.put("agentSteps", message.getAgentSteps());
        item.put("agentRunId", message.getAgentRunId());
        item.put("agentContextVersion", message.getAgentContextVersion());
        item.put("createTime", formatTime(message.getCreateTime()));
        return item;
    }

    private Map<String, Object> attachmentExport(AttachmentResponse attachment) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", attachment.getId());
        item.put("name", attachment.getName());
        item.put("contentType", attachment.getContentType());
        item.put("sizeBytes", attachment.getSizeBytes());
        item.put("kind", attachment.getKind());
        item.put("createTime", formatTime(attachment.getCreateTime()));
        return item;
    }

    private String formatTime(LocalDateTime value) {
        return value == null ? null : value.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
}
