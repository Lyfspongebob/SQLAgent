package com.example.sqlagent.feedback;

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
        name = "feedback_audit_logs",
        indexes = {
                @Index(
                        name = "idx_feedback_audit_feedback",
                        columnList = "feedback_id"
                ),
                @Index(
                        name = "idx_feedback_audit_actor",
                        columnList = "actor_user_id"
                )
        }
)
public class FeedbackAuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "feedback_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_feedback_audit_feedback")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Feedback feedback;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "actor_user_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_feedback_audit_actor")
    )
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private User actor;

    @Column(nullable = false, length = 32)
    private String action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, length = 20)
    private FeedbackStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private FeedbackStatus toStatus;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Column(name = "create_time", nullable = false)
    private LocalDateTime createTime = LocalDateTime.now();

    @Transient
    public Long getFeedbackId() {
        return feedback == null ? null : feedback.getId();
    }

    public void setFeedbackId(Long feedbackId) {
        if (feedbackId == null) {
            feedback = null;
            return;
        }
        Feedback reference = new Feedback();
        reference.setId(feedbackId);
        feedback = reference;
    }

    @Transient
    public Long getActorUserId() {
        return actor == null ? null : actor.getUserId();
    }

    public void setActorUserId(Long actorUserId) {
        if (actorUserId == null) {
            actor = null;
            return;
        }
        User reference = new User();
        reference.setUserId(actorUserId);
        actor = reference;
    }
}
