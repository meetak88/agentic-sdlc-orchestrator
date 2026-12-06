package org.sdlcagents.app.workflow;

import java.nio.file.Path;
import java.util.Map;

import org.sdlcagents.core.approval.PendingApproval;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;

/** The state of a run after one engine invocation. */
public record RunView(String runId, RunStatus status, String stopReason, Map<String, StageStatus> stages,
                      Map<String, PendingApproval> pendingApprovals, Path runDir) {
}
