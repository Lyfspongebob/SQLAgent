package com.example.sqlagent.feedback;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDateTime;
import java.util.Collection;

public interface FeedbackRepository extends
        JpaRepository<Feedback, Long>,
        JpaSpecificationExecutor<Feedback> {

    long countByStatus(FeedbackStatus status);

    long countByStatusIn(Collection<FeedbackStatus> statuses);

    long countByCreateTimeGreaterThanEqual(LocalDateTime createTime);
}
