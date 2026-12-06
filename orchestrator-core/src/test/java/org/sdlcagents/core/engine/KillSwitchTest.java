package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/** Governance 5 (part 3): kill switch safe-stops the run; it can be resumed afterwards. */
class KillSwitchTest {

    @TempDir
    Path tmp;

    @Test
    void haltStopsSchedulingAndResumeContinues() {
        Harness h = new Harness(tmp);
        StageGraph g1 = graph(h, true);

        assertEquals(RunStatus.HALTED, h.run(g1, "req"));
        assertEquals(1, h.calls("requirements"), "the running stage finishes");
        assertEquals(0, h.calls("design"), "nothing new starts");
        assertTrue(h.engine.stopReason().contains("operator"));
        assertEquals(RunStatus.HALTED, h.stateStore.load(Harness.RUN_ID).get().status());

        h.killSwitch.clear(Harness.RUN_ID);
        assertEquals(RunStatus.COMPLETED, h.run(graph(h, false), "req"));
        assertEquals(1, h.calls("requirements"), "reused after resume");
        assertEquals(1, h.calls("design"));
    }

    private static StageGraph graph(Harness h, boolean haltDuringRequirements) {
        return new StageGraph()
                .add(StageDefinition.builder("requirements", c -> {
                    h.call("requirements");
                    if (haltDuringRequirements) {
                        h.killSwitch.halt(Harness.RUN_ID, "operator pressed stop");
                    }
                    return Map.of("fr", 2);
                }).build())
                .add(h.simple("design", "requirements").build());
    }
}
