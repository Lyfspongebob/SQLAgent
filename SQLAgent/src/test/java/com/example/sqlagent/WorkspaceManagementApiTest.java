package com.example.sqlagent;

import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatMessageRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkspaceManagementApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void supportsAccountSessionsSharingExportAndFeedback() throws Exception {
        String base = "http://localhost:" + port + "/api";
        String suffix = String.valueOf(System.nanoTime());
        String username = "api_user_" + suffix;

        JsonNode register = post(
                base + "/users/register",
                Map.of(
                        "username", username,
                        "password", "secret123",
                        "nickname", "API Tester"
                ),
                null
        );
        assertThat(register.path("code").asInt()).isEqualTo(200);

        JsonNode login = post(
                base + "/users/login",
                Map.of("username", username, "password", "secret123"),
                null
        );
        String token = login.path("data").path("token").asText();
        long userId = login.path("data").path("user").path("userId").asLong();
        assertThat(token).isNotBlank();

        JsonNode session = post(
                base + "/chat/session/create",
                Map.of("title", "接口验证会话"),
                token
        ).path("data");
        long sessionId = session.path("id").asLong();
        assertThat(sessionId).isPositive();

        ChatMessage userMessage = message(
                userId,
                sessionId,
                "user",
                "只分享这一条问题",
                LocalDateTime.now()
        );
        ChatMessage assistantMessage = message(
                userId,
                sessionId,
                "assistant",
                "这一条回答不应出现在部分分享中",
                LocalDateTime.now().plusSeconds(1)
        );
        chatMessageRepository.saveAll(List.of(userMessage, assistantMessage));

        JsonNode pinnedSessions = exchange(
                base + "/chat/sessions/batch/pin",
                "PUT",
                Map.of("sessionIds", List.of(sessionId), "pinned", true),
                token
        );
        assertThat(pinnedSessions.path("data").get(0).path("pinned").asBoolean())
                .isTrue();

        JsonNode renamedSession = exchange(
                base + "/chat/session/" + sessionId,
                "PUT",
                Map.of("title", "重命名后的会话"),
                token
        );
        assertThat(renamedSession.path("data").path("title").asText())
                .isEqualTo("重命名后的会话");

        JsonNode createdShare = post(
                base + "/shares",
                Map.of(
                        "sessionId", sessionId,
                        "messageIds", List.of(userMessage.getId())
                ),
                token
        ).path("data");
        String shareToken = createdShare.path("token").asText();
        assertThat(shareToken).hasSize(32);

        JsonNode publicShare = exchange(
                base + "/public/shares/" + shareToken,
                "GET",
                null,
                null
        );
        assertThat(publicShare.path("code").asInt()).isEqualTo(200);
        assertThat(publicShare.path("data").path("messages")).hasSize(1);
        assertThat(publicShare.path("data").path("messages").get(0)
                .path("content").asText()).isEqualTo("只分享这一条问题");

        JsonNode shares = get(base + "/shares", token).path("data");
        assertThat(shares).hasSize(1);
        assertThat(shares.get(0).path("messageCount").asInt()).isEqualTo(1);
        long shareId = shares.get(0).path("id").asLong();

        JsonNode deleteShare = exchange(
                base + "/shares/" + shareId,
                "DELETE",
                null,
                token
        );
        assertThat(deleteShare.path("code").asInt()).isEqualTo(200);
        assertThat(get(base + "/shares", token).path("data")).isEmpty();

        post(
                base + "/shares",
                Map.of("sessionId", sessionId, "messageIds", List.of()),
                token
        );

        JsonNode profile = exchange(
                base + "/users/me",
                "PUT",
                Map.of("username", username + "_new", "nickname", "新昵称"),
                token
        );
        assertThat(profile.path("data").path("username").asText())
                .isEqualTo(username + "_new");
        assertThat(profile.path("data").path("nickname").asText())
                .isEqualTo("新昵称");

        JsonNode feedback = post(
                base + "/feedback",
                Map.of(
                        "category", "suggestion",
                        "content", "希望增加更多导出格式",
                        "contact", "tester@example.com"
                ),
                token
        );
        assertThat(feedback.path("code").asInt()).isEqualTo(200);
        assertThat(feedback.path("data").path("status").asText())
                .isEqualTo("OPEN");

        HttpResponse<byte[]> export = requestBytes(
                base + "/chat/export",
                "GET",
                token
        );
        assertThat(export.body()).isNotEmpty();
        assertThat(export.headers().firstValue("content-disposition").orElse(""))
                .contains("sql-agent-history-");

        JsonNode deleteAll = exchange(
                base + "/chat/sessions",
                "DELETE",
                null,
                token
        );
        assertThat(deleteAll.path("code").asInt()).isEqualTo(200);

        JsonNode sessionsAfterDelete = get(
                base + "/chat/sessions",
                token
        ).path("data");
        JsonNode sharesAfterDelete = get(
                base + "/shares",
                token
        ).path("data");
        assertThat(sessionsAfterDelete).isEmpty();
        assertThat(sharesAfterDelete).isEmpty();
    }

    private ChatMessage message(
            long userId,
            long sessionId,
            String role,
            String content,
            LocalDateTime createTime
    ) {
        ChatMessage message = new ChatMessage();
        message.setUserId(userId);
        message.setSessionId(sessionId);
        message.setRole(role);
        message.setContent(content);
        message.setCreateTime(createTime);
        return message;
    }

    private JsonNode get(String url, String token) throws Exception {
        return exchange(url, "GET", null, token);
    }

    private JsonNode post(String url, Object body, String token) throws Exception {
        return exchange(url, "POST", body, token);
    }

    private JsonNode exchange(
            String url,
            String method,
            Object body,
            String token
    ) throws Exception {
        HttpResponse<String> response = httpClient.send(
                request(url, method, body, token),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(response.statusCode()).isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    private HttpResponse<byte[]> requestBytes(
            String url,
            String method,
            String token
    ) throws Exception {
        HttpResponse<byte[]> response = httpClient.send(
                request(url, method, null, token),
                HttpResponse.BodyHandlers.ofByteArray()
        );
        assertThat(response.statusCode()).isEqualTo(200);
        return response;
    }

    private HttpRequest request(
            String url,
            String method,
            Object body,
            String token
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
        return builder.build();
    }
}
