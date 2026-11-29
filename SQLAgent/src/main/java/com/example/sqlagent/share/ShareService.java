package com.example.sqlagent.share;

import cn.dev33.satoken.stp.StpUtil;
import com.example.sqlagent.chat.ChatService;
import com.example.sqlagent.chat.ChatSession;
import com.example.sqlagent.chat.ChatSessionRepository;
import com.example.sqlagent.dto.ChatMessageResponse;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ForbiddenException;
import com.example.sqlagent.error.NotFoundException;
import com.example.sqlagent.error.ValidationException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ShareService {

    private static final TypeReference<List<SharedMessage>> SHARED_MESSAGE_LIST =
            new TypeReference<>() {
            };

    private final ChatSessionRepository chatSessionRepository;
    private final ChatService chatService;
    private final ShareLinkRepository shareLinkRepository;
    private final ObjectMapper objectMapper;

    public ShareService(
            ChatSessionRepository chatSessionRepository,
            ChatService chatService,
            ShareLinkRepository shareLinkRepository,
            ObjectMapper objectMapper
    ) {
        this.chatSessionRepository = chatSessionRepository;
        this.chatService = chatService;
        this.shareLinkRepository = shareLinkRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public SharedConversationResponse create(CreateShareRequest request) {
        long userId = StpUtil.getLoginIdAsLong();
        if (request == null || request.getSessionId() == null) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "会话 ID 不能为空"
            );
        }

        ChatSession session = chatSessionRepository
                .findById(request.getSessionId())
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.SESSION_NOT_FOUND,
                        "会话不存在"
                ));
        if (!Objects.equals(session.getUserId(), userId)) {
            throw new ForbiddenException(
                    ErrorCode.SESSION_ACCESS_DENIED,
                    "无权分享此会话"
            );
        }

        List<ChatMessageResponse> history =
                chatService.getSessionHistoryForUser(userId, session.getId());
        Set<Long> selectedIds = request.getMessageIds() == null
                ? Set.of()
                : new LinkedHashSet<>(
                        request.getMessageIds().stream()
                                .filter(Objects::nonNull)
                                .toList()
                );

        List<ChatMessageResponse> selected = history.stream()
                .filter(message -> selectedIds.isEmpty()
                        || selectedIds.contains(message.getId()))
                .toList();
        if (selected.isEmpty()) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "请至少选择一条对话消息"
            );
        }
        if (!selectedIds.isEmpty() && selected.size() != selectedIds.size()) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "所选消息不属于当前会话"
            );
        }

        List<SharedMessage> snapshot = selected.stream()
                .map(this::toSharedMessage)
                .toList();
        ShareLink shareLink = new ShareLink();
        shareLink.setUserId(userId);
        shareLink.setSessionId(session.getId());
        shareLink.setToken(newToken());
        shareLink.setTitle(session.getTitle() == null ? "新对话" : session.getTitle());
        shareLink.setMessageCount(snapshot.size());
        shareLink.setViewCount(0L);
        shareLink.setCreateTime(LocalDateTime.now());
        shareLink.setMessagesSnapshot(writeSnapshot(snapshot));
        shareLink = shareLinkRepository.save(shareLink);
        return toResponse(shareLink, snapshot);
    }

    public List<ShareLinkSummary> list() {
        long userId = StpUtil.getLoginIdAsLong();
        return shareLinkRepository.findByUserIdOrderByCreateTimeDesc(userId)
                .stream()
                .map(link -> ShareLinkSummary.builder()
                        .id(link.getId())
                        .token(link.getToken())
                        .title(link.getTitle())
                        .messageCount(link.getMessageCount())
                        .viewCount(link.getViewCount())
                        .createTime(link.getCreateTime())
                        .build())
                .toList();
    }

    @Transactional
    public SharedConversationResponse getPublicConversation(String token) {
        ShareLink link = shareLinkRepository.findByToken(token)
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.SHARE_NOT_FOUND,
                        ErrorCode.SHARE_NOT_FOUND.defaultMessage()
                ));
        long nextViewCount = Objects.requireNonNullElse(link.getViewCount(), 0L) + 1;
        link.setViewCount(nextViewCount);
        shareLinkRepository.save(link);
        return toResponse(link, readSnapshot(link.getMessagesSnapshot()));
    }

    @Transactional
    public void delete(Long shareId) {
        long userId = StpUtil.getLoginIdAsLong();
        ShareLink link = shareLinkRepository.findById(shareId)
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.SHARE_NOT_FOUND,
                        ErrorCode.SHARE_NOT_FOUND.defaultMessage()
                ));
        if (!Objects.equals(link.getUserId(), userId)) {
            throw new ForbiddenException(
                    ErrorCode.ACCESS_DENIED,
                    "无权删除此分享链接"
            );
        }
        shareLinkRepository.delete(link);
    }

    private SharedMessage toSharedMessage(ChatMessageResponse message) {
        return SharedMessage.builder()
                .id(message.getId())
                .role(message.getRole())
                .content(message.getContent())
                .sqlGenerated(message.getSqlGenerated())
                .sqlResults(message.getSqlResults())
                .sqlExecutionSuccess(message.getSqlExecutionSuccess())
                .fromKnowledgeBase(message.getFromKnowledgeBase())
                .attachments(message.getAttachments())
                .createTime(message.getCreateTime() == null
                        ? null
                        : message.getCreateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build();
    }

    private SharedConversationResponse toResponse(
            ShareLink link,
            List<SharedMessage> messages
    ) {
        return SharedConversationResponse.builder()
                .id(link.getId())
                .token(link.getToken())
                .title(link.getTitle())
                .sharedAt(link.getCreateTime())
                .viewCount(link.getViewCount())
                .messages(new ArrayList<>(messages))
                .build();
    }

    private String writeSnapshot(List<SharedMessage> messages) {
        try {
            return objectMapper.writeValueAsString(messages);
        } catch (JsonProcessingException exception) {
            throw new ValidationException(
                    ErrorCode.INTERNAL_SERVER_ERROR,
                    "创建分享快照失败",
                    null,
                    exception
            );
        }
    }

    private List<SharedMessage> readSnapshot(String snapshot) {
        try {
            return objectMapper.readValue(snapshot, SHARED_MESSAGE_LIST);
        } catch (JsonProcessingException exception) {
            throw new NotFoundException(
                    ErrorCode.SHARE_NOT_FOUND,
                    "分享内容已损坏"
            );
        }
    }

    private String newToken() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
