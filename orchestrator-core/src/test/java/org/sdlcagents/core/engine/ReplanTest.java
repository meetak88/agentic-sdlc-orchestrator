package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/** Governance 9: fingerprint-based re-planning re-runs only what depends on a change. */
class ReplanTest {

    @TempDir
    Path tmp;

    /**
     * requirements and codebase_analysis are independent roots; design joins them; plan follows design.
     * requirements' output depends on the requirement text only when {@code sensitive} is true.
     */
    private static StageGraph graph(Harness h) {
        return new StageGraph()
                .add(StageDefinition.builder("requirements", c -> {
                    h.call("requirements");
                    String text = c.requirement();
                    return Map.of("frs", text.contains("expiry") ? List.of("FR-1", "FR-2") : List.of("FR-1"));
                }).usesInputs(true).build())
                .add(h.simple("codebase_analysis").build())
                .add(StageDefinition.builder("design", c -> {
                    h.call("design");
                    return Map.of("components_for", c.output("requirements").get("frs"));
                }).dependsOn("requirements", "codebase_analysis").build())
                .add(h.simple("plan", "design").build());
    }

    @Test
    void unchangedRunReusesEverything() {
        Harness h = new Harness(tmp);
        assertEquals(RunStatus.COMPLETED, h.run(graph(h), "shorten urls"));
        assertEquals(RunStatus.COMPLETED, h.run(graph(h), "shorten urls"));
        assertEquals(1, h.calls("requirements"));
        assertEquals(1, h.calls("plan"));
        assertEquals(4, h.ctx.services().metrics().summary().reusedStages());
    }

    @Test
    void changedUpstreamOutputInvalidatesOnlyItsDependants() {
        Harness h = new Harness(tmp);
        h.run(graph(h), "shorten urls");

        assertEquals(RunStatus.COMPLETED, h.run(graph(h), "shorten urls with expiry"));

        assertEquals(2, h.calls("requirements"), "uses the changed input");
        assertEquals(1, h.calls("codebase_analysis"), "independent of the change: reused");
        assertEquals(2, h.calls("design"), "its upstream output changed");
        assertEquals(2, h.calls("plan"));
        assertTrue(h.events("stage_invalidated").stream()
                .anyMatch(e -> "design".equals(e.stage()) && e.dataJson().contains("requirements")));
    }

    @Test
    void sameUpstreamOutputMeansDownstreamIsReused() {
        Harness h = new Harness(tmp);
        h.run(graph(h), "shorten urls");

        // Different wording, same requirements output: only requirements re-runs.
        assertEquals(RunStatus.COMPLETED, h.run(graph(h), "please shorten urls"));
        assertEquals(2, h.calls("requirements"));
        assertEquals(1, h.calls("design"));
        assertEquals(1, h.calls("plan"));
    }

    @Test
    void stageCanBeInsertedAtRuntime() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("plan", c -> {
                    h.call("plan");
                    c.requestStage("threat_model", List.of("plan"), List.of("implement"), "touches authentication");
                    return Map.of("tasks", 2);
                }).build())
                .add(h.simple("implement", "plan").build());
        Map<String, StageDefinition> optional = Map.of("threat_model", StageDefinition.builder("threat_model", c -> {
            h.call("threat_model");
            assertEquals(0, h.calls("implement"), "inserted stage runs before implement");
            return Map.of("threats", 1);
        }).build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req", optional));
        assertEquals(1, h.calls("threat_model"));
        assertEquals(1, h.count("graph_replanned"));
        assertTrue(h.stateStore.load(Harness.RUN_ID).get().graph().get("implement").contains("threat_model"));
    }

    @Test
    void invalidRuntimeInsertIsRejectedAndSafeStops() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph()
                .add(StageDefinition.builder("plan", c -> {
                    c.requestStage("unknown_stage", List.of("plan"), List.of(), "x");
                    return Map.of();
                }).build())
                .add(h.simple("implement", "plan").build());

        assertEquals(RunStatus.SAFE_STOPPED, h.run(g, "req"));
        assertEquals(1, h.count("replan_rejected"));
        assertEquals(0, h.calls("implement"));
    }
}
