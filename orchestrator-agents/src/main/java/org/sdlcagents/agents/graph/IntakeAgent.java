package org.sdlcagents.agents.graph;

import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.analysis.BaselineView;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;

/** Records the request and whether there is existing code to change. */
public final class IntakeAgent implements StageAgent {

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        String mode = BaselineView.hasJavaSources(ctx) ? "brownfield" : "greenfield";
        ctx.decide("intake", "Treat request as " + mode, "based on the Java sources in the workspace", List.of());
        ctx.writeArtifact("requirement.txt", ctx.requirement());
        return Map.of("mode", mode, "requirement", ctx.requirement());
    }
}
