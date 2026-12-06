package org.sdlcagents.app.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import org.sdlcagents.core.approval.PendingApproval;

@Entity
@Table(name = "pending_approval")
public class PendingEntity {

    @Id
    private String id;
    private String runId;
    private String checkpoint;
    private String stage;
    private String evidenceHash;
    @Lob
    private String summary;

    protected PendingEntity() {
    }

    public PendingEntity(String runId, PendingApproval p) {
        this.id = ApprovalEntity.key(runId, p.checkpoint());
        this.runId = runId;
        this.checkpoint = p.checkpoint();
        this.stage = p.stage();
        this.evidenceHash = p.evidenceHash();
        this.summary = p.summary();
    }

    public PendingApproval toPending() {
        return new PendingApproval(checkpoint, stage, evidenceHash, summary);
    }
}
