package org.sdlcagents.core.approval;

/**
 * A decision bound to the hash of the evidence the approver saw. {@code autoApproved} marks a standing
 * decision applied without a human looking at this run.
 */
public record ApprovalRecord(String checkpoint, ApprovalDecision decision, String approver, String note,
                             String evidenceHash, String timestamp, boolean autoApproved) {
}
