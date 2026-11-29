package com.example.sqlagent.agent.runtime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(
        name = "agent_runs",
        indexes = {
                @Index(
                        name = "idx_agent_run_session",
                        columnList = "user_id,session_id,started_at"
                ),
                @Index(
                        name = "idx_agent_run_status",
                        columnList = "status"
                )
        }
)
public class AgentRun {
    @Id
    @Column(length = 36)
    private String id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "user_message_id")
    private Long userMessageId;

    @Column(name = "assistant_message_id")
    private Long assistantMessageId;

    @Column(name = "context_version", nullable = false)
    private int contextVersion;

    @Column(name = "summary_version", nullable = false)
    private int summaryVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AgentRunStatus status = AgentRunStatus.RUNNING;

    @Column(columnDefinition = "TEXT")
    private String objective;

    @Column(name = "plan_trace", columnDefinition = "LONGTEXT")
    private String planTrace;

    @Column(name = "working_memory", columnDefinition = "LONGTEXT")
    private String workingMemory;

    @Column(name = "step_count", nullable = false)
    private int stepCount;

    @Column(length = 100)
    private String model;

    @Column(name = "max_input_tokens", nullable = false)
    private int maxInputTokens;

    @Column(name = "estimated_input_tokens", nullable = false)
    private int estimatedInputTokens;

    @Column(name = "prompt_tokens", nullable = false)
    private int promptTokens;

    @Column(name = "completion_tokens", nullable = false)
    private int completionTokens;

    @Column(name = "total_tokens", nullable = false)
    private int totalTokens;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt = LocalDateTime.now();

    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
