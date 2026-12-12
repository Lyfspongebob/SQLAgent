package com.example.sqlagent.chat;

import com.example.sqlagent.agent.DeepSeekService;
import com.example.sqlagent.agent.context.AgentContextState;
import com.example.sqlagent.agent.context.AgentContextStateRepository;
import com.example.sqlagent.agent.context.AgentContextStateService;
import com.example.sqlagent.agent.runtime.AgentContextSnapshotRepository;
import com.example.sqlagent.agent.runtime.AgentExecutionPersistence;
import com.example.sqlagent.agent.runtime.AgentObservationRepository;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import com.example.sqlagent.agent.runtime.AgentRunStatus;
import com.example.sqlagent.agent.tool.AgentExecutionState;
import com.example.sqlagent.agent.tool.AgentToolResult;
import com.example.sqlagent.attachment.AttachmentKind;
import com.example.sqlagent.attachment.AttachmentProperties;
import com.example.sqlagent.attachment.AttachmentStorage;
import com.example.sqlagent.attachment.ChatAttachment;
import com.example.sqlagent.attachment.ChatAttachmentRepository;
import com.example.sqlagent.attachment.DocumentChunkRepository;
import com.example.sqlagent.attachment.DocumentIndexService;
import com.example.sqlagent.share.ShareLink;
import com.example.sqlagent.share.ShareLinkRepository;
import com.example.sqlagent.user.User;
import com.example.sqlagent.user.UserRepository;
import com.example.sqlagent.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
class ChatSessionRetentionTest {

    @Autowired
    private ChatSessionService chatSessionService;

    @Autowired
    private ChatSessionRepository sessionRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AgentContextStateService contextStateService;

    @Autowired
    private AgentContextStateRepository contextStateRepository;

    @Autowired
    private AgentExecutionPersistence executionPersistence;

    @Autowired
    private AgentRunRepository runRepository;

    @Autowired
    private AgentObservationRepository observationRepository;

    @Autowired
    private AgentContextSnapshotRepository snapshotRepository;

    @Autowired
    private ChatAttachmentRepository attachmentRepository;

    @Autowired
    private DocumentChunkRepository documentChunkRepository;

    @Autowired
    private DocumentIndexService documentIndexService;

    @Autowired
    private AttachmentStorage attachmentStorage;

    @Autowired
    private AttachmentProperties attachmentProperties;

    @Autowired
    private ShareLinkRepository shareLinkRepository;

