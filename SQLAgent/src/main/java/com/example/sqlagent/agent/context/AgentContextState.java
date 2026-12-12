package com.example.sqlagent.agent.context;

import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.user.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_agent_context_states_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "session_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_agent_context_states_session")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatSession session;

    @Column(name = "context_version", nullable = false)
    private int contextVersion;

    @Column(name = "summary_version", nullable = false)
    private int summaryVersion;

    @Column(name = "rolling_summary", columnDefinition = "LONGTEXT")
    private String rollingSummary;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "summary_covered_message_id",
            foreignKey = @ForeignKey(name = "fk_agent_context_states_summary_message")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatMessage summaryCoveredMessage;

    @Column(name = "summary_covered_message_count", nullable = false)
    private int summaryCoveredMessageCount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "last_run_id",
            foreignKey = @ForeignKey(name = "fk_agent_context_states_last_run")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private AgentRun lastRun;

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

    @Transient
    public Long getUserId() {
        return user == null ? null : user.getUserId();
    }

    public void setUserId(Long userId) {
        if (userId == null) {
            user = null;
            return;
        }
        User reference = new User();
        reference.setUserId(userId);
        user = reference;
    }

    @Transient
    public Long getSessionId() {
        return session == null ? null : session.getId();
    }

    public void setSessionId(Long sessionId) {
        if (sessionId == null) {
            session = null;
            return;
        }
        ChatSession reference = new ChatSession();
        reference.setId(sessionId);
        session = reference;
    }

    @Transient
    public Long getSummaryCoveredMessageId() {
        return summaryCoveredMessage == null
                ? null
                : summaryCoveredMessage.getId();
    }

    public void setSummaryCoveredMessageId(Long messageId) {
        if (messageId == null) {
            summaryCoveredMessage = null;
            return;
        }
        ChatMessage reference = new ChatMessage();
        reference.setId(messageId);
        summaryCoveredMessage = reference;
    }

    @Transient
    public String getLastRunId() {
        return lastRun == null ? null : lastRun.getId();
    }

    public void setLastRunId(String runId) {
        if (runId == null) {
            lastRun = null;
            return;
        }
        AgentRun reference = new AgentRun();
        reference.setId(runId);
        lastRun = reference;
    }
}
