package com.example.sqlagent.agent.runtime;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

public interface AgentContextSnapshotRepository
        extends JpaRepository<AgentContextSnapshot, Long> {

    @Modifying
    @Query("""
            delete from AgentContextSnapshot snapshot
            where snapshot.run.id in :runIds
            """)
    void deleteByRunIdIn(@Param("runIds") Collection<String> runIds);
}
