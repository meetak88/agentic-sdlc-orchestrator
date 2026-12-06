package org.sdlcagents.core.context;

import java.util.ArrayList;
import java.util.List;

import org.sdlcagents.core.policy.PolicyFinding;

/** A change was rejected by policy before it touched the workspace. Never retried. */
public class PolicyViolationException extends RuntimeException {

    private final List<PolicyFinding> findings;

    public PolicyViolationException(List<PolicyFinding> findings) {
        super(describe(findings));
        this.findings = List.copyOf(findings);
    }

    public List<PolicyFinding> findings() {
        return findings;
    }

    private static String describe(List<PolicyFinding> findings) {
        List<String> parts = new ArrayList<>();
        for (PolicyFinding f : findings) {
            parts.add(f.rule() + ": " + f.message() + " (" + f.path() + ")");
        }
        return String.join("; ", parts);
    }
}
