package org.sdlcagents.agents.planning;

import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.graph.PlanTask;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.policy.PolicyEngine;

/** The plan stage as the orchestrator runs it: planner, completeness gate, design_approval. */
public final class PlanStage {

    public static final String CHECKPOINT = "design_approval";

    private PlanStage() {
    }

    /** The caller adds the dependencies (normally {@code design}) and builds. */
    public static StageDefinition.Builder builder(StageAgent planner, PolicyEngine policy) {
        return StageDefinition.builder("plan", planner)
                .usesInputs(true)
                .maxRetries(2)
                .retryOnGateFailure(true)
                .exitGate("approval request is complete", new PlanCompletenessGate(policy))
                .approval((ctx, output) -> Optional.of(approvalRequest(output)));
    }

    static ApprovalRequest approvalRequest(Map<String, Object> output) {
        Plan plan = Plan.from(output);
        StringBuilder summary = new StringBuilder(plan.summary()).append("\n\nTasks:\n");
        for (PlanTask t : plan.tasks()) {
            summary.append("- ").append(t.id()).append(' ').append(t.title()).append(' ').append(t.files()).append('\n');
        }
        summary.append("\nProtected paths: ").append(plan.protectedPaths())
                .append("\nNew dependencies: ").append(plan.newDependencies());
        return new ApprovalRequest(CHECKPOINT, summary.toString(), new TreeSet<>(plan.protectedPaths()),
                new TreeSet<>(plan.newDependencies()));
    }
}
