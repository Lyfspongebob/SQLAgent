package com.example.sqlagent.feedback;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminFeedbackPageResponse {
    private List<AdminFeedbackResponse> items;
    private int page;
    private int size;
    private long totalElements;
    private int totalPages;
    private AdminFeedbackSummaryResponse summary;
}
