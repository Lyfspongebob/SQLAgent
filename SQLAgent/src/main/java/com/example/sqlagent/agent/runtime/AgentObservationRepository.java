package com.example.sqlagent.agent.runtime;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface AgentObservationRepository
        extends JpaRepository<AgentObservation, Long> {

    List<AgentObservation> findByRunIdOrderBySequenceAsc(String runId);

    void deleteByRunIdIn(Collection<String> runIds);
}
