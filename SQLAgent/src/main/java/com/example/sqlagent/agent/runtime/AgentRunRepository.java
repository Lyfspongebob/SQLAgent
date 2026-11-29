package com.example.sqlagent.agent.runtime;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AgentRunRepository extends JpaRepository<AgentRun, String> {
    Optional<AgentRun> findTopByUserIdAndSessionIdOrderByStartedAtDesc(
            Long userId,
            Long sessionId
    );

    List<AgentRun> findByUserIdAndSessionId(
            Long userId,
            Long sessionId
    );
}
