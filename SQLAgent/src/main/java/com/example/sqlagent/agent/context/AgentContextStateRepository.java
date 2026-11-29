package com.example.sqlagent.agent.context;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AgentContextStateRepository
        extends JpaRepository<AgentContextState, Long> {

    Optional<AgentContextState> findByUserIdAndSessionId(
            Long userId,
            Long sessionId
    );

    void deleteByUserIdAndSessionId(Long userId, Long sessionId);
}
