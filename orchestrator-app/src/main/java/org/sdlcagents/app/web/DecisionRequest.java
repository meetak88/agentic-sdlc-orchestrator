package org.sdlcagents.app.web;

/** {@code decision} is approve or deny (APPROVED / DENIED are accepted too). */
public record DecisionRequest(String decision, String approver, String note) {
}
