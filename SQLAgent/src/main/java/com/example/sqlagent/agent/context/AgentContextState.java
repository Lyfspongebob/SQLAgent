package com.example.sqlagent.agent.context;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Entity
@Table(
        name = "agent_context_states",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_agent_context_session",
                columnNames = {"user_id", "session_id"}
        ),
        indexes = @Index(
                name = "idx_agent_context_session",
                columnList = "session_id"
        )
)
public class AgentContextState {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "context_version", nullable = false)
    private int contextVersion;

    @Column(name = "summary_version", nullable = false)
    private int summaryVersion;

    @Column(name = "rolling_summary", columnDefinition = "LONGTEXT")
    private String rollingSummary;

    @Column(name = "summary_covered_message_id")
    private Long summaryCoveredMessageId;

    @Column(name = "summary_covered_message_count", nullable = false)
    private int summaryCoveredMessageCount;

    @Column(name = "last_run_id", length = 36)
    private String lastRunId;

    @Column(name = "last_task_state", columnDefinition = "LONGTEXT")
    private String lastTaskState;

    @Column(name = "last_task_updated_at")
    private LocalDateTime lastTaskUpdatedAt;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime = LocalDateTime.now();

    @Column(name = "update_time", nullable = false)
    private LocalDateTime updateTime = LocalDateTime.now();

    @Version
    private Long rowVersion;
}
