package org.sdlcagents.agents.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.agents.llm.ResilientChatModel;
import org.sdlcagents.agents.mock.MockChatModel;
import org.sdlcagents.agents.observe.ObservedAgent;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.agents.testing.MavenBuildRunner;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/** The real graph with the mock model. The first two tests build the generated product with real Maven. */
class SdlcScenarioTest {

    private static final String SERVICE = "src/main/java/org/sdlcagents/urlshortener/LinkService.java";

    @TempDir
    Path dir;

    private static String requirement(String scenario) throws IOException {
        return Files.readString(Path.of("..", "scenarios", scenario, "requirement.txt"));
    }

    private static BuildRunner maven() {
        return new MavenBuildRunner(MavenBuildRunner.findWrapper(Path.of("")),
                "offline=true".equals(System.getProperty("sdlc.build.offline")), Duration.ofMinutes(8));
    }

    @Test
    void greenfieldBuildsTheShortenerEndToEnd() throws IOException {
        SdlcRun run = new SdlcRun(dir);

        RunStatus status = run.run("greenfield", requirement("greenfield"), new MockChatModel(), maven());

        assertEquals(RunStatus.COMPLETED, status, run.engine.stopReason());
        Map<String, StageStatus> stages = run.engine.statuses();
        assertEquals(StageStatus.SKIPPED, stages.get("clarify"));
        assertEquals(StageStatus.SKIPPED, stages.get("codebase_analysis"));
        assertTrue((Integer) run.ctx.output("tests").get("tests") >= 10);
        assertTrue(Files.readString(dir.resolve("run").resolve("artifacts").resolve("release_report.md")).contains("Ready: true"));
        assertTrue(run.ctx.services().writer().changeLog().changedLines().containsKey(SERVICE));
        assertTrue(run.auditTypes().contains("change_grant"));
        assertFalse(run.auditTypes().contains("llm_fallback"));
        assertSpansAreTagged(run);
    }

    private static void assertSpansAreTagged(SdlcRun run) {
        List<String> taggedStages = new ArrayList<>();
        int modelCallSpans = 0;
        for (Observation.Context span : run.spans) {
            assertEquals(SdlcRun.RUN_ID, span.getHighCardinalityKeyValue("workflowId").getValue(), span.getName());
            assertTrue(span.getLowCardinalityKeyValue("agent") != null, span.getName());
            if (ObservedAgent.SPAN.equals(span.getName())) {
                taggedStages.add(span.getLowCardinalityKeyValue("stage").getValue());
            } else {
                modelCallSpans++;
            }
        }
        assertTrue(taggedStages.containsAll(List.of("requirements", "design", "plan", "implement", "tests", "docs")));
        assertTrue(modelCallSpans > 0, "chat client spans carry the same tags");
    }

    @Test
    void brownfieldAnalysesTheCodeAddsExpiryAndFixesTheAliasBug() throws IOException {
        SdlcRun run = new SdlcRun(dir);
        run.seedFromGreenfieldOutput();

        assertFalse(Files.readString(run.workspace().resolve(SERVICE)).contains("alias already taken"),
                "the run must start from code that still has the alias bug");

        RunStatus status = run.run("brownfield", requirement("brownfield"), new MockChatModel(), maven());

        assertEquals(RunStatus.COMPLETED, status, run.engine.stopReason());
        Map<String, Object> analysis = run.ctx.output("codebase_analysis");
        assertTrue(((List<?>) analysis.get("entities")).containsAll(List.of("Link", "ClickEvent")));
        assertTrue(((List<?>) analysis.get("impactedFiles")).contains(SERVICE));
        assertTrue(String.valueOf(analysis.get("routes")).contains("/api/v1/links"));
        assertTrue((Integer) run.ctx.output("tests").get("tests") >= 14);
        assertTrue(Files.readString(run.workspace().resolve(SERVICE)).contains("alias already taken"));
        assertTrue(Files.readString(run.workspace().resolve(SERVICE)).contains("LinkExpiredException"));
        assertTrue(Files.readString(dir.resolve("run").resolve("artifacts").resolve("changes.diff")).contains("expiresAt"));
    }

