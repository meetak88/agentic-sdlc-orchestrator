package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/** Governance 2: parallel paths with synchronisation at a join. */
class ParallelJoinTest {

    @TempDir
    Path tmp;

    @Test
    void independentStagesRunConcurrentlyAndTheJoinWaitsForAll() {
        Harness h = new Harness(tmp);
        // Each branch waits at the barrier for the other two: this only completes if all three run at once.
        CyclicBarrier barrier = new CyclicBarrier(3);
        StageGraph g = new StageGraph()
                .add(h.simple("implement").build())
                .add(branch(h, "tests", barrier))
                .add(branch(h, "security_review", barrier))
                .add(branch(h, "docs", barrier))
                .add(StageDefinition.builder("release_readiness", c -> {
                    h.call("release_readiness");
                    for (String b : List.of("tests", "security_review", "docs")) {
                        assertTrue(c.hasOutput(b), "join must see " + b);
                    }
                    return Map.of("ready", true);
                }).dependsOn("tests", "security_review", "docs").build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));
        assertEquals(1, h.calls("release_readiness"));

        List<String> types = h.eventTypes();
        int fork = types.indexOf("fork");
        int join = types.indexOf("join");
        assertTrue(fork >= 0 && join > fork, "fork then join recorded");
        int releaseStart = -1;
        for (int i = 0; i < h.events().size(); i++) {
            if (h.events().get(i).type().equals("stage_started") && "release_readiness".equals(h.events().get(i).stage())) {
                releaseStart = i;
            }
        }
        assertTrue(releaseStart > join, "release_readiness starts only after the join");
    }

    @Test
    void codebaseAnalysisRunsAlongsideRequirementsAndBothJoinAtDesign() {
        Harness h = new Harness(tmp);
        CyclicBarrier barrier = new CyclicBarrier(2);
        StageGraph g = new StageGraph()
                .add(branch(h, "requirements", barrier))
                .add(branch(h, "codebase_analysis", barrier))
                .add(h.simple("design", "requirements", "codebase_analysis").build());

        assertEquals(RunStatus.COMPLETED, h.run(g, "req"));
        assertEquals(1, h.calls("design"));
    }

    private static StageDefinition branch(Harness h, String name, CyclicBarrier barrier) {
        StageDefinition.Builder b = StageDefinition.builder(name, c -> {
            h.call(name);
            barrier.await(5, TimeUnit.SECONDS);
            return Map.of("by", name);
        }).maxRetries(0);
        if (!name.equals("requirements") && !name.equals("codebase_analysis")) {
            b.dependsOn("implement");
        }
        return b.build();
    }
}
