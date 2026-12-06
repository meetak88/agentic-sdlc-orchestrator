package org.sdlcagents.agents.implementation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.policy.PolicyFinding;
import org.sdlcagents.core.workspace.Edit;

/**
 * Coding Agent. Asks for edits to the planned code and test files and hands them to the guarded
 * writer, which runs the policy engine before anything touches the disk.
 */
public final class ImplementationAgent implements StageAgent {

    private static final String INSTRUCTIONS = """
            You are the coding agent. Return file edits for exactly the files listed, no others.
            op is CREATE for a new file, REPLACE (find must occur exactly once) or APPEND for an existing one.
            Write Java 21 and Spring Boot 4 code with constructor injection and braces on every if.
            Only add dependencies the approved plan declares. Never hard-code secrets, run OS commands,
            call System.exit, build SQL by concatenation, disable TLS checks or open CORS to every origin.
            Store only hashed client addresses.
            """;

    private final AgentModel model;

    public ImplementationAgent(AgentModel model) {
        this.model = model;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        List<String> files = PlannedFiles.code(ctx);
        String request = "Requirement:\n" + ctx.requirement()
                + "\n\nDesign:\n" + ctx.output("design")
                + "\n\nPlan:\n" + ctx.output("plan")
                + "\n\nFailures from earlier attempts:\n" + String.join("\n", ctx.feedbackFor("implement"))
                + "\n\nFiles:\n" + PlannedFiles.contents(ctx, files);
        EditSet proposed = model.ask("implementation", ctx, INSTRUCTIONS, request, EditSet.class);
        List<Edit> edits = proposed.toEdits("implement", files);
        List<PolicyFinding> warnings = ctx.services().writer().apply("implement", edits);

        List<String> written = new ArrayList<>();
        Map<String, String> hashes = new LinkedHashMap<>();
        for (Edit e : edits) {
            if (!written.contains(e.path())) {
                written.add(e.path());
                hashes.put(e.path(), CanonicalJson.sha256(ctx.services().writer().workspace().read(e.path())));
            }
        }
        ctx.decide("implement", "Wrote " + written.size() + " files", proposed.notes(), ctx.decisionsFor("plan"));
        return Map.of("files", written, "contentHash", CanonicalJson.fingerprint(hashes), "warnings", warnings.size());
    }
}
