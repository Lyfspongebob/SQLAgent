package com.example.sqlagent.agent;

import com.example.sqlagent.agent.tool.*;
import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import com.example.sqlagent.agent.runtime.AgentExecutionPersistence;
import com.example.sqlagent.agent.runtime.AgentObservation;
import com.example.sqlagent.agent.runtime.AgentRunStatus;
import com.example.sqlagent.dto.AgentStepResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AgentRunnerTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void executesModelRequestedToolThenReturnsFinalAnswer() {
        DeepSeekService deepSeekService = mock(DeepSeekService.class);
        AgentExecutionPersistence persistence =
                mock(AgentExecutionPersistence.class);
        AgentContextProperties properties = new AgentContextProperties();
        AgentTokenEstimator estimator = new AgentTokenEstimator(properties);

        List<String> executed = new ArrayList<>();
        AgentTool listTool = new TestListTool(objectMapper, executed);
        AgentRunner runner = new AgentRunner(
                deepSeekService,
                objectMapper,
                estimator,
                properties,
                persistence, mock(com.example.sqlagent.analytics.UsageLedger.class)
        );

        when(persistence.captureContext(
                anyString(),
                anyInt(),
                anyInt(),
                anyString(),
                anyList(),
                anyList(),
                anyInt(),
                anyMap()
        )).thenReturn(1L);
        when(persistence.recordObservation(
                anyString(),
                anyInt(),
                anyInt(),
                any(),
                any()
        )).thenAnswer(invocation -> {
            AgentObservation observation = new AgentObservation();
            observation.setId(10L);
            return observation;
        });
        when(deepSeekService.completeWithTools(
                anyLong(),
                anyList(),
                anyList(),
                anyDouble()
        )).thenReturn(
                new DeepSeekService.AgentCompletion(
                        null,
                        List.of(new DeepSeekService.AgentToolCall(
                                "call-1",
                                "list_session_documents",
                                "{}",
                                "function"
                        ))
                ),
                new DeepSeekService.AgentCompletion(
                        "当前会话有一份手册。",
                        List.of()
                )
        );

        List<AgentStepResponse> streamed = new ArrayList<>();
        AgentExecutionState state = new AgentExecutionState();
        AgentRunner.AgentExecutionResult response = runner.execute(
                new AgentRunner.AgentExecutionCommand(
                        "run-test",
                        1,
                        List.of(
                                Map.of("role", "system", "content", "test"),
                                Map.of("role", "user", "content", "有哪些附件？")
                        ),
                        List.of(Map.of(
                                "type", "function",
                                "function", Map.of(
                                        "name", "list_session_documents",
                                        "description", "test",
                                        "parameters", Map.of("type", "object")
                                )
                        )),
                        List.of(listTool),
                        new AgentToolContext(7L, 20L, 42L, null, state),
                        24_000,
                        Map.of("system", 10),
                        streamed::add, null
                )
        );

        assertEquals("当前会话有一份手册。", response.finalReply());
        assertEquals(AgentRunStatus.COMPLETED, response.status());
        assertEquals(List.of("list_session_documents"), executed);
        assertTrue(response.steps().stream()
                .anyMatch(step -> "tool".equals(step.getType())
                        && "completed".equals(step.getStatus())));
        assertFalse(streamed.isEmpty());
        verify(deepSeekService, times(2)).completeWithTools(
                anyLong(),
                anyList(),
                anyList(),
                anyDouble()
        );
    }

    @Test
    void blocksRepeatedToolCallAndForcesFinalAnswer() {
        DeepSeekService deepSeekService = mock(DeepSeekService.class);
        AgentExecutionPersistence persistence =
                mock(AgentExecutionPersistence.class);
        AgentContextProperties properties = new AgentContextProperties();
        AgentTokenEstimator estimator = new AgentTokenEstimator(properties);

        List<String> executed = new ArrayList<>();
        AgentTool listTool = new TestListTool(objectMapper, executed);
        AgentRunner runner = new AgentRunner(
                deepSeekService,
                objectMapper,
                estimator,
                properties,
                persistence, mock(com.example.sqlagent.analytics.UsageLedger.class)
        );

        when(persistence.captureContext(
                anyString(),
                anyInt(),
                anyInt(),
                anyString(),
                anyList(),
                anyList(),
                anyInt(),
                anyMap()
        )).thenReturn(1L);
        when(persistence.recordObservation(
                anyString(),
                anyInt(),
                anyInt(),
                any(),
                any()
        )).thenAnswer(invocation -> {
            AgentObservation observation = new AgentObservation();
            observation.setId(10L);
            return observation;
        });

        DeepSeekService.AgentToolCall repeatedCall =
                new DeepSeekService.AgentToolCall(
                        "call-list",
                        "list_session_documents",
                        "{}",
                        "function"
                );
        when(deepSeekService.completeWithTools(
                anyLong(),
                anyList(),
                anyList(),
                anyDouble()
        )).thenReturn(
                new DeepSeekService.AgentCompletion(
                        null,
                        List.of(repeatedCall)
                ),
                new DeepSeekService.AgentCompletion(
                        null,
                        List.of(repeatedCall)
                ),
                new DeepSeekService.AgentCompletion(
                        "已根据已有结果完成回答。",
                        List.of()
                )
        );

        List<AgentStepResponse> streamed = new ArrayList<>();
        AgentExecutionState state = new AgentExecutionState();
        AgentRunner.AgentExecutionResult response = runner.execute(
                new AgentRunner.AgentExecutionCommand(
                        "run-duplicate",
                        1,
                        List.of(
                                Map.of("role", "system", "content", "test"),
                                Map.of("role", "user", "content", "有哪些附件？")
                        ),
                        List.of(Map.of(
                                "type", "function",
                                "function", Map.of(
                                        "name", "list_session_documents",
                                        "description", "test",
                                        "parameters", Map.of("type", "object")
                                )
                        )),
                        List.of(listTool),
                        new AgentToolContext(7L, 20L, 42L, null, state),
                        24_000,
                        Map.of("system", 10),
                        streamed::add, null
                )
        );

        assertEquals("已根据已有结果完成回答。", response.finalReply());
        assertEquals(AgentRunStatus.COMPLETED, response.status());
        assertEquals(3, response.modelCalls());
        assertEquals(List.of("list_session_documents"), executed);
        assertTrue(response.steps().stream()
                .anyMatch(step -> "重复查询已阻止".equals(step.getSummary())));
        verify(deepSeekService, times(3)).completeWithTools(
                anyLong(),
                anyList(),
                anyList(),
                anyDouble()
        );
    }

    private static class TestListTool implements AgentTool {
        private final ObjectMapper objectMapper;
        private final List<String> executed;

        private TestListTool(
                ObjectMapper objectMapper,
                List<String> executed
        ) {
            this.objectMapper = objectMapper;
            this.executed = executed;
        }

        @Override
        public String name() {
            return "list_session_documents";
        }

        @Override
        public String description() {
            return "test";
        }

        @Override
        public ObjectNode parameters(ObjectMapper mapper) {
            ObjectNode schema = mapper.createObjectNode();
            schema.put("type", "object");
            return schema;
        }

        @Override
        public AgentToolResult execute(
                AgentToolContext context,
                JsonNode arguments
        ) {
            executed.add(name());
            return AgentToolResult.success(
                    "[]",
                    "测试工具完成",
                    "test"
            );
        }
    }
}
