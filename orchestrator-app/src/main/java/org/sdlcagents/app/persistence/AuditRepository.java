package org.sdlcagents.app.persistence;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/** Deliberately offers no update or delete: the audit table is append-only. */
public interface AuditRepository extends Repository<AuditEntity, Long> {

    AuditEntity save(AuditEntity entity);

    List<AuditEntity> findByRunIdOrderBySeq(String runId);

    Optional<AuditEntity> findFirstByRunIdOrderBySeqDesc(String runId);
}
