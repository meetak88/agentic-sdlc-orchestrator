package org.sdlcagents.core.engine;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.workspace.GuardedWriter;

/**
 * Synchronised rollback: a failing stage only requests it. The engine performs it
 * once nothing is running (restoring under a running test would corrupt it), then
 * invalidates everything that was built on the restored code.
 */
final class RollbackCoordinator {

    private final StageGraph graph;
    private final WorkflowContext ctx;
    private final RunLedger ledger;
    private final String anchor;

    RollbackCoordinator(StageGraph graph, WorkflowContext ctx, RunLedger ledger, String anchor) {
        this.graph = graph;
        this.ctx = ctx;
        this.ledger = ledger;
        this.anchor = anchor;
    }

    void request(String stage, String reason) {
        ledger.requestRollback(stage, reason);
        ctx.services().audit().record("rollback_requested", stage, Map.of("reason", reason));
    }

    void performIfRequested() {
        List<RunLedger.RollbackRequest> requests = ledger.takeRollbackRequests();
        if (requests.isEmpty()) {
            return;
        }
        GuardedWriter writer = ctx.services().writer();
        if (writer == null || !Files.exists(writer.baselineDir())) {
            ctx.services().audit().record("rollback_skipped", requests.get(0).stage(),
                    Map.of("reason", "no baseline snapshot (nothing was changed)"));
            return;
        }
        writer.workspace().restore(writer.baselineDir());
        writer.changeLog().clear();
        ctx.services().metrics().rollback();
        List<String> reasons = new ArrayList<>();
        for (RunLedger.RollbackRequest r : requests) {
            reasons.add(r.stage() + ": " + r.reason());
            ctx.services().metrics().recovered(r.stage());
        }
        List<String> invalidated = new ArrayList<>();
        if (graph.contains(anchor)) {
            invalidated.add(anchor);
            invalidated.addAll(graph.descendants(anchor));
        }
        for (String name : invalidated) {
            ctx.removeOutput(name);
            ledger.markRolledBack(name);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reasons", reasons);
        data.put("restored_from", "snapshots/baseline");
        data.put("invalidated", invalidated);
        ctx.services().audit().record("rollback", requests.get(0).stage(), data);
    }
}
