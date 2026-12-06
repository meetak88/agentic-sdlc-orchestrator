package org.sdlcagents.core.approval;

import java.util.Map;
import java.util.Optional;

public interface ApprovalStore {

    Optional<ApprovalRecord> decision(String runId, String checkpoint);

    void saveDecision(String runId, ApprovalRecord record);

    Map<String, PendingApproval> pending(String runId);

    void savePending(String runId, PendingApproval pending);

    void removePending(String runId, String checkpoint);
}
