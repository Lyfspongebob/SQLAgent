package com.example.sqlagent.agent.runtime;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface AgentObservationRepository
        extends JpaRepository<AgentObservation, Long> {

    @Query("""
            select observation
            from AgentObservation observation
            where observation.run.id = :runId
            order by observation.sequence asc
            """)
    List<AgentObservation> findByRunIdOrderBySequenceAsc(
            @Param("runId") String runId
    );

    interface Summary {
        Long getId(); String getToolName(); String getSummary(); int getIteration(); boolean getSuccess();
    }
    // Updating working memory after each tool must not re-load all previous LONGTEXT result sets.
    @Query("""
            select o.id as id, o.toolName as toolName, o.summary as summary, o.iteration as iteration, o.success as success
            from AgentObservation o where o.run.id=:runId order by o.sequence desc
            """)
    List<Summary> recentSummaries(@Param("runId") String runId, org.springframework.data.domain.Pageable page);

    @Modifying
    @Query("""
            delete from AgentObservation observation
            where observation.run.id in :runIds
            """)
    void deleteByRunIdIn(@Param("runIds") Collection<String> runIds);
}
