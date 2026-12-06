package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.context.DecisionRecord;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/** Governance 3: shared context persisted after every stage, with decision lineage. */
class PersistenceAndLineageTest {

    @TempDir
    Path tmp;

    /** Keeps every snapshot so the test can look at the state after each stage. */
    static final class RecordingStore implements WorkflowStateStore {
        final List<WorkflowSnapshot> saved = new ArrayList<>();

        @Override
        public synchronized void save(WorkflowSnapshot snapshot) {
            saved.add(snapshot);
        }

        @Override
        public synchronized Optional<WorkflowSnapshot> load(String runId) {
            if (saved.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(saved.get(saved.size() - 1));
        }
    }

    @Test
    void contextIsPersistedAfterEveryStage() {
        Harness h = new Harness(tmp);
        RecordingStore store = new RecordingStore();
        StageGraph g = new StageGraph()
                .add(h.simple("requirements").build())
                .add(h.simple("design", "requirements").build())
                .add(h.simple("plan", "design").build());
        h.newContext("req");
        WorkflowEngine engine = new WorkflowEngine(g, h.ctx, Map.of(), store, h.killSwitch, EngineSettings.defaults());

        assertEquals(RunStatus.COMPLETED, engine.run());

        assertEquals(4, store.saved.size(), "one snapshot per stage plus the final one");
        WorkflowSnapshot afterFirst = store.saved.get(0);
        assertEquals(RunStatus.RUNNING, afterFirst.status());
        assertTrue(afterFirst.outputs().containsKey("requirements"));
        assertEquals(StageStatus.SUCCEEDED, afterFirst.stages().get("requirements").status());
        WorkflowSnapshot last = store.saved.get(3);
        assertEquals(RunStatus.COMPLETED, last.status());
        assertEquals(3, last.outputs().size());
    }

    @Test
    void decisionsRecordTheirLineage() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("requirements", c -> {
                    c.decide("requirements", "Store links in H2", "brief forbids external databases", List.of());
                    return Map.of("fr", 3);
                }).build())
                .add(StageDefinition.builder("design", c -> {
                    c.decide("design", "Cache redirects", "redirect latency target",
                            c.decisionsFor("requirements"));
                    return Map.of("components", 4);
                }).dependsOn("requirements").build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));

        List<DecisionRecord> decisions = h.stateStore.load(Harness.RUN_ID).get().decisions();
        assertEquals(2, decisions.size());
        DecisionRecord design = decisions.get(1);
        assertEquals("D-DES-1", design.id());
        assertEquals("Cache redirects", design.decision());
        assertEquals("redirect latency target", design.reason());
        assertEquals(List.of("D-REQ-1"), design.basedOn());
        assertEquals(2, h.count("decision"), "decisions are audited");
    }
}
