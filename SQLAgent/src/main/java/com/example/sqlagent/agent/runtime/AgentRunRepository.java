package com.example.sqlagent.agent.runtime;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AgentRunRepository extends JpaRepository<AgentRun, String> {
    @Query("""
            select run
            from AgentRun run
            where run.user.userId = :userId
              and run.session.id = :sessionId
            order by run.startedAt desc
            """)
    List<AgentRun> findRecentRuns(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId,
            Pageable pageable
    );

    @Query("""
            select run
            from AgentRun run
            where run.user.userId = :userId
              and run.session.id = :sessionId
            """)
    List<AgentRun> findByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );

    @Modifying(flushAutomatically = true)
    @Query("""
            delete from AgentRun run
            where run.user.userId = :userId
              and run.session.id = :sessionId
            """)
    void deleteByUserIdAndSessionId(
            @Param("userId") Long userId,
            @Param("sessionId") Long sessionId
    );
}
