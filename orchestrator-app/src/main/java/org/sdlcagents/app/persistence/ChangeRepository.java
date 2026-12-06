package org.sdlcagents.app.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface ChangeRepository extends JpaRepository<ChangeRow, Long> {

    List<ChangeRow> findByRunIdOrderById(String runId);

    @Transactional
    void deleteByRunIdAndStage(String runId, String stage);

    @Transactional
    void deleteByRunId(String runId);
}
