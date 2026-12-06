package org.sdlcagents.core.context;

import java.util.List;

/**
 * One decision taken during a run, with its lineage: {@code basedOn} lists the ids
 * of the decisions it builds on (for example release -> tests -> implement -> plan).
 */
public record DecisionRecord(
        String id,
        String stage,
        String decision,
        String reason,
        List<String> basedOn,
        List<String> alternatives,
        String actor,
        String timestamp) {

    public DecisionRecord {
        basedOn = List.copyOf(basedOn);
        alternatives = List.copyOf(alternatives);
    }
}
