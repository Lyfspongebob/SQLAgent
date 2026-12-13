package com.example.sqlagent.chat;

import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.attachment.ChatAttachment;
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
@Table(name = "chat_messages")
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_chat_messages_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "session_id",
            foreignKey = @ForeignKey(name = "fk_chat_messages_session")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatSession session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "agent_run_id",
            foreignKey = @ForeignKey(name = "fk_chat_messages_agent_run")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private AgentRun agentRun;

    @OneToMany(mappedBy = "message", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ChatAttachment> attachments = new ArrayList<>();

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(nullable = false)
    private String role; // "user" or "assistant"

    @Column(name = "sql_generated", columnDefinition = "TEXT")
    private String sqlGenerated;

    @Column(name = "sql_results", columnDefinition = "TEXT")
    private String sqlResults;

    @Column(name = "sql_success")
    private Boolean sqlSuccess;

    @Column(name = "from_knowledge_base")
    private Boolean fromKnowledgeBase;

    @Column(name = "knowledge_status", length = 16)
    private String knowledgeStatus;

    @Column(name = "knowledge_fragments")
    private Integer knowledgeFragments;

    @Column(name = "agent_trace", columnDefinition = "LONGTEXT")
    private String agentTrace;

    @Column(name = "agent_context_version")
    private Integer agentContextVersion;

    @Column(name = "create_time")
    private LocalDateTime createTime = LocalDateTime.now();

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
    public String getAgentRunId() {
        return agentRun == null ? null : agentRun.getId();
    }

    public void setAgentRunId(String agentRunId) {
        if (agentRunId == null) {
            agentRun = null;
            return;
        }
        AgentRun reference = new AgentRun();
        reference.setId(agentRunId);
        agentRun = reference;
    }
}
