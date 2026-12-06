package org.sdlcagents.core.graph;

import java.util.Map;
import java.util.Optional;

import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.context.WorkflowContext;

/** Decides, from a stage's output, whether a human must approve it before the run continues. */
@FunctionalInterface
public interface ApprovalRule {

    Optional<ApprovalRequest> evaluate(WorkflowContext ctx, Map<String, Object> output);
}
