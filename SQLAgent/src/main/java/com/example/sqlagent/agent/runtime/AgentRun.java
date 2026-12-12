package com.example.sqlagent.agent.runtime;

import com.example.sqlagent.chat.ChatMessage;
import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.user.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_agent_runs_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "session_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_agent_runs_session")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatSession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "user_message_id",
            foreignKey = @ForeignKey(name = "fk_agent_runs_user_message")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatMessage userMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "assistant_message_id",
            foreignKey = @ForeignKey(name = "fk_agent_runs_assistant_message")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatMessage assistantMessage;

    @OneToMany(mappedBy = "run", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<AgentObservation> observations = new ArrayList<>();

    @OneToMany(mappedBy = "run", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<AgentContextSnapshot> contextSnapshots = new ArrayList<>();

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
    public Long getUserMessageId() {
        return userMessage == null ? null : userMessage.getId();
    }

    public void setUserMessageId(Long messageId) {
        if (messageId == null) {
            userMessage = null;
            return;
        }
        ChatMessage reference = new ChatMessage();
        reference.setId(messageId);
        userMessage = reference;
    }

    @Transient
    public Long getAssistantMessageId() {
        return assistantMessage == null ? null : assistantMessage.getId();
    }

    public void setAssistantMessageId(Long messageId) {
        if (messageId == null) {
            assistantMessage = null;
            return;
        }
        ChatMessage reference = new ChatMessage();
        reference.setId(messageId);
        assistantMessage = reference;
    }
}
