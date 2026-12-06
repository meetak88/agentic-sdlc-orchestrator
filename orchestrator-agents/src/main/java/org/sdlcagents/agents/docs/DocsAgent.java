package org.sdlcagents.agents.docs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.sdlcagents.agents.analysis.CodebaseScanner;
import org.sdlcagents.agents.analysis.CodebaseSummary;
import org.sdlcagents.agents.implementation.EditSet;
import org.sdlcagents.agents.implementation.PlannedFiles;
import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.workspace.Edit;

/** Updates the planned documentation (readme, OpenAPI contract) through the guarded writer. */
public final class DocsAgent implements StageAgent {

    private static final String INSTRUCTIONS = """
            You are the documentation agent. Return edits for exactly the documentation files listed.
            The OpenAPI file must describe every route of the code.
            """;
    private static final Pattern OPENAPI_PATH = Pattern.compile("(?m)^ {2}(/[^:\\s]*):");

    private final AgentModel model;

    public DocsAgent(AgentModel model) {
        this.model = model;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        List<String> files = PlannedFiles.documentation(ctx);
        if (files.isEmpty()) {
            return Map.of("files", List.of());
        }
        CodebaseSummary code = CodebaseScanner.scan(ctx.services().writer().workspace());
        String request = "Requirement:\n" + ctx.requirement() + "\n\nRoutes:\n" + code.routes()
                + "\n\nFiles:\n" + PlannedFiles.contents(ctx, files);
        EditSet proposed = model.ask("docs", ctx, INSTRUCTIONS, request, EditSet.class);
        List<Edit> edits = proposed.toEdits("docs", files);
        ctx.services().writer().apply("docs", edits);
        List<String> written = new ArrayList<>();
        for (Edit e : edits) {
            written.add(e.path());
        }
        ctx.decide("docs", "Updated " + written, proposed.notes(), ctx.decisionsFor("implement"));
        return Map.of("files", written);
    }

    /** Exit gate: every route in the code appears in {@code openapi.yaml}. */
    public static GateResult contractCoversRoutes(WorkflowContext ctx) {
        String openapi = ctx.services().writer().workspace().read("openapi.yaml");
        if (openapi == null) {
            return GateResult.fail("openapi.yaml is missing");
        }
        Set<String> documented = new TreeSet<>();
        Matcher m = OPENAPI_PATH.matcher(openapi.replace("\r\n", "\n"));
        while (m.find()) {
            documented.add(m.group(1));
        }
        Set<String> missing = new TreeSet<>();
        for (CodebaseSummary.Route route : CodebaseScanner.scan(ctx.services().writer().workspace()).routes()) {
            if (!documented.contains(route.path())) {
                missing.add(route.path());
            }
        }
        if (!missing.isEmpty()) {
            return GateResult.fail("routes missing from openapi.yaml: " + missing);
        }
        return GateResult.pass("every route is documented");
    }
}
