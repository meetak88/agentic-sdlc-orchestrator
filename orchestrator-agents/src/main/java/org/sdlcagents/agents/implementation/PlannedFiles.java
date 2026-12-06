package org.sdlcagents.agents.implementation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.sdlcagents.agents.planning.Plan;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.PlanTask;

/** Splits the approved plan's files between the coding agent and the docs agent. */
public final class PlannedFiles {

    private PlannedFiles() {
    }

    public static boolean isDocumentation(String path) {
        return path.endsWith(".md") || path.equals("openapi.yaml") || path.startsWith("docs/");
    }

    public static List<String> code(WorkflowContext ctx) {
        return select(ctx, false);
    }

    public static List<String> documentation(WorkflowContext ctx) {
        return select(ctx, true);
    }

    private static List<String> select(WorkflowContext ctx, boolean documentation) {
        Set<String> files = new TreeSet<>();
        for (PlanTask task : Plan.from(ctx.output("plan")).tasks()) {
            for (String file : task.files()) {
                if (isDocumentation(file) == documentation) {
                    files.add(file);
                }
            }
        }
        return new ArrayList<>(files);
    }

    /** Current content of the files, so a model can write exact edits. */
    public static String contents(WorkflowContext ctx, List<String> files) {
        StringBuilder sb = new StringBuilder();
        for (String file : files) {
            String text = ctx.services().writer().workspace().read(file);
            sb.append("=== ").append(file).append(text == null ? " (does not exist yet)\n" : "\n" + text + "\n");
        }
        return sb.toString();
    }
}
