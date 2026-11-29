package com.example.sqlagent.agent.context;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 管理每个会话的上下文水位线。
 *
 * <p>contextVersion 每执行一轮递增；summaryVersion 只在滚动摘要内容变化时递增。
 * 两个版本分开后，可以区分“上下文重新组装”和“摘要确实更新”两种变化。</p>
 */
@Service
public class AgentContextStateService {
    private final AgentContextStateRepository repository;

    public AgentContextStateService(
            AgentContextStateRepository repository
    ) {
        this.repository = repository;
    }

    @Transactional
    public AgentContextState getOrCreate(Long userId, Long sessionId) {
        return repository.findByUserIdAndSessionId(userId, sessionId)
                .orElseGet(() -> repository.save(
                        initialState(userId, sessionId)
                ));
    }

    public AgentContextState get(Long stateId) {
        return require(stateId);
    }

    @Transactional
    public AgentContextState beginContextVersion(Long stateId) {
        AgentContextState state = require(stateId);
        state.setContextVersion(state.getContextVersion() + 1);
        state.setUpdateTime(LocalDateTime.now());
        return repository.save(state);
    }

    @Transactional
    public AgentContextState updateSummary(
            Long stateId,
            String summary,
            Long coveredThroughMessageId,
            int coveredMessageCount
    ) {
        AgentContextState state = require(stateId);
        state.setRollingSummary(summary);
        state.setSummaryCoveredMessageId(coveredThroughMessageId);
        state.setSummaryCoveredMessageCount(coveredMessageCount);
        state.setSummaryVersion(state.getSummaryVersion() + 1);
        state.setUpdateTime(LocalDateTime.now());
        return repository.save(state);
    }

    @Transactional
    public AgentContextState updateLastRun(
            Long stateId,
            String runId,
            String taskState,
            LocalDateTime taskUpdatedAt
    ) {
        AgentContextState state = require(stateId);
        state.setLastRunId(runId);
        state.setLastTaskState(taskState);
        state.setLastTaskUpdatedAt(taskUpdatedAt);
        state.setUpdateTime(LocalDateTime.now());
        return repository.save(state);
    }

    private AgentContextState require(Long stateId) {
        return repository.findById(stateId)
                .orElseThrow(() -> new IllegalStateException(
                        "Agent 上下文状态不存在"
                ));
    }

    private AgentContextState initialState(
            Long userId,
            Long sessionId
    ) {
        AgentContextState state = new AgentContextState();
        state.setUserId(userId);
        state.setSessionId(sessionId);
        state.setContextVersion(0);
        state.setSummaryVersion(0);
        state.setSummaryCoveredMessageCount(0);
        state.setCreateTime(LocalDateTime.now());
        state.setUpdateTime(state.getCreateTime());
        return state;
    }
}
