package org.sdlcagents.app.workflow;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.audit.AuditStore;
import org.springframework.stereotype.Component;

/**
 * One {@link AuditLog} per run in this process. The engine and an operator halting the same run must
 * share it, or they would both write the next sequence number and break the chain.
 */
@Component
public class AuditLogs {

    private final AuditStore store;
    private final Map<String, AuditLog> byRun = new ConcurrentHashMap<>();

    public AuditLogs(AuditStore store) {
        this.store = store;
    }

    public AuditLog of(String runId) {
        synchronized (byRun) {
            if (!byRun.containsKey(runId)) {
                byRun.put(runId, new AuditLog(runId, store));
            }
            return byRun.get(runId);
        }
    }
}
