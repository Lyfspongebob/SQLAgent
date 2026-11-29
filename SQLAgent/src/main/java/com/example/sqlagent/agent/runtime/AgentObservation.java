package com.example.sqlagent.agent.runtime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(
        name = "agent_observations",
        indexes = @Index(
                name = "idx_agent_observation_run",
                columnList = "run_id,sequence_number"
        )
)
public class AgentObservation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 36)
    private String runId;

    @Column(nullable = false)
    private int iteration;

    @Column(name = "sequence_number", nullable = false)
    private int sequence;

    @Column(name = "tool_call_id", length = 120)
    private String toolCallId;

    @Column(name = "tool_name", nullable = false, length = 100)
    private String toolName;

    @Column(name = "arguments_json", columnDefinition = "LONGTEXT")
    private String argumentsJson;

    @Column(nullable = false)
    private boolean success;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(columnDefinition = "TEXT")
    private String detail;

    @Column(columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "content_chars", nullable = false)
    private int contentChars;

    @Column(name = "estimated_tokens", nullable = false)
    private int estimatedTokens;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime = LocalDateTime.now();
}
