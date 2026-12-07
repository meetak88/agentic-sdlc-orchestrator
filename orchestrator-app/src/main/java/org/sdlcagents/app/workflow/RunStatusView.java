package org.sdlcagents.app.workflow;

import java.util.Map;

import org.sdlcagents.core.approval.PendingApproval;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;

/** What a caller of the API sees about a run. */
public record RunStatusView(String runId, String scenario, RunStatus status, String stopReason, boolean executing,
                            boolean autoApprove, String haltReason, Map<String, StageStatus> stages,
                            Map<String, PendingApproval> pendingApprovals) {
}
