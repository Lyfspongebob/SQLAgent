package com.example.sqlagent.agent.context;

import com.example.sqlagent.attachment.AttachmentPayload;

import java.util.List;
import java.util.Map;

public record AgentContextRequest(
        long userId,
        Long sessionId,
        Long currentUserMessageId,
        String userMessage,
        boolean useKnowledgeBase,
        boolean useSqlAgent,
        Long dataSourceConfigId,
        List<AttachmentPayload> currentAttachments,
        List<Map<String, Object>> toolDefinitions
) {
    public AgentContextRequest {
        currentAttachments = currentAttachments == null
                ? List.of()
                : List.copyOf(currentAttachments);
        toolDefinitions = toolDefinitions == null
                ? List.of()
                : List.copyOf(toolDefinitions);
    }
}
