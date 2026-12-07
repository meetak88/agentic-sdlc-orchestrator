package org.sdlcagents.app.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalRecord;

/** The current decision on one checkpoint of one run. */
@Entity
@Table(name = "approval_decision")
public class ApprovalEntity {

    @Id
    private String id;
    private String checkpoint;
    private String decision;
    private String approver;
    @Column(length = 2000)
    private String note;
    private String evidenceHash;
    @Column(name = "decided_at")
    private String timestamp;
    private boolean autoApproved;

    protected ApprovalEntity() {
    }

    public ApprovalEntity(String runId, ApprovalRecord r) {
        this.id = key(runId, r.checkpoint());
        this.checkpoint = r.checkpoint();
        this.decision = r.decision().name();
        this.approver = r.approver();
        this.note = r.note();
        this.evidenceHash = r.evidenceHash();
        this.timestamp = r.timestamp();
        this.autoApproved = r.autoApproved();
    }

    static String key(String runId, String checkpoint) {
        return runId + "/" + checkpoint;
    }

    public ApprovalRecord toRecord() {
        return new ApprovalRecord(checkpoint, ApprovalDecision.valueOf(decision), approver, note, evidenceHash, timestamp,
                autoApproved);
    }
}
