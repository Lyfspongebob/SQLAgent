package com.example.sqlagent.feedback;

import com.example.sqlagent.error.ConflictException;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.NotFoundException;
import com.example.sqlagent.error.ValidationException;
import com.example.sqlagent.user.AdminAccessService;
import com.example.sqlagent.user.User;
import com.example.sqlagent.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class AdminFeedbackService {
    private static final Set<String> CATEGORIES = Set.of(
            "problem",
            "suggestion",
            "experience",
            "other"
    );

    private final AdminAccessService adminAccessService;
    private final FeedbackRepository feedbackRepository;
    private final FeedbackAuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    public AdminFeedbackService(
            AdminAccessService adminAccessService,
            FeedbackRepository feedbackRepository,
            FeedbackAuditLogRepository auditLogRepository,
            UserRepository userRepository
    ) {
        this.adminAccessService = adminAccessService;
        this.feedbackRepository = feedbackRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
    }

    public AdminFeedbackPageResponse list(
            String status,
            String category,
            String keyword,
            int page,
            int size
    ) {
        adminAccessService.requireAdmin();

        List<FeedbackStatus> statuses = statuses(status);
        String normalizedCategory = normalizeCategory(category);
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        Specification<Feedback> specification = specification(
                statuses,
                normalizedCategory,
                normalizedKeyword
        );
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 50));
        Page<Feedback> result = feedbackRepository.findAll(
                specification,
                PageRequest.of(
                        safePage,
                        safeSize,
                        Sort.by(Sort.Direction.DESC, "createTime", "id")
                )
        );

        Set<Long> userIds = new HashSet<>();
        result.getContent().forEach(feedback -> {
            userIds.add(feedback.getUserId());
            if (feedback.getResolvedBy() != null) {
                userIds.add(feedback.getResolvedBy());
            }
        });
        Map<Long, User> users = usersById(userIds);

        List<AdminFeedbackResponse> items = result.getContent().stream()
                .map(feedback -> response(feedback, users))
                .toList();
        return AdminFeedbackPageResponse.builder()
                .items(items)
                .page(result.getNumber())
                .size(result.getSize())
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .summary(summaryForQueue())
                .build();
    }

    public AdminFeedbackSummaryResponse summary() {
        adminAccessService.requireAdmin();
        return summaryForQueue();
    }

    @Transactional
    public CompleteFeedbackResponse complete(
            CompleteFeedbackRequest request
    ) {
        User admin = adminAccessService.requireAdmin();
        String resolutionNote = request.getResolutionNote() == null
                ? ""
                : request.getResolutionNote().trim();
        if (resolutionNote.length() < 5) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "改进说明至少需要 5 个字符"
            );
        }

        List<Long> feedbackIds = request.getFeedbackIds() == null
                ? List.of()
                : request.getFeedbackIds().stream()
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        if (feedbackIds.isEmpty() || feedbackIds.size() > 100) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "请选择 1 到 100 条反馈"
            );
        }

        List<Feedback> feedbacks = feedbackRepository.findAllById(
                feedbackIds
        );
        if (feedbacks.size() != feedbackIds.size()) {
            throw new NotFoundException(
                    ErrorCode.FEEDBACK_NOT_FOUND,
                    "部分反馈记录不存在"
            );
        }
        if (feedbacks.stream().anyMatch(
                feedback -> feedback.getStatus() == FeedbackStatus.COMPLETED
        )) {
            throw new ConflictException(
                    ErrorCode.FEEDBACK_ALREADY_COMPLETED,
                    "选中的反馈中已有完成记录，请刷新后重试"
            );
        }

        LocalDateTime completedAt = LocalDateTime.now();
        List<FeedbackAuditLog> auditLogs = new ArrayList<>();
        for (Feedback feedback : feedbacks) {
            FeedbackStatus fromStatus = feedback.getStatus();
            feedback.setStatus(FeedbackStatus.COMPLETED);
            feedback.setResolutionNote(resolutionNote);
            feedback.setResolvedBy(admin.getUserId());
            feedback.setResolvedAt(completedAt);
            feedback.setUpdatedAt(completedAt);

            FeedbackAuditLog auditLog = new FeedbackAuditLog();
            auditLog.setFeedbackId(feedback.getId());
            auditLog.setActorUserId(admin.getUserId());
            auditLog.setAction("COMPLETED");
            auditLog.setFromStatus(fromStatus);
            auditLog.setToStatus(FeedbackStatus.COMPLETED);
            auditLog.setNote(resolutionNote);
            auditLog.setCreateTime(completedAt);
            auditLogs.add(auditLog);
        }

        try {
            feedbackRepository.saveAllAndFlush(feedbacks);
            auditLogRepository.saveAll(auditLogs);
        } catch (OptimisticLockingFailureException exception) {
            throw new ConflictException(
                    ErrorCode.FEEDBACK_ALREADY_COMPLETED,
                    "反馈状态已被其他管理员更新，请刷新后重试"
            );
        }

        return new CompleteFeedbackResponse(
                feedbacks.size(),
                feedbackIds
        );
    }

    private Specification<Feedback> specification(
            List<FeedbackStatus> statuses,
            String category,
            String keyword
    ) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!statuses.isEmpty()) {
                predicates.add(root.get("status").in(statuses));
            }
            if (!category.isBlank()) {
                predicates.add(builder.equal(root.get("category"), category));
            }
            if (!keyword.isBlank()) {
                predicates.add(builder.like(
                        builder.lower(root.get("content")),
                        "%" + keyword.toLowerCase(Locale.ROOT) + "%"
                ));
            }
            return predicates.isEmpty()
                    ? builder.conjunction()
                    : builder.and(predicates.toArray(Predicate[]::new));
        };
    }

    private List<FeedbackStatus> statuses(String filter) {
        String normalized = filter == null
                ? "ALL"
                : filter.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "", "ALL" -> List.of();
            case "UNFINISHED", "OPEN" ->
                    List.of(FeedbackStatus.OPEN);
            case "COMPLETED" ->
                    List.of(FeedbackStatus.COMPLETED);
            default -> throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "反馈状态筛选条件不合法"
            );
        };
    }

    private String normalizeCategory(String category) {
        String normalized = category == null
                ? ""
                : category.trim().toLowerCase(Locale.ROOT);
        if (!normalized.isBlank() && !CATEGORIES.contains(normalized)) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "反馈类型筛选条件不合法"
            );
        }
        return normalized;
    }

    private AdminFeedbackSummaryResponse summaryForQueue() {
        long unfinished = feedbackRepository.countByStatus(
                FeedbackStatus.OPEN
        );
        long completed = feedbackRepository.countByStatus(
                FeedbackStatus.COMPLETED
        );
        long today = feedbackRepository.countByCreateTimeGreaterThanEqual(
                LocalDate.now().atStartOfDay()
        );
        return AdminFeedbackSummaryResponse.builder()
                .total(unfinished + completed)
                .unfinished(unfinished)
                .completed(completed)
                .today(today)
                .build();
    }

    private Map<Long, User> usersById(Collection<Long> userIds) {
        Map<Long, User> users = new HashMap<>();
        if (userIds.isEmpty()) {
            return users;
        }
        userRepository.findAllById(userIds)
                .forEach(user -> users.put(user.getUserId(), user));
        return users;
    }

    private AdminFeedbackResponse response(
            Feedback feedback,
            Map<Long, User> users
    ) {
        User submitter = users.get(feedback.getUserId());
        User resolver = feedback.getResolvedBy() == null
                ? null
                : users.get(feedback.getResolvedBy());
        return AdminFeedbackResponse.builder()
                .id(feedback.getId())
                .userId(feedback.getUserId())
                .username(submitter == null ? null : submitter.getUsername())
                .nickname(submitter == null ? null : submitter.getNickname())
                .category(feedback.getCategory())
                .content(feedback.getContent())
                .contact(feedback.getContact())
                .status(feedback.getStatus())
                .createTime(feedback.getCreateTime())
                .updatedAt(feedback.getUpdatedAt())
                .resolutionNote(feedback.getResolutionNote())
                .resolvedBy(feedback.getResolvedBy())
                .resolvedByName(displayName(resolver))
                .resolvedAt(feedback.getResolvedAt())
                .build();
    }

    private String displayName(User user) {
        if (user == null) {
            return null;
        }
        return user.getNickname() == null || user.getNickname().isBlank()
                ? user.getUsername()
                : user.getNickname();
    }
}
