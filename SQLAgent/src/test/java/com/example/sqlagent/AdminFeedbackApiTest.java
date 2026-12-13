package com.example.sqlagent;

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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "admin.registration-key=test-admin-registration-key",
        "spring.datasource.url=jdbc:h2:mem:admin_feedback;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"})
class AdminFeedbackApiTest {
    private static final String ADMIN_KEY = "test-admin-registration-key";

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void adminCanFilterAndCompleteUserFeedback() throws Exception {
        String base = "http://localhost:" + port + "/api";
        String suffix = String.valueOf(System.nanoTime());

        JsonNode adminRegistration = post(
                base + "/users/register",
                Map.of(
                        "username", "admin_" + suffix,
                        "password", "secret123",
                        "nickname", "反馈管理员",
                        "accountType", "ADMIN",
                        "adminRegistrationKey", ADMIN_KEY
                ),
                null
        );
        assertThat(adminRegistration.path("data").path("role").asText())
                .isEqualTo("ADMIN");

        String adminToken = login(
                base,
                "admin_" + suffix,
                "secret123"
        ).path("data").path("token").asText();

        JsonNode userRegistration = post(
                base + "/users/register",
                Map.of(
                        "username", "feedback_user_" + suffix,
                        "password", "secret123",
                        "nickname", "普通反馈用户",
                        "accountType", "USER"
                ),
                null
        );
        assertThat(userRegistration.path("data").path("role").asText())
                .isEqualTo("USER");

        String userToken = login(
                base,
                "feedback_user_" + suffix,
                "secret123"
        ).path("data").path("token").asText();

        JsonNode denied = exchange(
                base + "/admin/feedback",
                "GET",
                null,
                userToken,
                403
        );
        assertThat(denied.path("errorCode").asText())
                .isEqualTo("ACCESS_DENIED");

        String keyword = "feedback_keyword_" + suffix;
        JsonNode submitted = post(
                base + "/feedback",
                Map.of(
                        "category", "suggestion",
                        "content", keyword + "，希望增加反馈处理进度",
                        "contact", "feedback@example.com"
                ),
                userToken
        );
        long feedbackId = submitted.path("data").path("id").asLong();
        assertThat(submitted.path("data").path("status").asText())
                .isEqualTo("OPEN");

        JsonNode unfinished = exchange(
                base + "/admin/feedback?status=UNFINISHED&keyword="
                        + keyword,
                "GET",
                null,
                adminToken,
                200
        );
        assertThat(unfinished.path("data").path("items")).hasSize(1);
        assertThat(unfinished.path("data").path("items").get(0)
                .path("username").asText())
                .isEqualTo("feedback_user_" + suffix);
        assertThat(unfinished.path("data").path("items").get(0)
                .path("createTime").asText())
                .isNotBlank();
        assertThat(unfinished.path("data").path("summary")
                .path("unfinished").asLong())
                .isGreaterThanOrEqualTo(1);

        JsonNode summary = exchange(
                base + "/admin/feedback/summary",
                "GET",
                null,
                adminToken,
                200
        );
        assertThat(summary.path("data").path("unfinished").asLong())
                .isGreaterThanOrEqualTo(1);
        assertThat(summary.path("data").path("total").asLong())
                .isGreaterThanOrEqualTo(
                        summary.path("data").path("unfinished").asLong()
                );

        JsonNode completed = post(
                base + "/admin/feedback/complete",
                Map.of(
                        "feedbackIds", List.of(feedbackId),
                        "resolutionNote", "已增加反馈状态筛选和管理员完成说明"
                ),
                adminToken
        );
        assertThat(completed.path("data").path("completedCount").asInt())
                .isEqualTo(1);

        JsonNode completedList = exchange(
                base + "/admin/feedback?status=COMPLETED&keyword="
                        + keyword,
                "GET",
                null,
                adminToken,
                200
        );
        JsonNode item = completedList.path("data").path("items").get(0);
        assertThat(item.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(item.path("resolutionNote").asText())
                .contains("反馈状态筛选");
        assertThat(item.path("resolvedByName").asText())
                .isEqualTo("反馈管理员");
        assertThat(item.path("resolvedAt").asText()).isNotBlank();

        JsonNode duplicate = exchange(
                base + "/admin/feedback/complete",
                "POST",
                Map.of(
                        "feedbackIds", List.of(feedbackId),
                        "resolutionNote", "再次提交完成说明"
                ),
                adminToken,
                409
        );
        assertThat(duplicate.path("errorCode").asText())
                .isEqualTo("FEEDBACK_ALREADY_COMPLETED");

        JsonNode wrongKey = exchange(
                base + "/users/register",
                "POST",
                Map.of(
                        "username", "invalid_admin_" + suffix,
                        "password", "secret123",
                        "accountType", "ADMIN",
                        "adminRegistrationKey", "wrong-key"
                ),
                null,
                403
        );
        assertThat(wrongKey.path("errorCode").asText())
                .isEqualTo("ADMIN_REGISTRATION_DENIED");
    }

    private JsonNode login(String base, String username, String password)
            throws Exception {
        return post(
                base + "/users/login",
                Map.of("username", username, "password", password),
                null
        );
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
        HttpResponse<String> response = httpClient.send(
                request(url, method, body, token),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        return objectMapper.readTree(response.body());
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
