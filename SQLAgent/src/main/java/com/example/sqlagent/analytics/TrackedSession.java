package com.example.sqlagent.analytics;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "analytics_session", indexes = {
        @Index(name = "idx_as_user", columnList = "user_id,session_id")
})
class TrackedSession {
    protected TrackedSession() {}

    @Id
    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "tracked_at", nullable = false)
    private LocalDateTime trackedAt;

    @Column(name = "existing_session", nullable = false)
    private Boolean existingSession;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
