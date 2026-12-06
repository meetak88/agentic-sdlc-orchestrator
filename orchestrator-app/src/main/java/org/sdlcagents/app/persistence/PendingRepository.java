package org.sdlcagents.app.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PendingRepository extends JpaRepository<PendingEntity, String> {

    List<PendingEntity> findByRunId(String runId);
}
