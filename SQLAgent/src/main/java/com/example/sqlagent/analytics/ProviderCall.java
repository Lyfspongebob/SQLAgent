package com.example.sqlagent.analytics;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "analytics_call", indexes = {
        @Index(name = "idx_ac_turn", columnList = "turn_id,started_at")
}, uniqueConstraints = @UniqueConstraint(name = "uk_ac_receipt", columnNames = "receipt_key"))
class ProviderCall {
    protected ProviderCall() {}

    @Id
    @Column(name = "call_id", nullable = false, length = 36)
    private String callId;

    @Column(name = "turn_id", nullable = false)
    private Long turnId;

    @Column(name = "provider", nullable = false, length = 16)
    private String provider;

    @Column(name = "purpose", nullable = false, length = 20)
    private String purpose;

    @Column(name = "model_name", length = 128)
    private String modelName;

    @Column(name = "request_id", length = 191)
    private String requestId;

    @Column(name = "receipt_key", length = 64)
    private String receiptKey;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "elapsed_ms")
    private Long elapsedMs;

    @Column(name = "call_state", nullable = false, length = 16)
    private String callState;

    @Column(name = "prompt_tokens")
    private Long promptTokens;

    @Column(name = "completion_tokens")
    private Long completionTokens;

    @Column(name = "total_tokens")
    private Long totalTokens;

    @Column(name = "cache_hit_tokens")
    private Long cacheHitTokens;

    @Column(name = "cache_miss_tokens")
    private Long cacheMissTokens;

    @Column(name = "fragment_count")
    private Integer fragmentCount;

    @Column(name = "usable_fragments")
    private Integer usableFragments;

    @Column(name = "new_fragments")
    private Integer newFragments;
}
