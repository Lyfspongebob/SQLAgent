package com.example.sqlagent.agent.context;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AgentContextStateRepository
        extends JpaRepository<AgentContextState, Long> {

    @Query("""
            select state
            from AgentContextState state
            where state.user.userId = :userId
              and state.session.id = :sessionId
            """)
    Optional<AgentContextState> findByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    @Modifying
    @Query("""
            delete from AgentContextState state
            where state.user.userId = :userId
              and state.session.id = :sessionId
            """)
    void deleteByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );
}
