package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.context.AgentContextStateRepository;
import com.example.sqlagent.agent.context.AgentContextStateService;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.runtime.AgentContextSnapshot;
import com.example.sqlagent.agent.runtime.AgentContextSnapshotRepository;
import com.example.sqlagent.agent.runtime.AgentExecutionPersistence;
import com.example.sqlagent.agent.runtime.AgentObservation;
import com.example.sqlagent.agent.runtime.AgentObservationRepository;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import com.example.sqlagent.agent.runtime.AgentRunStatus;
import com.example.sqlagent.agent.tool.AgentExecutionState;
import com.example.sqlagent.agent.tool.AgentToolResult;
import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatMessageRepository;
import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.chat.ChatSessionRepository;
import com.example.sqlagent.user.User;
import com.example.sqlagent.user.UserRepository;
import com.example.sqlagent.user.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
class AgentContextPersistenceTest {
    @Autowired
    private AgentContextStateRepository contextStateRepository;

    @Autowired
    private AgentRunRepository runRepository;

    @Autowired
    private AgentObservationRepository observationRepository;

    @Autowired
    private AgentContextSnapshotRepository snapshotRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ChatSessionRepository sessionRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Test
    void persistsTaskObservationsUsageAndRedactedSnapshot() {
        AgentContextProperties properties = new AgentContextProperties();
        AgentTokenEstimator estimator = new AgentTokenEstimator(properties);
        ObjectMapper objectMapper = new ObjectMapper();
        AgentContextStateService stateService =
                new AgentContextStateService(contextStateRepository);
        AgentExecutionPersistence persistence =
                new AgentExecutionPersistence(
                        runRepository,
                        observationRepository,
                        snapshotRepository,
                        stateService,
                        estimator,
                        objectMapper
                );

        User user = new User();
        user.setUsername("context_persistence_" + System.nanoTime());
        user.setPassword("test-password");
        user.setNickname("Context Test");
        user.setRole(UserRole.USER);
        user = userRepository.save(user);

        ChatSession session = new ChatSession();
        session.setUser(user);
        session.setTitle("上下文持久化测试");
        session = sessionRepository.save(session);

        ChatMessage userMessage = new ChatMessage();
        userMessage.setUser(user);
        userMessage.setSession(session);
        userMessage.setRole("user");
        userMessage.setContent("检查用户表");
        userMessage = messageRepository.save(userMessage);

        ChatMessage assistantMessage = new ChatMessage();
        assistantMessage.setUser(user);
        assistantMessage.setSession(session);
        assistantMessage.setRole("assistant");
        assistantMessage.setContent("users 表有两个字段");
        assistantMessage = messageRepository.save(assistantMessage);

        Long userId = user.getUserId();
        Long sessionId = session.getId();
        AgentContextState state = stateService.getOrCreate(userId, sessionId);
        state = stateService.beginContextVersion(state.getId());
        AgentRun run = persistence.start(
                userId,
                sessionId,
                userMessage.getId(),
                state.getContextVersion(),
                state.getSummaryVersion(),
                "检查用户表",
                "test-model",
                24_576,
                4_000
        );

        DeepSeekService.AgentToolCall call =
                new DeepSeekService.AgentToolCall(
                        "call-1",
                        "inspect_database_schema",
                        "{\"table_name\":\"users\"}",
                        "function"
                );
        persistence.recordDecision(run.getId(), 1, List.of(call));
        AgentObservation observation = persistence.recordObservation(
                run.getId(),
                1,
                1,
                call,
                AgentToolResult.success(
                        "{\"columns\":[\"id\",\"username\"]}",
                        "读取 users 表结构",
                        "2 个字段"
                )
        );

        Long snapshotId = persistence.captureContext(
                run.getId(),
                1,
                state.getContextVersion(),
                "test-model",
                List.of(
                        Map.of("role", "system", "content", "test"),
                        Map.of(
                                "role", "user",
                                "content", List.of(
                                        Map.of("type", "text", "text", "看图"),
                                        Map.of(
                                                "type", "image_url",
                                                "image_url", Map.of(
                                                        "url",
                                                        "data:image/png;base64,AAAA"
                                                )
                                        )
                                )
                        )
                ),
                List.of(),
                1_000,
                Map.of("system", 100)
        );
        persistence.recordUsage(
                snapshotId,
                run.getId(),
                new DeepSeekService.TokenUsage(800, 120, 920),
                1_000,
                100
        );

        AgentExecutionState executionState = new AgentExecutionState();
        executionState.setSqlExecutionSuccess(true);
        persistence.complete(
                run.getId(),
                AgentRunStatus.COMPLETED,
                executionState,
                "users 表有两个字段"
        );
        persistence.attachAssistantMessage(
                run.getId(),
                assistantMessage.getId()
        );

        AgentRun saved = runRepository.findById(run.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(AgentRunStatus.COMPLETED);
        assertThat(saved.getTotalTokens()).isEqualTo(920);
        assertThat(saved.getWorkingMemory()).contains("completedObservations");
        assertThat(saved.getAssistantMessageId())
                .isEqualTo(assistantMessage.getId());
        assertThat(observationRepository
                .findByRunIdOrderBySequenceAsc(run.getId()))
                .extracting(AgentObservation::getId)
                .containsExactly(observation.getId());

        AgentContextSnapshot snapshot = snapshotRepository
                .findById(snapshotId)
                .orElseThrow();
        assertThat(snapshot.getMessagesJson())
                .contains("[图片已从上下文快照脱敏")
                .doesNotContain("base64,AAAA");
        assertThat(snapshot.getActualPromptTokens()).isEqualTo(800);

        AgentContextState savedState = contextStateRepository
                .findByUserIdAndSessionId(userId, sessionId)
                .orElseThrow();
        assertThat(savedState.getLastRunId()).isEqualTo(run.getId());
        assertThat(savedState.getLastTaskState())
                .contains("users 表有两个字段");
    }
}
