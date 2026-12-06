package org.sdlcagents.core.context;

import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.GuardedWriter;

/** Control-plane services a run uses. Agents may read them; only the engine and the writer act on them. */
public record WorkflowServices(
        PolicyEngine policy,
        ApprovalGateway approvals,
        AuditLog audit,
        RunMetrics metrics,
        GuardedWriter writer) {
}
