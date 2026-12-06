package org.sdlcagents.core.engine;

import java.util.List;
import java.util.Map;

import org.sdlcagents.core.context.DecisionRecord;
import org.sdlcagents.core.context.StageInsertRequest;

/** Persisted state of a run, written after every stage and at the end of each invocation. */
public record WorkflowSnapshot(
        String runId,
        String scenario,
        RunStatus status,
        String stopReason,
        Map<String, List<String>> graph,
        Map<String, StageRecord> stages,
        Map<String, Map<String, Object>> outputs,
        List<DecisionRecord> decisions,
        List<StageInsertRequest> insertedStages,
        Map<String, String> answers,
        Map<String, List<String>> feedback,
        Map<String, Integer> stageRuns,
        String updatedAt) {
}
