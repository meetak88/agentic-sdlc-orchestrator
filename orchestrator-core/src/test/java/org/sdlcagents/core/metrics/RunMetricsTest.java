package org.sdlcagents.core.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.sdlcagents.core.json.CanonicalJson;

/** Governance 8: success rate, retries, rollbacks, MTTR, stage and end-to-end latency. */
class RunMetricsTest {

    @Test
    void summaryAndMicrometerAgree() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RunMetrics m = new RunMetrics(registry, "greenfield");

        m.stageStarted("design");
        m.attempt();
        m.stageFinished("design", "SUCCEEDED");
        m.stageStarted("tests");
        m.attempt();
        m.failure("tests");
        m.retry();
        m.attempt();
        m.recovered("tests");
        m.stageFinished("tests", "SUCCEEDED");
        m.stageStarted("release");
        m.attempt();
        m.failure("release");
        m.stageFinished("release", "FAILED");
        m.rollback();
        m.approval("APPROVED");
        m.finished("FAILED");

        MetricsSummary s = m.summary();
        assertEquals(3, s.stagesExecuted());
        assertEquals(0.667, s.stageSuccessRate());
        assertEquals(4, s.attempts());
        assertEquals(1, s.retries());
        assertEquals(0.25, s.retryRate());
        assertEquals(1, s.rollbacks());
        assertNotNull(s.mttrSeconds());
        assertEquals(java.util.List.of("release"), s.unrecoveredIncidents());
        assertEquals(1, s.approvals().get("approved"));
        assertTrue(s.stageLatencySeconds().containsKey("tests"));
        assertTrue(s.endToEndSeconds() >= 0);

        assertEquals(1.0, registry.counter("sdlc.rollbacks", "scenario", "greenfield").count());
        assertEquals(1, registry.get("sdlc.mttr").timer().count());
        assertEquals(3, registry.get("sdlc.stage.latency").timers().size());
        assertEquals(1, registry.get("sdlc.workflow.latency").tag("status", "FAILED").timer().count());
        assertTrue(CanonicalJson.write(s).contains("\"mttrSeconds\""), "serialisable as the JSON run report");
    }

    @Test
    void emptyRunHasNoRates() {
        MetricsSummary s = new RunMetrics(new SimpleMeterRegistry(), "x").summary();
        assertNull(s.stageSuccessRate());
        assertNull(s.mttrSeconds());
        assertEquals(0.0, s.retryRate());
    }
}
