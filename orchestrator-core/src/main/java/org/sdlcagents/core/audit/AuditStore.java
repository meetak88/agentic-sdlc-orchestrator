package org.sdlcagents.core.audit;

import java.util.List;
import java.util.Optional;

/** Persistence for the audit chain. Implementations must only ever append. */
public interface AuditStore {

    void append(AuditEvent event);

    /** All events of a run in sequence order. */
    List<AuditEvent> events(String runId);

    Optional<AuditEvent> last(String runId);
}
