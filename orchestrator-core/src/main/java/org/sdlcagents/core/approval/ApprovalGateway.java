package org.sdlcagents.core.approval;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Human approval checkpoints for one run. An approval is bound to the hash of the
 * evidence it was given for: if a re-plan changes the evidence, the earlier
 * decision no longer counts and the checkpoint is asked again.
 * A checkpoint with no decision is PENDING: the engine safe-stops and the run is
 * resumed after a human decides through the REST API.
 */
public final class ApprovalGateway {

    private final String runId;
    private final ApprovalStore store;
    private final Map<String, ApprovalRecord> preapprovals;

    /**
     * @param preapprovals standing decisions by checkpoint (unattended demos/CI). Their evidence hash
     *                     is ignored; they are recorded against the evidence they are applied to.
     */
    public ApprovalGateway(String runId, ApprovalStore store, Map<String, ApprovalRecord> preapprovals) {
        this.runId = runId;
        this.store = store;
        this.preapprovals = new TreeMap<>(preapprovals);
    }

    public ApprovalGateway(String runId, ApprovalStore store) {
        this(runId, store, Map.of());
    }

    /** Returns APPROVED / DENIED for this evidence, or a PENDING record. */
    public synchronized ApprovalRecord request(String checkpoint, String summary, String evidenceHash) {
        Optional<ApprovalRecord> existing = store.decision(runId, checkpoint);
        if (existing.isPresent() && evidenceHash.equals(existing.get().evidenceHash())) {
            return existing.get();
        }
        if (preapprovals.containsKey(checkpoint)) {
            ApprovalRecord pre = preapprovals.get(checkpoint);
            return record(checkpoint, pre.decision(), pre.approver(), pre.note(), evidenceHash, true);
        }
        return new ApprovalRecord(checkpoint, ApprovalDecision.PENDING, null, summary, evidenceHash, now(), false);
    }

    public synchronized void markPending(String checkpoint, String stage, String evidenceHash, String summary) {
        store.savePending(runId, new PendingApproval(checkpoint, stage, evidenceHash, summary));
    }

    public Map<String, PendingApproval> pending() {
        return store.pending(runId);
    }

    /** A decision on a pending request made by a script (a demo), recorded as automatic. */
    public synchronized ApprovalRecord decidePendingScripted(String checkpoint, ApprovalDecision decision,
                                                             String approver, String note) {
        return decide(checkpoint, decision, approver, note, true);
    }

    /** A human decision on a pending request, bound to the evidence that was shown. */
    public synchronized ApprovalRecord decidePending(String checkpoint, ApprovalDecision decision, String approver,
                                                     String note) {
        return decide(checkpoint, decision, approver, note, false);
    }

    private ApprovalRecord decide(String checkpoint, ApprovalDecision decision, String approver, String note,
                                  boolean scripted) {
        if (decision == ApprovalDecision.PENDING) {
            throw new IllegalArgumentException("a decision must be APPROVED or DENIED");
        }
        if (approver == null || approver.isBlank()) {
            throw new IllegalArgumentException("an approval needs a named approver");
        }
        Map<String, PendingApproval> pending = store.pending(runId);
        if (!pending.containsKey(checkpoint)) {
            throw new IllegalStateException("no pending approval '" + checkpoint + "' (pending: " + pending.keySet() + ")");
        }
        ApprovalRecord entry = record(checkpoint, decision, approver, note, pending.get(checkpoint).evidenceHash(), scripted);
        store.removePending(runId, checkpoint);
        return entry;
    }

    public Optional<ApprovalRecord> decision(String checkpoint) {
        return store.decision(runId, checkpoint);
    }

    private ApprovalRecord record(String checkpoint, ApprovalDecision decision, String approver, String note,
                                  String evidenceHash, boolean autoApproved) {
        ApprovalRecord entry = new ApprovalRecord(checkpoint, decision, approver, note == null ? "" : note,
                evidenceHash, now(), autoApproved);
        store.saveDecision(runId, entry);
        return entry;
    }

    private static String now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }
}
