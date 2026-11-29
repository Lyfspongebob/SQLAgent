package com.example.sqlagent.agent.context;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Agent 上下文预算配置。
 *
 * <p>maxInputTokens 是发送前硬上限；initialBuildBudget 再预留工具循环空间，
 * 防止初始 prompt 已经占满窗口后无法追加 tool_calls 和观察结果。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.context")
public class AgentContextProperties {
    private int contextWindowTokens = 32_768;
    private int maxInputTokens = 24_576;
    private int reservedOutputTokens = 4_096;
    private int toolLoopReserveTokens = 4_500;

    private int systemPromptTokens = 1_800;
    private int summaryTokens = 1_700;
    private int taskStateTokens = 1_000;
    private int priorObservationTokens = 1_600;
    private int recentMessagesTokens = 3_200;
    private int documentCatalogTokens = 700;
    private int currentInputTokens = 7_000;

    private int maxRecentMessages = 12;
    private int priorObservationCount = 8;
    private int observationModelTokens = 1_000;
    private int imageTokenEstimate = 600;

    private int summarySourceTokens = 8_000;
    private int summaryMaxMessages = 80;
    private int summaryMessageChars = 1_200;

    public int effectiveInputBudget() {
        int contextLimit = Math.max(
                2_000,
                contextWindowTokens - reservedOutputTokens
        );
        int configuredLimit = Math.max(1_000, maxInputTokens);
        return Math.min(contextLimit, configuredLimit);
    }

    public int initialBuildBudget() {
        return Math.max(
                2_000,
                effectiveInputBudget() - Math.max(0, toolLoopReserveTokens)
        );
    }
}
