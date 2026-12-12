package com.example.sqlagent.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Component
@ConditionalOnProperty(
        prefix = "chat.retention",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ConversationRetentionScheduler {
    private static final Logger log =
            LoggerFactory.getLogger(ConversationRetentionScheduler.class);

    private final ChatSessionService chatSessionService;
    private final ConversationRetentionProperties properties;

    public ConversationRetentionScheduler(
            ChatSessionService chatSessionService,
            ConversationRetentionProperties properties
    ) {
        this.chatSessionService = chatSessionService;
        this.properties = properties;
    }

    @Scheduled(
            cron = "${chat.retention.cleanup-cron:0 30 3 * * *}",
            zone = "${chat.retention.zone:Asia/Shanghai}"
    )
    public void deleteExpiredSessions() {
        LocalDateTime cutoff = LocalDateTime.now(
                ZoneId.of(properties.getZone())
        ).minusDays(properties.getDays());
        int totalDeleted = 0;

        try {
            for (int batch = 0;
                 batch < properties.getMaxBatchesPerRun();
                 batch++) {
                int deleted = chatSessionService.deleteExpiredSessions(
                        cutoff,
                        properties.getBatchSize()
                );
                totalDeleted += deleted;
                if (deleted < properties.getBatchSize()) {
                    break;
                }
            }
        } catch (RuntimeException exception) {
            log.error(
                    "会话保留策略清理失败: cutoff={}, deletedBeforeFailure={}",
                    cutoff,
                    totalDeleted,
                    exception
            );
            return;
        }

        if (totalDeleted > 0) {
            log.info(
                    "会话保留策略清理完成: cutoff={}, deleted={}",
                    cutoff,
                    totalDeleted
            );
        } else {
            log.debug("会话保留策略检查完成: cutoff={}, deleted=0", cutoff);
        }
    }
}
