package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.context.StageException;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.metrics.MetricsSummary;
import org.sdlcagents.core.workspace.Edit;

/**
 * One end-to-end test per governance requirement in CLAUDE.md, run through the engine with fake
 * agents. Edge cases are covered by the focused test classes.
 */
/* Requirements 4 and 7 are tested against H2 in orchestrator-app (H2GovernanceTest). */
class GovernanceRequirementsTest {

    @TempDir
    Path tmp;

    @Test
    void requirement1_explicitDependencyGraphWithEntryAndExitGates() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(h.simple("requirements")
                        .exitGate("has output", c -> GateResult.pass("ok")).build())
                .add(h.simple("design", "requirements")
                        .entryGate("requirements accepted", c -> GateResult.fail("open ambiguity")).build());

        assertEquals(List.of("requirements", "design"), g.topoOrder());
        assertEquals(RunStatus.SAFE_STOPPED, h.run(g, "req"));
        assertEquals(StageStatus.BLOCKED, h.engine.statuses().get("design"));
        assertEquals(0, h.calls("design"));
        assertEquals(2, h.count("gate"), "both the exit and the entry gate are audited");
    }

    @Test
    void requirement2_parallelPathsSynchroniseAtAJoin() {
        Harness h = new Harness(tmp);
        CyclicBarrier barrier = new CyclicBarrier(3);
        StageAgent branch = c -> {
            barrier.await(5, TimeUnit.SECONDS);
            return Map.of("done", true);
        };
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("tests", branch).maxRetries(0).build())
                .add(StageDefinition.builder("security_review", branch).maxRetries(0).build())
                .add(StageDefinition.builder("docs", branch).maxRetries(0).build())
                .add(h.simple("release_readiness", "tests", "security_review", "docs").build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"), "the barrier only opens if all three run at once");
        assertTrue(h.eventTypes().indexOf("fork") < h.eventTypes().indexOf("join"));
        assertEquals(1, h.calls("release_readiness"));
    }

    @Test
    void requirement3_contextIsPersistedWithDecisionLineage() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("requirements", c -> {
                    c.decide("requirements", "302 redirects", "clicks must be counted", List.of());
                    return Map.of("fr", 1);
                }).build())
                .add(StageDefinition.builder("design", c -> {
                    c.decide("design", "no browser caching", "follows from 302", c.decisionsFor("requirements"));
                    return Map.of("components", 2);
                }).dependsOn("requirements").build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));

        WorkflowSnapshot saved = h.stateStore.load(Harness.RUN_ID).get();
        assertEquals(3, h.stateStore.saveCount(), "after each of the two stages, and at the end");
        assertEquals(2, saved.outputs().size());
        assertEquals(List.of("D-REQ-1"), saved.decisions().get(1).basedOn());
        assertEquals("follows from 302", saved.decisions().get(1).reason());
    }

    @Test
    void requirement5_retriesFallbackRollbackAndKillSwitch() throws Exception {
        Harness h = new Harness(tmp);
        Files.createDirectories(h.workspaceDir());
        Files.writeString(h.workspaceDir().resolve("App.java"), "original\n");
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("design", c -> {
                    h.call("design");
                    throw new TransientStageException("model down");
                }).maxRetries(2).fallback(c -> Map.of("by", "mock")).build())
                .add(StageDefinition.builder("implement", c -> {
                    h.call("implement");
                    c.services().writer().apply("T1", List.of(Edit.create("New.java", "broken\n", "T1")));
                    return Map.of();
                }).dependsOn("design").build())
                .add(StageDefinition.builder("tests", c -> {
                    throw new StageException("tests failed");
                }).dependsOn("implement").maxRetries(0).feedbackTo("implement", 3).build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));

        assertEquals(3, h.calls("design"), "bounded: 1 attempt + 2 retries");
        assertEquals(1, h.count("stage_fallback"));
        assertEquals(3, h.calls("implement"), "at most 3 attempts");
        assertEquals(1, h.count("rollback"));
        assertFalse(Files.exists(h.workspaceDir().resolve("New.java")), "restored to the snapshot");
        assertEquals("original\n", Files.readString(h.workspaceDir().resolve("App.java")));

        Harness halted = new Harness(tmp.resolve("halted"));
        halted.killSwitch.halt(Harness.RUN_ID, "operator");
        assertEquals(RunStatus.HALTED, halted.run(new StageGraph().add(halted.simple("design").build()), "req"));
        assertEquals(0, halted.calls("design"));
    }

    @Test
    void requirement6_policyIsCheckedBeforeAnyFileWrite() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("implement", c -> {
            c.services().writer().apply("T1", List.of(
                    Edit.create("Ok.java", "class Ok {}\n", "T1"),
                    Edit.create("Bad.java", "class Bad { void f() { System.exit(1); } }\n", "T1")));
            return Map.of();
        }).build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));
        assertEquals(1, h.count("policy_block"));
        assertFalse(Files.exists(h.workspaceDir().resolve("Ok.java")), "nothing from the edit set is written");
        assertFalse(Files.exists(h.workspaceDir().resolve("Bad.java")));
    }

    @Test
    void requirement8_metricsAreReportedPerRun() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("design", c -> {
            if (h.call("design") == 1) {
                throw new TransientStageException("timeout");
            }
            return Map.of();
        }).maxRetries(1).build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));

        MetricsSummary m = h.ctx.services().metrics().summary();
        assertEquals(1.0, m.stageSuccessRate());
        assertEquals(1, m.retries());
        assertEquals(0, m.rollbacks());
        assertTrue(m.mttrSeconds() != null && m.stageLatencySeconds().containsKey("design"));
        assertTrue(CanonicalJson.write(m).contains("endToEndSeconds"));
        assertEquals(1, h.registry.get("sdlc.workflow.latency").timer().count());
    }

    @Test
    void requirement9_onlyDependantsOfAChangedOutputRunAgain() {
        Harness h = new Harness(tmp);
        assertEquals(RunStatus.COMPLETED, h.run(replanGraph(h), "v1"));
        assertEquals(RunStatus.COMPLETED, h.run(replanGraph(h), "v2"));

        assertEquals(2, h.calls("requirements"));
        assertEquals(2, h.calls("design"));
        assertEquals(1, h.calls("codebase_analysis"), "does not depend on the change");
    }

    private static StageGraph replanGraph(Harness h) {
        return new StageGraph()
                .add(StageDefinition.builder("requirements", c -> {
                    h.call("requirements");
                    return Map.of("text", c.requirement());
                }).usesInputs(true).build())
                .add(h.simple("codebase_analysis").build())
                .add(h.simple("design", "requirements", "codebase_analysis").build());
    }
}
