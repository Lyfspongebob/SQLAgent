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
        name = "agent_context_snapshots",
        indexes = @Index(
                name = "idx_agent_context_snapshot_run",
                columnList = "run_id,iteration"
        )
)
public class AgentContextSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 36)
    private String runId;

    @Column(nullable = false)
    private int iteration;

    @Column(name = "context_version", nullable = false)
    private int contextVersion;

    @Column(length = 100)
    private String model;

    @Column(name = "estimated_input_tokens", nullable = false)
    private int estimatedInputTokens;

    @Column(name = "actual_prompt_tokens", nullable = false)
    private int actualPromptTokens;

    @Column(name = "actual_completion_tokens", nullable = false)
    private int actualCompletionTokens;

    @Column(name = "message_count", nullable = false)
    private int messageCount;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "messages_json", columnDefinition = "LONGTEXT")
    private String messagesJson;

    @Column(name = "tools_json", columnDefinition = "LONGTEXT")
    private String toolsJson;

    @Column(name = "sections_json", columnDefinition = "TEXT")
    private String sectionsJson;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime = LocalDateTime.now();
}
