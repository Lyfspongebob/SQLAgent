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

    @Modifying
    @Query("""
            delete from AgentObservation observation
            where observation.run.id in :runIds
            """)
    void deleteByRunIdIn(@Param("runIds") Collection<String> runIds);
}
