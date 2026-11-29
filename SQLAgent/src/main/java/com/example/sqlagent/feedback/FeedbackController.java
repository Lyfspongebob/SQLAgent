package com.example.sqlagent.feedback;

import com.example.sqlagent.dto.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/feedback")
public class FeedbackController {

    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> submit(
            @Valid @RequestBody FeedbackRequest request
    ) {
        Feedback feedback = feedbackService.submit(request);
        return ResponseEntity.ok(ApiResponse.success(
                "反馈已提交，感谢你的帮助",
                Map.of(
                        "id", feedback.getId(),
                        "status", feedback.getStatus(),
                        "createTime", feedback.getCreateTime()
                )
        ));
    }
}
