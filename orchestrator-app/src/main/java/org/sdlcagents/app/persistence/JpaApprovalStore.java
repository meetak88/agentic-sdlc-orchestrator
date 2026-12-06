package org.sdlcagents.app.persistence;

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.ApprovalStore;
import org.sdlcagents.core.approval.PendingApproval;
import org.springframework.stereotype.Component;

@Component
public class JpaApprovalStore implements ApprovalStore {

    private final ApprovalRepository decisions;
    private final PendingRepository pendingRows;

    public JpaApprovalStore(ApprovalRepository decisions, PendingRepository pendingRows) {
        this.decisions = decisions;
        this.pendingRows = pendingRows;
    }

    @Override
    public Optional<ApprovalRecord> decision(String runId, String checkpoint) {
        return decisions.findById(ApprovalEntity.key(runId, checkpoint)).map(row -> row.toRecord());
    }

    @Override
    public void saveDecision(String runId, ApprovalRecord record) {
        decisions.save(new ApprovalEntity(runId, record));
    }

    @Override
    public Map<String, PendingApproval> pending(String runId) {
        Map<String, PendingApproval> out = new TreeMap<>();
        for (PendingEntity row : pendingRows.findByRunId(runId)) {
            PendingApproval p = row.toPending();
            out.put(p.checkpoint(), p);
        }
        return out;
    }

    @Override
    public void savePending(String runId, PendingApproval pending) {
        pendingRows.save(new PendingEntity(runId, pending));
    }

    @Override
    public void removePending(String runId, String checkpoint) {
        pendingRows.deleteById(ApprovalEntity.key(runId, checkpoint));
    }
}
