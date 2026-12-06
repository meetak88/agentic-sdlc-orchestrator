package org.sdlcagents.core.graph;

import org.sdlcagents.core.context.WorkflowContext;

@FunctionalInterface
public interface GateCheck {

    GateResult check(WorkflowContext ctx);
}
