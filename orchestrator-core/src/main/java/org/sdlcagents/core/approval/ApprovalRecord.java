package org.sdlcagents.core.approval;

/** A decision bound to the hash of the evidence the approver saw. */
public record ApprovalRecord(String checkpoint, ApprovalDecision decision, String approver, String note,
                             String evidenceHash, String timestamp) {
}
