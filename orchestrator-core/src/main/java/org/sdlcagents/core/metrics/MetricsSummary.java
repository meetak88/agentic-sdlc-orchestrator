package org.sdlcagents.core.metrics;

import java.util.List;
import java.util.Map;

/** Per-invocation reliability report, saved as JSON with each run. Nullable numbers mean "no data". */
public record MetricsSummary(
        double endToEndSeconds,
        int stagesExecuted,
        Double stageSuccessRate,
        int attempts,
        int failures,
        int retries,
        double retryRate,
        int fallbacks,
        int rollbacks,
        int policyBlocks,
        Map<String, Integer> approvals,
        int replans,
        int feedbackLoops,
        int reusedStages,
        Double mttrSeconds,
        List<String> unrecoveredIncidents,
        Map<String, Double> stageLatencySeconds) {
}
