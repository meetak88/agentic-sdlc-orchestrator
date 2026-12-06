package org.sdlcagents.core.approval;

/** What a stage asks a human to approve. The stage output is the evidence. */
public record ApprovalRequest(String checkpoint, String summary) {
}
