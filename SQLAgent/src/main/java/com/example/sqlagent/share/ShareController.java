package com.example.sqlagent.share;

import com.example.sqlagent.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/shares")
public class ShareController {

    private final ShareService shareService;

    public ShareController(ShareService shareService) {
        this.shareService = shareService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<SharedConversationResponse>> create(
            @RequestBody CreateShareRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                shareService.create(request)
        ));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<ShareLinkSummary>>> list() {
        return ResponseEntity.ok(ApiResponse.success(shareService.list()));
    }

    @DeleteMapping("/{shareId}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable Long shareId
    ) {
        shareService.delete(shareId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
