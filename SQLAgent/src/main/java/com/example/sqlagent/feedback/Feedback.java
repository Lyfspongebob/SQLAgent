package com.example.sqlagent.feedback;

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
        name = "user_feedback",
        indexes = {
                @Index(
                        name = "idx_feedback_user",
                        columnList = "user_id"
                ),
                @Index(
                        name = "idx_feedback_status_time",
                        columnList = "status,create_time"
                )
        }
)
public class Feedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_user_feedback_user")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User user;

    @Column(nullable = false, length = 32)
    private String category;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(length = 120)
    private String contact;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FeedbackStatus status = FeedbackStatus.OPEN;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime = LocalDateTime.now();

    @Column(
            name = "updated_at",
            nullable = false,
            columnDefinition = "datetime default current_timestamp"
    )
    private LocalDateTime updatedAt = LocalDateTime.now();

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "resolved_by",
            foreignKey = @ForeignKey(name = "fk_user_feedback_resolved_by")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User resolvedByUser;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @OneToMany(mappedBy = "feedback", fetch = FetchType.LAZY)
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<FeedbackAuditLog> auditLogs = new ArrayList<>();

    @jakarta.persistence.Version
    private Long version;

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
    public Long getResolvedBy() {
        return resolvedByUser == null ? null : resolvedByUser.getUserId();
    }

    public void setResolvedBy(Long userId) {
        if (userId == null) {
            resolvedByUser = null;
            return;
        }
        User reference = new User();
        reference.setUserId(userId);
        resolvedByUser = reference;
    }
}
