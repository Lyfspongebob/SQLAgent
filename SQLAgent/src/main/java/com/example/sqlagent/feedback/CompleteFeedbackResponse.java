package com.example.sqlagent.feedback;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class CompleteFeedbackResponse {
    private int completedCount;
    private List<Long> completedIds;
}
