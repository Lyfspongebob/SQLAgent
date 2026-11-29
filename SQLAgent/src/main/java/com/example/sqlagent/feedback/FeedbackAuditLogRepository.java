package com.example.sqlagent.feedback;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackAuditLogRepository
        extends JpaRepository<FeedbackAuditLog, Long> {
}
