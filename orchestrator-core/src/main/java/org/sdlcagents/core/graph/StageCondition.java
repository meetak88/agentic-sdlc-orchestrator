package org.sdlcagents.core.graph;

import org.sdlcagents.core.context.WorkflowContext;

/** When false the stage is skipped (e.g. codebase analysis only for brownfield). */
@FunctionalInterface
public interface StageCondition {

    boolean test(WorkflowContext ctx);
}
