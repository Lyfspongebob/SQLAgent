package com.example.sqlagent.agent.runtime;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;

public interface AgentContextSnapshotRepository
        extends JpaRepository<AgentContextSnapshot, Long> {

    void deleteByRunIdIn(Collection<String> runIds);
}