    @Test
    void deletesExpiredSessionAndAllRelatedData() {
        LocalDateTime now = LocalDateTime.now();
        User user = user();
        ChatSession expired = session(
                user,
                "即将过期的会话",
                now.minusDays(20),
                now.minusDays(15)
        );
        ChatSession recent = session(
                user,
                "最近仍在使用的会话",
                now.minusDays(30),
                now.minusHours(1)
        );

        ChatMessage question = message(
                user,
                expired,
                "user",
                "这条会话应被完整清理"
        );
        ChatMessage answer = message(
                user,
                expired,
                "assistant",
                "回答也属于会话数据"
        );

        AgentContextState state = contextStateService.getOrCreate(
                user.getUserId(),
                expired.getId()
        );
        state = contextStateService.beginContextVersion(state.getId());
        state = contextStateService.updateSummary(
                state.getId(),
                "会话摘要",
                question.getId(),
                1
        );

        AgentRun run = executionPersistence.start(
                user.getUserId(),
                expired.getId(),
                question.getId(),
                state.getContextVersion(),
                state.getSummaryVersion(),
                question.getContent(),
                "test-model",
                4_000,
                500
        );
        DeepSeekService.AgentToolCall call =
                new DeepSeekService.AgentToolCall(
                        "retention-call",
                        "inspect_database_schema",
                        "{}",
                        "function"
                );
        executionPersistence.recordDecision(run.getId(), 1, List.of(call));
        executionPersistence.recordObservation(
                run.getId(),
                1,
                1,
                call,
                AgentToolResult.success(
                        "{\"columns\":[]}",
                        "读取结构",
                        "测试观察"
                )
        );
        Long snapshotId = executionPersistence.captureContext(
                run.getId(),
                1,
                state.getContextVersion(),
                "test-model",
                List.of(Map.of("role", "user", "content", "测试上下文")),
                List.of(),
                500,
                Map.of("recentMessages", 100)
        );
        executionPersistence.complete(
                run.getId(),
                AgentRunStatus.COMPLETED,
                new AgentExecutionState(),
                answer.getContent()
        );
        executionPersistence.attachAssistantMessage(
                run.getId(),
                answer.getId()
        );
        answer.setAgentRunId(run.getId());
        messageRepository.save(answer);

        String storageKey = "retention/" + UUID.randomUUID() + ".txt";
        String parsedStorageKey =
                "retention/" + UUID.randomUUID() + ".parsed.json";
        attachmentStorage.write(
                storageKey,
                "original attachment".getBytes(StandardCharsets.UTF_8)
        );
        attachmentStorage.write(
                parsedStorageKey,
                "{\"units\":[]}".getBytes(StandardCharsets.UTF_8)
        );
        ChatAttachment attachment = attachment(
                user,
                expired,
                question,
                storageKey,
                parsedStorageKey
        );
        documentIndexService.indexText(attachment);

        shareLinkRepository.save(shareLink(user, expired));

        int deleted = chatSessionService.deleteExpiredSessions(
                now.minusDays(14),
                10
        );

        assertThat(deleted).isEqualTo(1);
        assertThat(sessionRepository.findById(expired.getId())).isEmpty();
        assertThat(sessionRepository.findById(recent.getId())).isPresent();
        assertThat(messageRepository
                .findByUserIdAndSessionIdOrderByCreateTimeAsc(
                        user.getUserId(),
                        expired.getId()
                ))
                .isEmpty();
        assertThat(contextStateRepository.findByUserIdAndSessionId(
                user.getUserId(),
                expired.getId()
        )).isEmpty();
        assertThat(runRepository.findById(run.getId())).isEmpty();
        assertThat(observationRepository
                .findByRunIdOrderBySequenceAsc(run.getId()))
                .isEmpty();
        assertThat(snapshotRepository.findById(snapshotId)).isEmpty();
        assertThat(attachmentRepository
                .findByUserIdAndSessionIdOrderByIdAsc(
                        user.getUserId(),
                        expired.getId()
                ))
                .isEmpty();
        assertThat(documentChunkRepository
                .findByUserIdAndSessionIdOrderByAttachmentIdAscIdAsc(
                        user.getUserId(),
                        expired.getId()
                ))
                .isEmpty();
        assertThat(shareLinkRepository.findByUserIdAndSessionId(
                user.getUserId(),
                expired.getId()
        )).isEmpty();
        assertThat(userRepository.findById(user.getUserId())).isPresent();

        Path storageRoot = Path.of(attachmentProperties.getStorageDir())
                .toAbsolutePath()
                .normalize();
        assertThat(Files.exists(storageRoot.resolve(storageKey))).isFalse();
        assertThat(Files.exists(storageRoot.resolve(parsedStorageKey))).isFalse();
    }

    private User user() {
        User user = new User();
        user.setUsername("retention_user_" + System.nanoTime());
        user.setPassword("test-password");
        user.setNickname("Retention Test");
        user.setRole(UserRole.USER);
        return userRepository.save(user);
    }

    private ChatSession session(
            User user,
            String title,
            LocalDateTime createTime,
            LocalDateTime updateTime
    ) {
        ChatSession session = new ChatSession();
        session.setUser(user);
        session.setTitle(title);
        session.setPinned(false);
        session.setCreateTime(createTime);
        session.setUpdateTime(updateTime);
        return sessionRepository.save(session);
    }

    private ChatMessage message(
            User user,
            ChatSession session,
            String role,
            String content
    ) {
        ChatMessage message = new ChatMessage();
        message.setUser(user);
        message.setSession(session);
        message.setRole(role);
        message.setContent(content);
        return messageRepository.save(message);
    }

    private ChatAttachment attachment(
            User user,
            ChatSession session,
            ChatMessage message,
            String storageKey,
            String parsedStorageKey
    ) {
        ChatAttachment attachment = new ChatAttachment();
        attachment.setUser(user);
        attachment.setSession(session);
        attachment.setMessage(message);
        attachment.setOriginalName("retention.txt");
        attachment.setStorageKey(storageKey);
        attachment.setParsedStorageKey(parsedStorageKey);
        attachment.setContentType("text/plain");
        attachment.setSizeBytes(19);
        attachment.setKind(AttachmentKind.TEXT);
        attachment.setExtractedText("attachment content");
        return attachmentRepository.save(attachment);
    }

    private ShareLink shareLink(User user, ChatSession session) {
        ShareLink link = new ShareLink();
        link.setUser(user);
        link.setSession(session);
        link.setToken(UUID.randomUUID().toString().replace("-", ""));
        link.setTitle(session.getTitle());
        link.setMessageCount(1);
        link.setViewCount(0L);
        link.setMessagesSnapshot("[]");
        return link;
    }
}
