package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.context.StageException;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.workspace.Edit;

/** Governance 5 (part 2): Dev <-> Test feedback loop, rollback to the snapshot, safe stop. */
class RollbackAndFeedbackTest {

    @TempDir
    Path tmp;

    /** implement writes a new version of App.java each run; tests pass from the {@code passOnRun}-th implement run. */
    private static StageGraph graph(Harness h, int passOnRun, boolean feedback) {
        StageDefinition.Builder tests = StageDefinition.builder("tests", c -> {
            h.call("tests");
            if (h.calls("implement") < passOnRun) {
                throw new StageException("2 tests failed");
            }
            return Map.of("passed", 12);
        }).dependsOn("implement").maxRetries(0).rollbackOnFailure(true);
        if (feedback) {
            tests.feedbackTo("implement", 3);
        }
        return new StageGraph()
                .add(StageDefinition.builder("implement", c -> {
                    int run = h.call("implement");
                    String current = c.services().writer().workspace().read("App.java");
                    c.services().writer().apply("T1", List.of(
                            Edit.replace("App.java", current, "class App { String v = \"v" + run + "\"; }\n", "T1")));
                    return Map.of("run", run, "feedback", c.feedbackFor("implement"));
                }).build())
                .add(tests.build())
                .add(h.simple("docs", "implement").build())
                .add(h.simple("release_readiness", "tests", "docs").build());
    }

    private static void seedWorkspace(Harness h) throws Exception {
        Files.createDirectories(h.workspaceDir());
        Files.writeString(h.workspaceDir().resolve("App.java"), "class App { String v = \"v0\"; }\n");
    }

    @Test
    void testFailureLoopsBackToImplementWithFeedback() throws Exception {
        Harness h = new Harness(tmp);
        seedWorkspace(h);

        assertEquals(RunStatus.COMPLETED, h.run(graph(h, 2, true), "req"));

        assertEquals(2, h.calls("implement"));
        assertEquals(2, h.calls("tests"));
        assertEquals(2, h.calls("docs"), "siblings built on the old code run again");
        assertEquals(List.of("tests failed: 2 tests failed"), h.ctx.output("implement").get("feedback"));
        assertEquals(1, h.count("feedback_loop"));
        assertEquals(1, h.ctx.services().metrics().summary().feedbackLoops());
        assertEquals(0, h.count("rollback"));
    }

    @Test
    void exhaustedLoopRollsBackToTheSnapshotAndSafeStops() throws Exception {
        Harness h = new Harness(tmp);
        seedWorkspace(h);
        String original = Files.readString(h.workspaceDir().resolve("App.java"));

        assertEquals(RunStatus.FAILED, h.run(graph(h, 99, true), "req"));

        assertEquals(3, h.calls("implement"), "at most 3 implement attempts");
        assertEquals(2, h.count("feedback_loop"));
        assertEquals(1, h.count("feedback_exhausted"));
        assertEquals(1, h.count("rollback"));
        assertEquals(original, Files.readString(h.workspaceDir().resolve("App.java")), "workspace restored");
        assertEquals(StageStatus.ROLLED_BACK, h.engine.statuses().get("implement"));
        assertFalse(h.ctx.hasOutput("implement"), "outputs built on rolled-back code are dropped");
        assertEquals(0, h.calls("release_readiness"));
        assertEquals(1, h.ctx.services().metrics().summary().rollbacks());
    }

    @Test
    void failureWithoutFeedbackRollsBackImmediately() throws Exception {
        Harness h = new Harness(tmp);
        seedWorkspace(h);

        assertEquals(RunStatus.FAILED, h.run(graph(h, 99, false), "req"));
        assertEquals(1, h.calls("implement"));
        assertTrue(Files.readString(h.workspaceDir().resolve("App.java")).contains("v0"));
        assertEquals(1, h.count("rollback"));
    }

    @Test
    void rollbackIsSkippedWhenNothingWasWritten() {
        Harness h = new Harness(tmp);
        StageGraph g = new StageGraph().add(StageDefinition.builder("tests", c -> {
            throw new StageException("boom");
        }).rollbackOnFailure(true).build());

        assertEquals(RunStatus.FAILED, h.run(g, "req"));
        assertEquals(1, h.count("rollback_skipped"));
    }
}
