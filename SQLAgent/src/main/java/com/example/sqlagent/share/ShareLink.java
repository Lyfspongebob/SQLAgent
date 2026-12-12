package com.example.sqlagent.share;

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
        name = "chat_share_links",
        indexes = {
                @Index(name = "idx_share_user", columnList = "user_id"),
                @Index(name = "idx_share_session", columnList = "session_id"),
                @Index(name = "idx_share_token", columnList = "share_token", unique = true)
        }
)
public class ShareLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_chat_share_links_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "session_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_chat_share_links_session")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private ChatSession session;

    @Column(name = "share_token", nullable = false, unique = true, length = 64)
    private String token;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "message_count", nullable = false)
    private Integer messageCount;

    @Column(name = "view_count", nullable = false)
    private Long viewCount = 0L;

    @Column(name = "messages_snapshot", nullable = false, columnDefinition = "LONGTEXT")
    private String messagesSnapshot;

    @Column(name = "create_time", nullable = false)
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
}
