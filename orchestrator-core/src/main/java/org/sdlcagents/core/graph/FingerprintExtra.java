package org.sdlcagents.core.graph;

import org.sdlcagents.core.context.WorkflowContext;

/** Extra input folded into a stage fingerprint (e.g. the workspace tree for codebase analysis). */
@FunctionalInterface
public interface FingerprintExtra {

    Object value(WorkflowContext ctx);
}
