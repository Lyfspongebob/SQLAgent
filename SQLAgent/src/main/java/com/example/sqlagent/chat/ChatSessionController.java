package com.example.sqlagent.chat;

import com.example.sqlagent.dto.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/chat")
public class ChatSessionController {

    @Autowired
    private ChatSessionService chatSessionService;

    /**
     * 创建新会话
     */
    @PostMapping("/session/create")
    public ResponseEntity<ApiResponse<ChatSession>> createSession(@RequestBody(required = false) CreateSessionRequest request) {
        String title = request != null ? request.getTitle() : null;
        ChatSession session = chatSessionService.createSession(title);
        return ResponseEntity.ok(ApiResponse.success(session));
    }

    /**
     * 获取用户的所有会话列表
     */
    @GetMapping("/sessions")
    public ResponseEntity<ApiResponse<List<ChatSession>>> getSessions() {
        List<ChatSession> sessions = chatSessionService.getUserSessions();
        return ResponseEntity.ok(ApiResponse.success(sessions));
    }

    /**
     * 删除会话
     */
    @DeleteMapping("/session/{sessionId}")
    public ResponseEntity<ApiResponse<Void>> deleteSession(@PathVariable Long sessionId) {
        chatSessionService.deleteSession(sessionId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/sessions/batch/delete")
    public ResponseEntity<ApiResponse<Void>> deleteSessions(
            @RequestBody BatchSessionRequest request
    ) {
        chatSessionService.deleteSessions(request.getSessionIds());
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @DeleteMapping("/sessions")
    public ResponseEntity<ApiResponse<Void>> deleteAllSessions() {
        chatSessionService.deleteAllSessions();
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PutMapping("/sessions/batch/pin")
    public ResponseEntity<ApiResponse<List<ChatSession>>> updatePinnedSessions(
            @RequestBody BatchPinRequest request
    ) {
        List<ChatSession> sessions = chatSessionService.updatePinned(
                request.getSessionIds(),
                Boolean.TRUE.equals(request.getPinned())
        );
        return ResponseEntity.ok(ApiResponse.success(sessions));
    }

    /**
     * 更新会话标题
     */
    public record KnowledgePreference(@jakarta.validation.constraints.NotNull Boolean disabled) {}

    @PutMapping("/session/{sessionId}/knowledge")
    public ApiResponse<ChatSession> setKnowledgePreference(@PathVariable Long sessionId,
            @jakarta.validation.Valid @RequestBody KnowledgePreference preference) {
        return ApiResponse.success(chatSessionService.setKnowledgeDisabled(sessionId, preference.disabled()));
    }

    @PutMapping("/session/{sessionId}")
    public ResponseEntity<ApiResponse<ChatSession>> updateSessionTitle(
            @PathVariable Long sessionId,
            @RequestBody UpdateSessionTitleRequest request) {
        ChatSession session = chatSessionService.updateSessionTitle(sessionId, request.getTitle());
        return ResponseEntity.ok(ApiResponse.success(session));
    }

    /**
     * 创建会话请求体
     */
    public static class CreateSessionRequest {
        private String title;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    /**
     * 更新标题请求体
     */
    public static class UpdateSessionTitleRequest {
        private String title;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
    }

    public static class BatchSessionRequest {
        private List<Long> sessionIds;

        public List<Long> getSessionIds() { return sessionIds; }
        public void setSessionIds(List<Long> sessionIds) {
            this.sessionIds = sessionIds;
        }
    }

    public static class BatchPinRequest extends BatchSessionRequest {
        private Boolean pinned;

        public Boolean getPinned() { return pinned; }
        public void setPinned(Boolean pinned) { this.pinned = pinned; }
    }
}
