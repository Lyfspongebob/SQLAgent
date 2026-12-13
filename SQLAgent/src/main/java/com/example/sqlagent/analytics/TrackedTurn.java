package com.example.sqlagent.analytics;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.LocalDate;

@Entity
@Table(name = "analytics_turn", indexes = {
        @Index(name = "idx_at_day", columnList = "activity_day,user_id,session_id"),
        @Index(name = "idx_at_user", columnList = "user_id,activity_day"),
        @Index(name = "idx_at_session", columnList = "session_id,activity_day,turn_id")
})
class TrackedTurn {
    protected TrackedTurn() {}

    @Id
    @Column(name = "turn_id", nullable = false)
    private Long turnId;

    @Column(name = "session_id", nullable = false)
    private Long sessionId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "accepted_at", nullable = false)
    private LocalDateTime acceptedAt;

    @Column(name = "activity_day", nullable = false)
    private LocalDate activityDay;

    @Column(name = "kb_mode", nullable = false, length = 16)
    private String kbMode;

    @Column(name = "turn_state", nullable = false, length = 16)
    private String turnState;

    @Column(name = "stop_reason", length = 32)
    private String stopReason;

    @Column(name = "db_evidence_count")
    private Integer dbEvidenceCount;

    @Column(name = "db_reuse_count")
    private Integer dbReuseCount;

    @Column(name = "kb_stop_reason", length = 32)
    private String kbStopReason;
}