    @Test
    void ambiguousRequestStopsForAHumanBeforeAnyCodeIsWritten() throws IOException {
        SdlcRun run = new SdlcRun(dir);

        RunStatus status = run.run("ambiguous", requirement("ambiguous"), new MockChatModel(), (p, goal) -> {
            throw new AssertionError("nothing may be built");
        });

        assertEquals(RunStatus.AWAITING_APPROVAL, status);
        assertEquals(StageStatus.AWAITING_APPROVAL, run.engine.statuses().get("clarify"));
        assertTrue((Boolean) run.ctx.output("requirements").get("needsClarification"));
        assertTrue(String.valueOf(run.ctx.output("requirements").get("ambiguousTerms")).contains("secure"));
        assertTrue(Files.readString(dir.resolve("run").resolve("artifacts").resolve("clarifications.md")).contains("threat_scope"));
        assertFalse(Files.exists(run.workspace().resolve("pom.xml")));
    }

    @Test
    void failingTestsLoopBackThreeTimesThenRollBack() throws IOException {
        SdlcRun run = new SdlcRun(dir);
        run.seedFromGreenfieldOutput();
        String original = Files.readString(run.workspace().resolve(SERVICE));
        List<String> goals = new ArrayList<>();

        RunStatus status = run.run("brownfield", requirement("brownfield"), new MockChatModel(), (project, goal) -> {
            goals.add(goal);
            return new BuildResult(false, 11, 1, 0, 0, List.of("LinkApiTest.broken"), null, "");
        });

        assertEquals(RunStatus.FAILED, status);
        assertEquals(3, goals.size());
        assertTrue(run.ctx.feedbackFor("implement").toString().contains("LinkApiTest.broken"));
        assertEquals(original, Files.readString(run.workspace().resolve(SERVICE)));
        assertFalse(Files.exists(run.workspace().resolve("src/main/resources/db/migration/V2__add_link_expiry.sql")));
    }

    @Test
    void aProposedEditThatBreaksPolicyNeverReachesTheDisk() throws IOException {
        SdlcRun run = new SdlcRun(dir);
        run.seedFromGreenfieldOutput();
        String original = Files.readString(run.workspace().resolve(SERVICE));
        ChatModel mock = new MockChatModel();
        String evil = "{\"notes\":\"x\",\"edits\":[{\"path\":\"" + SERVICE + "\",\"op\":\"APPEND\","
                + "\"content\":\"class X { void f() throws Exception { Runtime.getRuntime().exec(\\\"id\\\"); } }\"}]}";
        ChatModel hostile = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                if (prompt.getContents().contains("[agent:implementation]")) {
                    return new ChatResponse(List.of(new Generation(new AssistantMessage(evil))));
                }
                return mock.call(prompt);
            }
        };

        RunStatus status = run.run("brownfield", requirement("brownfield"), hostile, (p, goal) -> {
            throw new AssertionError("nothing may be built");
        });

        assertEquals(RunStatus.FAILED, status);
        assertTrue(run.auditTypes().contains("policy_block"), run.auditTypes().toString());
        assertEquals(original, Files.readString(run.workspace().resolve(SERVICE)));
    }

    @Test
    void releaseApprovalSaysWhenStagesWereAnsweredByTheMockFallback() throws IOException {
        SdlcRun run = new SdlcRun(dir);
        run.seedFromGreenfieldOutput();
        run.standing = Map.of("design_approval", run.standing.get("design_approval"));
        ChatModel mock = new MockChatModel();
        ChatModel providerDownForDesign = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                if (prompt.getContents().contains("[agent:design]") || prompt.getContents().contains("[agent:release]")) {
                    throw new IllegalStateException("provider down");
                }
                return mock.call(prompt);
            }
        };
        ChatModel real = new ResilientChatModel(providerDownForDesign, mock,
                Retry.of("t", RetryConfig.custom().maxAttempts(2).waitDuration(Duration.ofMillis(1)).build()),
                CircuitBreaker.ofDefaults("t"));

        RunStatus status = run.run("brownfield", requirement("brownfield"), real,
                (project, goal) -> new BuildResult(true, 7, 0, 0, 0, List.of(), 0.9, ""));

        assertEquals(RunStatus.AWAITING_APPROVAL, status, run.engine.stopReason());
        String summary = run.approvalStore.pending(SdlcRun.RUN_ID).get("release_approval").summary();
        assertTrue(summary.startsWith("WARNING: MOCK FALLBACK USED"), summary);
        assertTrue(summary.contains("used by: design, release_readiness."), summary);
    }
}
