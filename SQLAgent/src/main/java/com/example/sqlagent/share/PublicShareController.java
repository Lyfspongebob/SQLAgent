package com.example.sqlagent.share;

import com.example.sqlagent.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public/shares")
public class PublicShareController {

    private final ShareService shareService;

    public PublicShareController(ShareService shareService) {
        this.shareService = shareService;
    }

    @GetMapping("/{token}")
    public ResponseEntity<ApiResponse<SharedConversationResponse>> get(
            @PathVariable String token
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                shareService.getPublicConversation(token)
        ));
    }
}
