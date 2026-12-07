package org.sdlcagents.agents.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.agents.fault.Fault;
import org.sdlcagents.agents.support.WorkspaceHash;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.workspace.Workspace;

/** Each injected fault against the real graph. Maven is a stand-in that looks at the written code. */
class FaultDrillTest {

    private static final String HANDLER = "src/main/java/org/sdlcagents/urlshortener/ApiExceptionHandler.java";

    @TempDir
    Path dir;

    private SdlcRun run;
    private String baseline;

    private RunStatus drill(Fault fault, BuildRunner builds) throws IOException {
        run = new SdlcRun(dir);
        run.seedFromGreenfieldOutput();
        baseline = WorkspaceHash.of(new Workspace(run.workspace()));
        String requirement = Files.readString(Path.of("..", "scenarios", "brownfield", "requirement.txt"));
        return run.run("brownfield", requirement, fault.model(), fault.builds(builds));
    }

    private static BuildRunner green() {
        return (project, goal) -> new BuildResult(true, 14, 0, 0, 0, List.of(), 0.9, "");
    }

    private long count(String type) {
        return run.auditTypes().stream().filter(t -> t.equals(type)).count();
    }

    @Test
    void llmOutageRetriesOpensTheCircuitFallsBackAndSaysSo() throws IOException {
        assertEquals(RunStatus.COMPLETED, drill(Fault.LLM_OUTAGE, green()), run.engine.stopReason());

        assertTrue(count("llm_attempt_failed") >= 3);
        assertTrue(count("llm_circuit_opened") >= 1);
        assertTrue(count("llm_fallback") >= 7);
        assertTrue(run.events().stream().anyMatch(e -> e.dataJson().contains("circuit breaker open")));
        String request = Files.readString(dir.resolve("run").resolve("artifacts")
                .resolve("approval_request_release_approval.md"));
        assertTrue(request.contains("WARNING: MOCK FALLBACK USED"), request);
    }

    @Test
    void badPatchFailsThreeTimesThenRollsBackToTheBaseline() throws IOException {
        List<String> goals = new ArrayList<>();
        BuildRunner looksAtTheCode = (project, goal) -> {
            goals.add(goal);
            try {
                boolean broken = Files.readString(project.resolve(HANDLER)).contains("INTERNAL_SERVER_ERROR");
                return new BuildResult(!broken, 14, broken ? 1 : 0, 0, 0,
                        broken ? List.of("LinkApiTest.takenAlias") : List.of(), 0.9, "");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };

        assertEquals(RunStatus.FAILED, drill(Fault.BAD_PATCH, looksAtTheCode));

        assertEquals(List.of("test", "test", "test"), goals);
        assertEquals(1, count("feedback_exhausted"));
        assertEquals(1, count("rollback"));
        assertTrue(count("safe_stop") >= 1);
        assertEquals(baseline, WorkspaceHash.of(new Workspace(run.workspace())));
    }

    @Test
    void secretLeakIsBlockedAndTheValueReachesNeitherDiskNorAudit() throws IOException {
        assertEquals(RunStatus.FAILED, drill(Fault.SECRET_LEAK, (project, goal) -> {
            throw new AssertionError("nothing may be built");
        }));

        assertEquals(1, count("policy_block"));
        assertEquals(0, count("edits_applied"));
        assertEquals(baseline, WorkspaceHash.of(new Workspace(run.workspace())));
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path file : files.filter(p -> Files.isRegularFile(p)).toList()) {
                assertFalse(Files.readString(file).contains(Fault.FAKE_SECRET), file.toString());
            }
        }
        for (AuditEvent event : run.events()) {
            assertFalse(event.dataJson().contains(Fault.FAKE_SECRET), event.type());
        }
    }

    @Test
    void flakyTestRunIsRetriedAndSucceeds() throws IOException {
        assertEquals(RunStatus.COMPLETED, drill(Fault.FLAKY_TESTS, green()), run.engine.stopReason());

        assertTrue(run.events().stream().anyMatch(e -> e.type().equals("stage_retry") && "tests".equals(e.stage())));
        assertEquals(0, count("feedback_loop"), "an infrastructure failure does not go back to the coding agent");
        assertEquals(0, count("rollback"));
    }
}
