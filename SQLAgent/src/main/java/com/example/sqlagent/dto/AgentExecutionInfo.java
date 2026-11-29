package com.example.sqlagent.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentExecutionInfo {
    private String runId;
    private String status;
    private int contextVersion;
    private int summaryVersion;
    private int maxInputTokens;
    private int estimatedInputTokens;
    private int promptTokens;
    private int completionTokens;
    private int totalTokens;
    private int modelCalls;
    private int recentMessages;
    private int summarizedMessages;
    private int priorObservations;
    private boolean contextTruncated;
}
