package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.context.PolicyViolationException;
import org.sdlcagents.core.context.StageException;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.metrics.MetricsSummary;
import org.sdlcagents.core.policy.PolicyFinding;
import org.sdlcagents.core.policy.Severity;

/** Governance 5 (part 1): bounded retries for transient errors only, and fallback. */
class RetryAndFallbackTest {

    @TempDir
    Path tmp;

    @Test
    void transientErrorsAreRetriedWithinTheBound() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("design", c -> {
            if (h.call("design") < 3) {
                throw new TransientStageException("model timeout");
            }
            return Map.of("ok", true);
        }).maxRetries(2).build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));
        assertEquals(3, h.calls("design"));
        MetricsSummary m = h.ctx.services().metrics().summary();
        assertEquals(2, m.retries());
        assertEquals(3, m.attempts());
        assertNotNull(m.mttrSeconds(), "recovery after a failure is measured");
        assertEquals(2, h.count("stage_retry"));
        assertEquals(2.0, h.registry.counter("sdlc.retries", "scenario", "test").count());
    }

    @Test
    void retriesStopAtTheBound() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("design", c -> {
            h.call("design");
            throw new TransientStageException("model timeout");
        }).maxRetries(1).build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));
        assertEquals(2, h.calls("design"));
    }

    @Test
    void permanentErrorsAreNotRetried() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("design", c -> {
            h.call("design");
            throw new StageException("requirement contradicts itself");
        }).maxRetries(3).build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));
        assertEquals(1, h.calls("design"));
    }

    @Test
    void fallbackAgentTakesOverAfterFailure() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("design", c -> {
                    h.call("primary");
                    throw new TransientStageException("provider down");
                }).maxRetries(1).fallback(c -> {
                    h.call("fallback");
                    return Map.of("by", "mock");
                }).build())
                .add(h.simple("plan", "design").build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));
        assertEquals(2, h.calls("primary"));
        assertEquals(1, h.calls("fallback"));
        assertEquals("mock", h.ctx.output("design").get("by"));
        assertEquals(1, h.ctx.services().metrics().summary().fallbacks());
    }

    @Test
    void policyViolationsAreNeverRetriedNorFallenBackFrom() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("implement", c -> {
            h.call("implement");
            throw new PolicyViolationException(List.of(
                    new PolicyFinding("SEC-001", "security", Severity.BLOCK, "App.java", 3, "hard-coded secret")));
        }).maxRetries(3).fallback(c -> {
            h.call("fallback");
            return Map.of();
        }).build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));
        assertEquals(1, h.calls("implement"));
        assertEquals(0, h.calls("fallback"));
        assertEquals(1, h.count("policy_block"));
        assertEquals(1, h.ctx.services().metrics().summary().policyBlocks());
    }
}
