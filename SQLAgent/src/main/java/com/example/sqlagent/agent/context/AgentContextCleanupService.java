package com.example.sqlagent.agent.context;

import com.example.sqlagent.agent.runtime.AgentContextSnapshotRepository;
import com.example.sqlagent.agent.runtime.AgentObservationRepository;
import com.example.sqlagent.agent.runtime.AgentRun;
import com.example.sqlagent.agent.runtime.AgentRunRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AgentContextCleanupService {
    private final AgentContextStateRepository stateRepository;
    private final AgentRunRepository runRepository;
    private final AgentObservationRepository observationRepository;
    private final AgentContextSnapshotRepository snapshotRepository;

    public AgentContextCleanupService(
            AgentContextStateRepository stateRepository,
            AgentRunRepository runRepository,
            AgentObservationRepository observationRepository,
            AgentContextSnapshotRepository snapshotRepository
    ) {
        this.stateRepository = stateRepository;
        this.runRepository = runRepository;
        this.observationRepository = observationRepository;
        this.snapshotRepository = snapshotRepository;
    }

    @Transactional
    public void deleteForSession(Long userId, Long sessionId) {
        // context state 的 last_run_id、summary_covered_message_id
        // 都指向后续要删除的数据，因此必须先删除状态行。
        stateRepository.deleteByUserIdAndSessionId(userId, sessionId);
        List<AgentRun> runs = runRepository.findByUserIdAndSessionId(
                userId,
                sessionId
        );
        List<String> runIds = runs.stream()
                .map(AgentRun::getId)
                .toList();
        if (!runIds.isEmpty()) {
            observationRepository.deleteByRunIdIn(runIds);
            snapshotRepository.deleteByRunIdIn(runIds);
            runRepository.deleteByUserIdAndSessionId(userId, sessionId);
        }
    }
}
