package org.sdlcagents.core.approval;

import java.util.Set;
import java.util.TreeSet;

/**
 * What a stage asks a human to approve. The stage output plus the grants are the evidence.
 *
 * @param grantPaths        protected paths the approval unlocks for writing (e.g. {@code pom.xml})
 * @param grantDependencies new dependencies ({@code groupId:artifactId}) the approval allows
 */
public record ApprovalRequest(String checkpoint, String summary, Set<String> grantPaths,
                              Set<String> grantDependencies) {

    public ApprovalRequest {
        grantPaths = new TreeSet<>(grantPaths);
        grantDependencies = new TreeSet<>(grantDependencies);
    }

    public ApprovalRequest(String checkpoint, String summary) {
        this(checkpoint, summary, Set.of(), Set.of());
    }

    public boolean hasGrants() {
        return !grantPaths.isEmpty() || !grantDependencies.isEmpty();
    }
}
