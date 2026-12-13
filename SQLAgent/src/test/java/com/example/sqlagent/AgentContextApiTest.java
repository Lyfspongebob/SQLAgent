package com.example.sqlagent;

import com.example.sqlagent.agent.DeepSeekService;
import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.context.AgentContextStateRepository;
import com.example.sqlagent.agent.runtime.AgentContextSnapshotRepository;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import com.example.sqlagent.agent.runtime.AgentRunStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentContextApiTest {
    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AgentRunRepository runRepository;

    @Autowired
    private AgentContextStateRepository contextStateRepository;

    @Autowired
    private AgentContextSnapshotRepository snapshotRepository;

    @MockitoBean
    private DeepSeekService deepSeekService;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void setUpModelMock() {
        when(deepSeekService.userMessageWithAttachments(
                anyString(),
                anyList()
        )).thenAnswer(invocation -> Map.of(
                "role", "user",
                "content", invocation.getArgument(0)
        ));
        when(deepSeekService.modelName()).thenReturn("test-context-model");
        when(deepSeekService.completeWithTools(
                anyLong(),
                anyList(),
                anyList(),
                anyDouble()
        )).thenReturn(
                new DeepSeekService.AgentCompletion(
                        null,
                        List.of(new DeepSeekService.AgentToolCall(
                                "call-docs",
                                "list_session_documents",
                                "{}",
                                "function"
                        )),
                        new DeepSeekService.TokenUsage(80, 8, 88)
                ),
                new DeepSeekService.AgentCompletion(
                        "第一次回答",
                        List.of(),
                        new DeepSeekService.TokenUsage(120, 12, 132)
                ),
                new DeepSeekService.AgentCompletion(
                        "第二次回答",
                        List.of(),
                        new DeepSeekService.TokenUsage(160, 15, 175)
                )
        );
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void keepsNativeHistoryAndPersistsContextVersionsAcrossTurns()
            throws Exception {
        String base = "http://localhost:" + port + "/api";
        String suffix = String.valueOf(System.nanoTime());
        String username = "context_user_" + suffix;
        post(
                base + "/users/register",
                Map.of(
                        "username", username,
                        "password", "secret123",
                        "accountType", "USER"
                ),
                null
        );
        JsonNode login = post(
                base + "/users/login",
                Map.of("username", username, "password", "secret123"),
                null
        );
        String token = login.path("data").path("token").asText();
        long sessionId = post(
                base + "/chat/session/create",
                Map.of("title", "上下文测试"),
                token
        ).path("data").path("id").asLong();

        JsonNode first = post(
                base + "/chat/send",
                Map.of(
                        "message", "第一次问题",
                        "sessionId", sessionId,
                        "useKnowledgeBase", false,
                        "useSqlAgent", false
                ),
                token
        ).path("data");
        assertThat(first.path("reply").asText()).isEqualTo("第一次回答");
        assertThat(first.path("agentExecution").path("contextVersion").asInt())
                .isEqualTo(1);

        JsonNode second = post(
                base + "/chat/send",
                Map.of(
                        "message", "第二次问题",
                        "sessionId", sessionId,
                        "useKnowledgeBase", false,
                        "useSqlAgent", false
                ),
                token
        ).path("data");
        assertThat(second.path("reply").asText()).isEqualTo("第二次回答");
        assertThat(second.path("agentExecution").path("contextVersion").asInt())
                .isEqualTo(2);
        assertThat(second.path("agentExecution").path("totalTokens").asInt())
                .isEqualTo(175);

        ArgumentCaptor<List> messagesCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(deepSeekService, times(3)).completeWithTools(
                anyLong(),
                messagesCaptor.capture(),
                anyList(),
                anyDouble()
        );
        List<Map<String, Object>> secondTurnMessages =
                messagesCaptor.getAllValues().get(2);
        assertThat(secondTurnMessages)
                .anySatisfy(message -> {
                    assertThat(message.get("role")).isEqualTo("user");
                    assertThat(message.get("content").toString())
                            .contains("第一次问题");
                })
                .anySatisfy(message -> {
                    assertThat(message.get("role")).isEqualTo("assistant");
                    assertThat(message.get("content").toString())
                            .contains("第一次回答");
                })
                .anySatisfy(message -> {
                    assertThat(message.get("role")).isEqualTo("user");
                    assertThat(message.get("content").toString())
                            .contains("第二次问题");
                })
                .anySatisfy(message -> {
                    assertThat(message.get("role")).isEqualTo("system");
                    assertThat(message.get("content").toString())
                            .contains("<prior_tool_observations")
                            .contains("发现 0 个会话文档");
                });

        AgentContextState state = contextStateRepository
                .findByUserIdAndSessionId(
                        login.path("data").path("user").path("userId").asLong(),
                        sessionId
                )
                .orElseThrow();
        assertThat(state.getContextVersion()).isEqualTo(2);
        assertThat(state.getLastRunId()).isNotBlank();

        List<AgentRun> runs = runRepository.findAll().stream()
                .filter(run -> run.getSessionId().equals(sessionId))
                .toList();
        assertThat(runs).hasSize(2);
        assertThat(runs).allMatch(run ->
                run.getStatus() == AgentRunStatus.COMPLETED
        );
        assertThat(snapshotRepository.findAll().stream()
                .filter(snapshot -> runs.stream().anyMatch(run ->
                        run.getId().equals(snapshot.getRunId())
                ))
                .count())
                .isEqualTo(3);

        JsonNode history = exchange(
                base + "/chat/history/" + sessionId,
                "GET",
                null,
                token,
                200
        ).path("data");
        assertThat(history).hasSize(4);
        assertThat(history.get(1).path("agentRunId").asText()).isNotBlank();
        assertThat(history.get(1).path("agentContextVersion").asInt())
                .isEqualTo(1);
        assertThat(history.get(3).path("agentContextVersion").asInt())
                .isEqualTo(2);

        exchange(
                base + "/chat/session/" + sessionId,
                "DELETE",
                null,
                token,
                200
        );
        assertThat(contextStateRepository
                .findByUserIdAndSessionId(
                        login.path("data").path("user")
                                .path("userId").asLong(),
                        sessionId
                ))
                .isEmpty();
        assertThat(runRepository.findAll().stream()
                .filter(run -> run.getSessionId().equals(sessionId))
                .toList())
                .isEmpty();
    }

    private JsonNode post(String url, Object body, String token)
            throws Exception {
        return exchange(url, "POST", body, token, 200);
    }

    private JsonNode exchange(
            String url,
            String method,
            Object body,
            String token,
            int expectedStatus
    ) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("satoken", token);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(
                    method,
                    HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body)
                    )
            );
        }
        HttpResponse<String> response = httpClient.send(
                builder.build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        return objectMapper.readTree(response.body());
    }
}
