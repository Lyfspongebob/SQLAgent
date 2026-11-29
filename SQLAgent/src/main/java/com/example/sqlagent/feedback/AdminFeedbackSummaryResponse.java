package com.example.sqlagent.feedback;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminFeedbackSummaryResponse {
    private long total;
    private long unfinished;
    private long completed;
    private long today;
}
