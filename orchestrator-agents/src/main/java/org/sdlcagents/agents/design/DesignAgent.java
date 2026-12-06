package org.sdlcagents.agents.design;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;

/** Join point: designs from the requirements and, in brownfield, the code analysis. */
public final class DesignAgent implements StageAgent {

    private static final String INSTRUCTIONS = """
            You are the designer. Produce components that together cover every functional requirement id,
            the API and data changes, the design decisions with reasons and alternatives, and the risks.
            Stack: Java 21, Spring Boot 4, H2 with Flyway migrations, Spring Data JPA, Spring's simple cache.
            """;

    private final AgentModel model;

    public DesignAgent(AgentModel model) {
        this.model = model;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        String request = "Requirements:\n" + ctx.output("requirements")
                + "\n\nExisting code analysis (empty for greenfield):\n" + ctx.output("codebase_analysis");
        Design design = model.ask("design", ctx, INSTRUCTIONS, request, Design.class);
        List<String> basedOn = new ArrayList<>(ctx.decisionsFor("requirements"));
        basedOn.addAll(ctx.decisionsFor("codebase_analysis"));
        for (Design.Choice c : design.decisions()) {
            ctx.decide("design", c.decision(), c.reason(), basedOn, c.alternatives(), "agent");
        }
        ctx.writeArtifact("design.json", design);
        return Outputs.of(design);
    }
}
