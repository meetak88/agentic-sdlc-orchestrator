package org.sdlcagents.core.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/**
 * Dev <-> Test loop: when a stage with a feedback target fails, the target (e.g.
 * implement) and everything downstream of it are reset and re-run with the
 * failure as feedback, until the target has run its maximum number of times.
 */
final class FeedbackLoop {

    private final StageGraph graph;
    private final WorkflowContext ctx;
    private final RunLedger ledger;

    FeedbackLoop(StageGraph graph, WorkflowContext ctx, RunLedger ledger) {
        this.graph = graph;
        this.ctx = ctx;
        this.ledger = ledger;
    }

    /** Returns true if the failure was turned into another loop; false if the loop is exhausted. */
    boolean tryLoop(StageDefinition failed, String error) {
        String target = failed.feedbackTarget();
        int runs = ledger.runs(target);
        if (ledger.status(target) == StageStatus.PENDING) {
            ctx.addFeedback(target, failed.name() + " failed: " + error);
            return true;
        }
        if (runs >= failed.maxFeedbackRuns()) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("from", failed.name());
            data.put("to", target);
            data.put("target_runs", runs);
            data.put("max_runs", failed.maxFeedbackRuns());
            ctx.services().audit().record("feedback_exhausted", failed.name(), data);
            return false;
        }
        ctx.services().metrics().feedbackLoop();
        ctx.addFeedback(target, failed.name() + " failed: " + error);
        List<String> reset = new ArrayList<>();
        reset.add(target);
        reset.addAll(graph.descendants(target));
        for (String name : reset) {
            ctx.removeOutput(name);
            ctx.forgetDecisions(name);
            ledger.reset(name);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("from", failed.name());
        data.put("to", target);
        data.put("target_runs", runs);
        data.put("max_runs", failed.maxFeedbackRuns());
        data.put("reason", error);
        data.put("reset", reset);
        ctx.services().audit().record("feedback_loop", failed.name(), data);
        return true;
    }
}
