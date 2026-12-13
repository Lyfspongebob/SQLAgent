package com.example.sqlagent.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.sqlagent.analytics.UsageLedger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeepSeekServiceToolCallTest {
    @Test
    void aNoToolFollowupWithOnlyOrdinaryTextHistoryKeepsTheConfiguredThinkingDefault() {
        var template = new RestTemplate(); var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(template).build();
        var service = new DeepSeekService(template, new ObjectMapper(), mock(UsageLedger.class));
        ReflectionTestUtils.setField(service, "model", "deepseek-flash");
        ReflectionTestUtils.setField(service, "apiUrl", "http://localhost/model");
        server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("http://localhost/model"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.thinking").doesNotExist())
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        "{\"choices\":[{\"message\":{\"content\":\"OK\"}}]}", org.springframework.http.MediaType.APPLICATION_JSON));
        var answer = service.completeWithTools(42L, List.of(Map.of("role","assistant","content","plain history"),
                Map.of("role","user","content","followup")), List.of(), .2);
        assertEquals("OK", answer.content()); server.verify();
    }

    @Test
    void sendsToolDefinitionsAndParsesToolCalls() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        RestTemplate restTemplate = mock(RestTemplate.class);
        DeepSeekService service = new DeepSeekService(
                restTemplate,
                objectMapper, mock(UsageLedger.class)
        );
        ReflectionTestUtils.setField(service, "apiKey", "test");
        ReflectionTestUtils.setField(
                service,
                "apiUrl",
                "https://example.test/chat"
        );
        ReflectionTestUtils.setField(service, "model", "test-model");

        when(restTemplate.postForObject(
                eq("https://example.test/chat"),
                any(HttpEntity.class),
                eq(String.class)
        )).thenReturn("""
                {
                  "choices": [{
                    "message": {
                      "content": null,
                      "tool_calls": [{
                        "id": "call-1",
                        "type": "function",
                        "function": {
                          "name": "inspect_database_schema",
                          "arguments": "{\\"table_name\\":\\"users\\"}"
                        }
                      }]
                    }
                  }],
                  "usage": {
                    "prompt_tokens": 88,
                    "completion_tokens": 12,
                    "total_tokens": 100
                  }
                }
                """);

        List<Map<String, Object>> tools = List.of(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "inspect_database_schema",
                        "description", "inspect schema",
                        "parameters", Map.of("type", "object")
                )
        ));

        DeepSeekService.AgentCompletion completion =
                service.completeWithTools(42L,
                        List.of(Map.of("role", "user", "content", "test")),
                        tools,
                        0.2
                );

        assertNull(completion.content());
        assertEquals(1, completion.toolCalls().size());
        assertEquals(
                "inspect_database_schema",
                completion.toolCalls().get(0).name()
        );
        assertEquals(88, completion.usage().promptTokens());
        assertEquals(12, completion.usage().completionTokens());
        assertEquals(100, completion.usage().totalTokens());

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<HttpEntity<String>> captor =
                org.mockito.ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForObject(
                eq("https://example.test/chat"),
                captor.capture(),
                eq(String.class)
        );
        JsonNode request = objectMapper.readTree(captor.getValue().getBody());
        assertTrue(request.path("tools").isArray());
        assertEquals(4096, request.path("max_tokens").asInt());
        assertEquals(
                "inspect_database_schema",
                request.path("tools").path(0)
                        .path("function").path("name").asText()
        );
    }
}
