package org.sdlcagents.agents.analysis;

import java.nio.file.Files;
import java.util.Map;
import java.util.TreeMap;

import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;

/**
 * The code as it was before this run changed it: the baseline snapshot once something has been
 * written, otherwise the workspace. Analysis reads this, so its fingerprint does not change just
 * because the run has since written code (which would force needless re-planning on resume).
 */
public final class BaselineView {

    private BaselineView() {
    }

    public static Workspace of(WorkflowContext ctx) {
        GuardedWriter writer = ctx.services().writer();
        if (Files.isDirectory(writer.baselineDir())) {
            return new Workspace(writer.baselineDir());
        }
        return writer.workspace();
    }

    public static boolean hasJavaSources(WorkflowContext ctx) {
        return of(ctx).listFiles().stream().anyMatch(f -> f.endsWith(".java"));
    }

    public static String treeHash(WorkflowContext ctx) {
        Workspace view = of(ctx);
        Map<String, String> hashes = new TreeMap<>();
        for (String file : view.listFiles()) {
            if (file.endsWith(".java") || file.endsWith(".xml") || file.endsWith(".yml") || file.endsWith(".sql")) {
                hashes.put(file, CanonicalJson.sha256(view.read(file)));
            }
        }
        return CanonicalJson.fingerprint(hashes);
    }
}
