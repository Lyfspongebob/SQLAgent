package com.example.sqlagent.chat;

import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.attachment.ChatAttachment;
import com.example.sqlagent.attachment.DocumentChunk;
import com.example.sqlagent.share.ShareLink;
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
@org.hibernate.annotations.DynamicUpdate
@Table(
        name = "chat_sessions",
        indexes = @Index(
                name = "idx_chat_session_activity",
                columnList = "update_time"
        )
)
public class ChatSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_chat_sessions_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @OneToMany(mappedBy = "session", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ChatMessage> messages = new ArrayList<>();

    @OneToMany(mappedBy = "session", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ChatAttachment> attachments = new ArrayList<>();

    @OneToMany(mappedBy = "session", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<DocumentChunk> documentChunks = new ArrayList<>();

    @OneToMany(mappedBy = "session", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ShareLink> shareLinks = new ArrayList<>();

    @OneToMany(mappedBy = "session", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<AgentRun> agentRuns = new ArrayList<>();

    @OneToMany(mappedBy = "session", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<AgentContextState> agentContextStates = new ArrayList<>();

    @Column(name = "knowledge_base_disabled", nullable = false, columnDefinition = "boolean default false")
    private boolean knowledgeBaseDisabled;

    @Column(length = 200)
    private String title;

    @Column(name = "pinned")
    private Boolean pinned = false;

    @Column(name = "create_time")
    private LocalDateTime createTime = LocalDateTime.now();

    @Column(name = "update_time")
    private LocalDateTime updateTime = LocalDateTime.now();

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
}
