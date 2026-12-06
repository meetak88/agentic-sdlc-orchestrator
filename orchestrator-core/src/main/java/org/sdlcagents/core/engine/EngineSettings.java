package org.sdlcagents.core.engine;

import java.time.Duration;

/**
 * @param maxWorkers     threads for stages that run in parallel
 * @param initialBackoff first retry delay; doubles on each retry
 * @param rollbackAnchor stage whose output (and everything downstream) is invalidated by a rollback
 * @param agentVersion   prompt/model version folded into every fingerprint
 */
public record EngineSettings(int maxWorkers, Duration initialBackoff, int recursionLimit, String rollbackAnchor,
                             String agentVersion) {

    public static EngineSettings defaults() {
        return new EngineSettings(4, Duration.ofMillis(50), 1000, "implement", "1");
    }

    public EngineSettings withInitialBackoff(Duration value) {
        return new EngineSettings(maxWorkers, value, recursionLimit, rollbackAnchor, agentVersion);
    }

    public EngineSettings withAgentVersion(String value) {
        return new EngineSettings(maxWorkers, initialBackoff, recursionLimit, rollbackAnchor, value);
    }
}
