package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/** Governance 1: entry and exit gates per stage. */
class GatesTest {

    @TempDir
    Path tmp;

    @Test
    void failingEntryGateBlocksTheStageAndSafeStops() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(h.simple("requirements").build())
                .add(h.simple("design", "requirements")
                        .entryGate("every FR has acceptance criteria", c -> GateResult.fail("FR-2 has none"))
                        .build())
                .add(h.simple("plan", "design").build());

        RunStatus status = h.run(g, "req");

        assertEquals(RunStatus.SAFE_STOPPED, status);
        assertEquals(StageStatus.BLOCKED, h.engine.statuses().get("design"));
        assertEquals(0, h.calls("design"), "agent must not run when the entry gate fails");
        assertEquals(0, h.calls("plan"));
        assertTrue(h.engine.stopReason().contains("FR-2 has none"));
    }

    @Test
    void failingExitGateFailsTheStageWithoutRetryByDefault() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("design", c -> {
                    h.call("design");
                    return Map.of("components", 0);
                }).maxRetries(3).exitGate("has components", c -> {
                    Object n = c.output("design").get("components");
                    return ((Integer) n) > 0 ? GateResult.pass("ok") : GateResult.fail("no components");
                }).build())
                .add(h.simple("plan", "design").build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));
        assertEquals(1, h.calls("design"));
        assertEquals(0, h.calls("plan"));
        assertTrue(h.ctx.output("design").isEmpty(), "rejected output is not kept");
    }

    @Test
    void exitGateFailureIsRetriedWhenStageOptsIn() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("design", c -> Map.of("components", h.call("design") - 1))
                        .maxRetries(2).retryOnGateFailure(true)
                        .exitGate("has components", c -> ((Integer) c.output("design").get("components")) > 0
                                ? GateResult.pass("ok") : GateResult.fail("no components"))
                        .build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));
        assertEquals(2, h.calls("design"));
        assertEquals(1, h.count("stage_retry"));
    }
}
