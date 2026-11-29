package com.example.sqlagent.agent;

import com.example.sqlagent.agent.context.AgentContextProperties;
import com.example.sqlagent.agent.context.AgentTokenEstimator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTokenEstimatorTest {
    private final AgentContextProperties properties =
            new AgentContextProperties();
    private final AgentTokenEstimator estimator =
            new AgentTokenEstimator(properties);

    @Test
    void estimatesTextImagesAndRespectsTruncationBudget() {
        int chinese = estimator.estimateText("数据库字段和查询条件");
        int ascii = estimator.estimateText("database query condition");
        assertThat(chinese).isGreaterThan(ascii);

        int image = estimator.estimateValue(Map.of(
                "type", "image_url",
                "image_url", Map.of(
                        "url", "data:image/png;base64," + "A".repeat(10_000)
                )
        ));
        assertThat(image).isEqualTo(properties.getImageTokenEstimate());

        String source = "上下文预算需要同时控制近期对话、工具观察和附件。";
        String truncated = estimator.truncateToTokens(source, 20);
        assertThat(truncated).contains("已按上下文预算截断");
        assertThat(estimator.estimateText(truncated)).isLessThanOrEqualTo(20);
    }

    @Test
    void calculatesEffectiveAndInitialInputBudgets() {
        properties.setContextWindowTokens(32_768);
        properties.setReservedOutputTokens(4_096);
        properties.setMaxInputTokens(24_576);
        properties.setToolLoopReserveTokens(4_500);

        assertThat(properties.effectiveInputBudget()).isEqualTo(24_576);
        assertThat(properties.initialBuildBudget()).isEqualTo(20_076);

        int estimated = estimator.estimateMessages(List.of(
                Map.of("role", "system", "content", "系统规则"),
                Map.of("role", "user", "content", "查询用户表")
        ));
        assertThat(estimated).isPositive().isLessThan(100);
    }
}
