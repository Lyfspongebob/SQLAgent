package com.example.sqlagent.share;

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

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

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
}
