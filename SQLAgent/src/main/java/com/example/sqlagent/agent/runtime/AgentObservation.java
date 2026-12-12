package com.example.sqlagent.agent.runtime;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "run_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_agent_observations_run")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private AgentRun run;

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

    @Transient
    public String getRunId() {
        return run == null ? null : run.getId();
    }

    public void setRunId(String runId) {
        if (runId == null) {
            run = null;
            return;
        }
        AgentRun reference = new AgentRun();
        reference.setId(runId);
        run = reference;
    }
}
