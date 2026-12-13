package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextBuilder;
import com.example.sqlagent.agent.context.AgentContextBundle;
import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentContextRequest;
import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.context.AgentPromptFactory;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.context.ConversationSummaryService;
import com.example.sqlagent.agent.runtime.AgentObservationRepository;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import com.example.sqlagent.attachment.ChatAttachmentRepository;
import com.example.sqlagent.attachment.SessionDocumentService;
import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatMessageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentContextBuilderTest {
    @Test
    void buildsNativeRecentMessagesAndSummarizesOlderHistory() {
        ChatMessageRepository messageRepository =
                mock(ChatMessageRepository.class);
        ChatAttachmentRepository attachmentRepository =
                mock(ChatAttachmentRepository.class);
        SessionDocumentService documentService =
                mock(SessionDocumentService.class);
        AgentRunRepository runRepository = mock(AgentRunRepository.class);
        AgentObservationRepository observationRepository =
                mock(AgentObservationRepository.class);
        ConversationSummaryService summaryService =
                mock(ConversationSummaryService.class);
        DeepSeekService deepSeekService = mock(DeepSeekService.class);

        AgentContextProperties properties = new AgentContextProperties();
        properties.setMaxRecentMessages(4);
        properties.setRecentMessagesTokens(500);
        AgentTokenEstimator estimator = new AgentTokenEstimator(properties);
        List<ChatMessage> history = new ArrayList<>();
        for (long id = 1; id <= 8; id++) {
            ChatMessage message = new ChatMessage();
            message.setId(id);
            message.setUserId(7L);
            message.setSessionId(20L);
            message.setRole(id % 2 == 0 ? "assistant" : "user");
            message.setContent("历史消息 " + id);
            message.setCreateTime(LocalDateTime.now().plusSeconds(id));
            history.add(message);
        }
        history.get(7).setSqlGenerated("SELECT * FROM users");
        history.get(7).setSqlResults("{\"rows\":[{\"id\":1}]}");
        history.get(7).setSqlSuccess(true);
        when(messageRepository
                .findByUserIdAndSessionIdOrderByCreateTimeAsc(7L, 20L))
                .thenReturn(history);
        when(attachmentRepository.findByUserIdAndMessageIdIn(
                anyLong(),
                anyCollection()
        )).thenReturn(List.of());
        when(documentService.catalog(7L, 20L))
                .thenReturn("- attachment_id=1，PDF，手册.pdf");
        when(runRepository.findRecentRuns(
                eq(7L),
                eq(20L),
                any(Pageable.class)
        )).thenReturn(List.of());
        when(deepSeekService.userMessageWithAttachments(
                anyString(),
                anyList()
        )).thenAnswer(invocation -> Map.of(
                "role", "user",
                "content", invocation.getArgument(0)
        ));

        AgentContextState state = new AgentContextState();
        state.setId(3L);
        state.setUserId(7L);
        state.setSessionId(20L);
        state.setContextVersion(2);
        state.setSummaryVersion(1);
        when(summaryService.refresh(org.mockito.ArgumentMatchers.anyLong(), any(), anyList())).thenReturn(state);

        AgentContextBuilder builder = new AgentContextBuilder(
                messageRepository,
                attachmentRepository,
                documentService,
                runRepository,
                observationRepository,
                summaryService,
                new AgentPromptFactory(),
                estimator,
                properties,
                deepSeekService
        );

        AgentContextBundle bundle = builder.build(
                new AgentContextRequest(
                        7L,
                        20L,
                        100L,
                        "继续分析刚才的文档",
                        false,
                        false,
                        null,
                        List.of(),
                        List.of()
                ),
                state
        );

        assertThat(bundle.recentMessageCount()).isEqualTo(4);
        assertThat(bundle.messages().get(0).get("role")).isEqualTo("system");
        assertThat(bundle.messages().get(1).get("role")).isEqualTo("system");
        List<Object> recentRoles = bundle.messages().subList(2, 6).stream()
                .map(message -> message.get("role"))
                .toList();
        assertThat(recentRoles).containsExactly(
                "user",
                "assistant",
                "user",
                "assistant"
        );
        assertThat(bundle.messages().get(bundle.messages().size() - 1)
                .get("content"))
                .isEqualTo("继续分析刚才的文档");
        assertThat(bundle.messages().stream()
                .filter(message -> "assistant".equals(message.get("role")))
                .toList())
                .anySatisfy(message -> {
                    assertThat(message.get("content").toString())
                            .contains("<previous_sql>")
                            .contains("<previous_sql_result");
                });
        assertThat(bundle.estimatedInputTokens())
                .isLessThanOrEqualTo(properties.initialBuildBudget());
        verify(summaryService).refresh(org.mockito.ArgumentMatchers.anyLong(), any(), anyList());
    }
}
