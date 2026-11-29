package com.example.sqlagent.feedback;

import com.example.sqlagent.dto.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/feedback")
public class AdminFeedbackController {
    private final AdminFeedbackService adminFeedbackService;

    public AdminFeedbackController(
            AdminFeedbackService adminFeedbackService
    ) {
        this.adminFeedbackService = adminFeedbackService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<AdminFeedbackPageResponse>> list(
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                adminFeedbackService.list(
                        status,
                        category,
                        keyword,
                        page,
                        size
                )
        ));
    }

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<AdminFeedbackSummaryResponse>> summary() {
        return ResponseEntity.ok(ApiResponse.success(
                adminFeedbackService.summary()
        ));
    }

    @PostMapping("/complete")
    public ResponseEntity<ApiResponse<CompleteFeedbackResponse>> complete(
            @Valid @RequestBody CompleteFeedbackRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "反馈已标记为完成",
                adminFeedbackService.complete(request)
        ));
    }
}
