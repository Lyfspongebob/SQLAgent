package com.example.sqlagent.feedback;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminFeedbackResponse {
    private Long id;
    private Long userId;
    private String username;
    private String nickname;
    private String category;
    private String content;
    private String contact;
    private FeedbackStatus status;
    private LocalDateTime createTime;
    private LocalDateTime updatedAt;
    private String resolutionNote;
    private Long resolvedBy;
    private String resolvedByName;
    private LocalDateTime resolvedAt;
}
