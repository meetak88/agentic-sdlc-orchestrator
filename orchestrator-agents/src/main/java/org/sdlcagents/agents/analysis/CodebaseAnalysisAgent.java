package org.sdlcagents.agents.analysis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;

/** Code Analyzer (brownfield): scans the sources, then asks which files the change impacts. */
public final class CodebaseAnalysisAgent implements StageAgent {

    private static final String INSTRUCTIONS = """
            You analyse an existing Java code base before it is changed.
            From the scanned facts, name the existing files the requirement impacts, why, and the risks of changing them.
            Only name files that appear in the file list.
            """;

    public record Impact(String summary, List<String> impactedFiles, List<String> risks) {
        public Impact {
            impactedFiles = Outputs.copy(impactedFiles);
            risks = Outputs.copy(risks);
        }
    }

    private final AgentModel model;

    public CodebaseAnalysisAgent(AgentModel model) {
        this.model = model;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        CodebaseSummary facts = CodebaseScanner.scan(BaselineView.of(ctx));
        String request = "Requirement:\n" + ctx.requirement() + "\n\nScanned facts:\n" + Outputs.of(facts);
        Impact impact = model.ask("codebase_analysis", ctx, INSTRUCTIONS, request, Impact.class);
        List<String> impacted = new ArrayList<>();
        for (String file : impact.impactedFiles()) {
            if (facts.files().contains(file)) {
                impacted.add(file);
            }
        }
        ctx.decide("codebase_analysis", impacted.size() + " existing files impacted", impact.summary(), List.of());
        Map<String, Object> out = new LinkedHashMap<>(Outputs.of(facts));
        out.put("impactedFiles", impacted);
        out.put("risks", impact.risks());
        out.put("summary", impact.summary());
        ctx.writeArtifact("codebase_analysis.json", out);
        return out;
    }
}
