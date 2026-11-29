package com.example.sqlagent.feedback;

import cn.dev33.satoken.stp.StpUtil;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

@Service
public class FeedbackService {

    private static final Set<String> CATEGORIES = Set.of(
            "problem",
            "suggestion",
            "experience",
            "other"
    );

    private final FeedbackRepository feedbackRepository;

    public FeedbackService(FeedbackRepository feedbackRepository) {
        this.feedbackRepository = feedbackRepository;
    }

    @Transactional
    public Feedback submit(FeedbackRequest request) {
        String category = request.getCategory().trim();
        if (!CATEGORIES.contains(category)) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "请选择有效的反馈类型"
            );
        }

        Feedback feedback = new Feedback();
        feedback.setUserId(StpUtil.getLoginIdAsLong());
        feedback.setCategory(category);
        feedback.setContent(request.getContent().trim());
        feedback.setContact(
                request.getContact() == null
                        ? null
                        : request.getContact().trim()
        );
        feedback.setStatus(FeedbackStatus.OPEN);
        feedback.setCreateTime(LocalDateTime.now());
        feedback.setUpdatedAt(feedback.getCreateTime());
        return feedbackRepository.save(feedback);
    }
}
