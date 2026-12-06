package org.sdlcagents.agents.requirements;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;

/** Packages the open assumptions and questions for the human {@code clarify} gate. No model call. */
public final class ClarifyAgent implements StageAgent {

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        RequirementsSpec spec = Outputs.read(ctx.output("requirements"), RequirementsSpec.class);
        StringBuilder summary = new StringBuilder(
                "The requirement is ambiguous. Approving accepts these defaults; or answer them by key and resume.\n");
        List<String> pending = new ArrayList<>();
        for (RequirementsSpec.Assumption a : spec.assumptions()) {
            if ("assumed".equals(a.status())) {
                pending.add(a.id());
                summary.append("- ").append(a.id()).append(" [").append(a.impact()).append("] (").append(a.key())
                        .append(") ").append(a.question()).append("\n    default: ").append(a.defaultValue()).append('\n');
            }
        }
        if (!spec.openQuestions().isEmpty()) {
            summary.append("Open questions:\n");
            for (String q : spec.openQuestions()) {
                summary.append("- ").append(q).append('\n');
            }
        }
        ctx.writeArtifact("clarifications.md", "# Clarifications\n\n" + summary);
        return Map.of("pendingAssumptions", pending, "openQuestions", spec.openQuestions(), "summary", summary.toString());
    }
}
