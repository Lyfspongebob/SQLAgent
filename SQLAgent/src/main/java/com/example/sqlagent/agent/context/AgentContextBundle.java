package com.example.sqlagent.agent.context;

import java.util.List;
import java.util.Map;

public record AgentContextBundle(
        List<Map<String, Object>> messages,
        int estimatedInputTokens,
        int recentMessageCount,
        int summarizedMessageCount,
        int priorObservationCount,
        boolean truncated,
        Map<String, Integer> sectionTokens
) {
    public AgentContextBundle {
        messages = List.copyOf(messages);
        sectionTokens = Map.copyOf(sectionTokens);
    }
}
