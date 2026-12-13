package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.context.AgentContextStateService;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.context.ConversationSummaryService;
import com.example.sqlagent.chat.ChatMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConversationSummaryServiceTest {
    @Test
    void fallsBackToDeterministicSummaryWhenModelFails() {
        DeepSeekService deepSeekService = mock(DeepSeekService.class);
        AgentContextStateService stateService =
                mock(AgentContextStateService.class);
        AgentContextProperties properties = new AgentContextProperties();
        AgentTokenEstimator estimator = new AgentTokenEstimator(properties);

        when(deepSeekService.chat(
                anyLong(),
                org.mockito.ArgumentMatchers.<List<
                        java.util.Map<String, String>>>any(),
                org.mockito.ArgumentMatchers.anyDouble()
        )).thenThrow(new IllegalStateException("model unavailable"));

        AgentContextState state = new AgentContextState();
        state.setId(5L);
        state.setSessionId(9L);
        state.setSummaryCoveredMessageId(1L);
        state.setSummaryVersion(1);
        when(stateService.updateSummary(
                eq(5L),
                anyString(),
                eq(2L),
                anyInt()
        )).thenAnswer(invocation -> {
            state.setRollingSummary(invocation.getArgument(1));
            state.setSummaryCoveredMessageId(invocation.getArgument(2));
            return state;
        });

        ChatMessage message = new ChatMessage();
        message.setId(2L);
        message.setRole("user");
        message.setContent("请保留数据库只读约束");

        ConversationSummaryService service = new ConversationSummaryService(
                deepSeekService,
                stateService,
                properties,
                estimator
        );
        AgentContextState result = service.refresh(42L, state, List.of(message));

        assertThat(result.getRollingSummary())
                .contains("历史对话压缩")
                .contains("数据库只读约束");
        assertThat(result.getSummaryCoveredMessageId()).isEqualTo(2L);
    }
}
