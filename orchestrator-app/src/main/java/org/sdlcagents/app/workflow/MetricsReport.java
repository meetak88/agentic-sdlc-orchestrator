package org.sdlcagents.app.workflow;

import java.util.List;

import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.metrics.MetricsSummary;

/** Metrics of a run: one summary per engine invocation (a run resumed twice has three). */
public record MetricsReport(String runId, String scenario, RunStatus status, List<MetricsSummary> invocations) {
}
