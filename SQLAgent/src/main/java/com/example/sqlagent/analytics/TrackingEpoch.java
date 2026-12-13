package com.example.sqlagent.analytics;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "analytics_epoch")
class TrackingEpoch {
    protected TrackingEpoch() {}

    @Id
    @Column(name = "id", nullable = false)
    private Integer id;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;
}
