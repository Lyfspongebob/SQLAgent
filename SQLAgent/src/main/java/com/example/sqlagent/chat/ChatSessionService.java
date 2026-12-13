package com.example.sqlagent.chat;

import com.example.sqlagent.analytics.UsageLedger;
import cn.dev33.satoken.stp.StpUtil;
import com.example.sqlagent.agent.context.AgentContextCleanupService;
import com.example.sqlagent.attachment.AttachmentService;
import com.example.sqlagent.error.ErrorCode;
import com.example.sqlagent.error.ForbiddenException;
import com.example.sqlagent.error.NotFoundException;
import com.example.sqlagent.error.ValidationException;
import com.example.sqlagent.share.ShareLink;
import com.example.sqlagent.share.ShareLinkRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ChatSessionService {

    @Autowired
    private UsageLedger usageLedger;

    @Autowired
    private ChatSessionRepository chatSessionRepository;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private AttachmentService attachmentService;

    @Autowired
    private ShareLinkRepository shareLinkRepository;

    @Autowired
    private AgentContextCleanupService agentContextCleanupService;

    /**
     * 创建新会话
     */
    @Transactional
    public ChatSession createSession(String title) {
        long userId = StpUtil.getLoginIdAsLong();
        ChatSession session = new ChatSession();
        session.setUserId(userId);
        session.setTitle(title != null && !title.isEmpty() ? title : "新对话");
        session.setPinned(false);
        session.setCreateTime(LocalDateTime.now());
        session.setUpdateTime(LocalDateTime.now());
        session = chatSessionRepository.save(session);
        usageLedger.trackSession(userId, session.getId(), false);
        return session;
    }

    /**
     * 获取用户的所有会话列表
     */
    public List<ChatSession> getUserSessions() {
        long userId = StpUtil.getLoginIdAsLong();
        return chatSessionRepository
                .findByUserIdOrderByPinnedDescUpdateTimeDesc(userId);
    }

    /**
     * 删除会话及其所有消息
     */
    @Transactional
    public void deleteSession(Long sessionId) {
        long userId = StpUtil.getLoginIdAsLong();
        requireOwnedSession(userId, sessionId);
        deleteSessionContent(userId, sessionId);
    }

    @Transactional
    public void deleteSessions(List<Long> sessionIds) {
        long userId = StpUtil.getLoginIdAsLong();
        List<Long> ids = normalizeSessionIds(sessionIds);
        for (Long sessionId : ids) {
            requireOwnedSession(userId, sessionId);
        }
        ids.forEach(sessionId -> deleteSessionContent(userId, sessionId));
    }

    @Transactional
    public void deleteAllSessions() {
        long userId = StpUtil.getLoginIdAsLong();
        getUserSessions()
                .forEach(session -> deleteSessionContent(userId, session.getId()));
    }

    /**
     * 删除最后活动时间早于截止时间的会话及其全部关联数据。
     * 该入口仅供后台保留策略调用，不做当前登录用户过滤。
     */
    @Transactional
    public int deleteExpiredSessions(LocalDateTime cutoff, int batchSize) {
        if (cutoff == null) {
            throw new IllegalArgumentException("会话保留截止时间不能为空");
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("会话清理批次必须大于 0");
        }

        List<ChatSession> expiredSessions =
                chatSessionRepository.findExpiredSessions(
                        cutoff,
                        PageRequest.of(0, batchSize)
                );
        int deleted = 0;
        for (ChatSession session : expiredSessions) {
            Long userId = session.getUserId();
            Long sessionId = session.getId();
            if (userId == null || sessionId == null) {
                continue;
            }
            deleteSessionContent(userId, sessionId);
            deleted++;
        }
        return deleted;
    }

    @Transactional
    public List<ChatSession> updatePinned(
            List<Long> sessionIds,
            boolean pinned
    ) {
        long userId = StpUtil.getLoginIdAsLong();
        List<Long> ids = normalizeSessionIds(sessionIds);
        ids.forEach(sessionId -> {
            ChatSession session = requireOwnedSession(userId, sessionId);
            session.setPinned(pinned);
            chatSessionRepository.save(session);
        });
        return getUserSessions();
    }

    private void deleteSessionContent(long userId, Long sessionId) {
        List<ShareLink> shares =
                shareLinkRepository.findByUserIdAndSessionId(userId, sessionId);
        shareLinkRepository.deleteAll(shares);
        // 先清理附件元数据和对象存储中的文件
        attachmentService.deleteForSession(userId, sessionId);
        // 消息和 Agent Run 互相引用，先断开消息侧关联再删除 Run。
        List<ChatMessage> messages = chatMessageRepository
                .findByUserIdAndSessionIdOrderByCreateTimeAsc(
                        userId,
                        sessionId
                );
        messages.forEach(message -> message.setAgentRunId(null));
        chatMessageRepository.saveAll(messages);
        agentContextCleanupService.deleteForSession(userId, sessionId);
        // 删除会话下的所有消息
        chatMessageRepository.deleteByUserIdAndSessionId(userId, sessionId);
        usageLedger.deleteSession(sessionId);
        // 删除会话
        chatSessionRepository.deleteByUserIdAndId(userId, sessionId);
    }

    /**
     * 更新会话标题
     */
    @Transactional
    public ChatSession updateSessionTitle(Long sessionId, String title) {
        long userId = StpUtil.getLoginIdAsLong();
        String normalizedTitle = title == null ? "" : title.trim();
        if (normalizedTitle.isEmpty() || normalizedTitle.length() > 200) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "会话名称不能为空且不能超过 200 个字符"
            );
        }
        ChatSession session = requireOwnedSession(userId, sessionId);
        session.setTitle(normalizedTitle);
        session.setUpdateTime(LocalDateTime.now());
        return chatSessionRepository.save(session);
    }

    @Transactional
    public ChatSession setKnowledgeDisabled(Long id, boolean disabled) {
        ChatSession session = requireOwnedSession(StpUtil.getLoginIdAsLong(), id);
        session.setKnowledgeBaseDisabled(disabled);
        return session;
    }

    private ChatSession requireOwnedSession(long userId, Long sessionId) {
        ChatSession session = chatSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException(
                        ErrorCode.SESSION_NOT_FOUND,
                        "会话不存在"
                ));
        if (!Objects.equals(session.getUserId(), userId)) {
            throw new ForbiddenException(
                    ErrorCode.SESSION_ACCESS_DENIED,
                    "无权操作此会话"
            );
        }
        return session;
    }

    private List<Long> normalizeSessionIds(List<Long> sessionIds) {
        if (sessionIds == null) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "请选择至少一个会话"
            );
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        sessionIds.stream().filter(Objects::nonNull).forEach(uniqueIds::add);
        if (uniqueIds.isEmpty()) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "请选择至少一个会话"
            );
        }
        if (uniqueIds.size() > 200) {
            throw new ValidationException(
                    ErrorCode.REQUEST_VALIDATION_FAILED,
                    "单次最多操作 200 个会话"
            );
        }
        return List.copyOf(uniqueIds);
    }
}
