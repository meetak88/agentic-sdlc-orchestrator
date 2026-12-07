package org.sdlcagents.agents.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.agents.mock.MockChatModel;
import org.sdlcagents.agents.mock.MockTemplates;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.agents.testing.MavenBuildRunner;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;
import org.sdlcagents.core.json.CanonicalJson;

/** The ambiguous request: approved past clarify, finished, then re-planned from revised answers. */
class ReplanScenarioTest {

    private static final String JAVA = "src/main/java/org/sdlcagents/urlshortener/";

    @TempDir
    Path dir;

    private static BuildRunner green() {
        return (project, goal) -> new BuildResult(true, 11, 0, 0, 0, List.of(), 0.9, "");
    }

    @Test
    void urlShortenerModuleIsTheGreenfieldOutput() throws IOException {
        for (String file : MockTemplates.v1Files()) {
            String actual = Files.readString(Path.of("..", "url-shortener", file)).replace("\r\n", "\n");
            assertEquals(MockTemplates.read("v1/" + file), actual,
                    file + ": the brownfield and ambiguous mocks edit url-shortener/ by exact match");
        }
    }

    @Test
    void revisedAnswersRerunOnlyWhatDependsOnThem() throws IOException {
        String requirement = Files.readString(Path.of("..", "scenarios", "ambiguous", "requirement.txt"));
        SdlcRun run = new SdlcRun(dir);
        run.seedFromUrlShortener();
        assertEquals(RunStatus.AWAITING_APPROVAL, run.run("ambiguous", requirement, new MockChatModel(), green()));

        new ApprovalGateway(SdlcRun.RUN_ID, run.approvalStore)
                .decidePending("clarify", ApprovalDecision.APPROVED, "product-owner", "defaults are fine");
        assertEquals(RunStatus.COMPLETED, run.run("ambiguous", requirement, new MockChatModel(), green()),
                run.engine.stopReason());
        assertTrue(Files.readString(run.workspace().resolve(JAVA + "CodeGenerator.java")).contains("LENGTH = 7"));
        int before = run.events().size();

        Map<?, ?> revised = CanonicalJson.mapper().readValue(
                Files.readString(Path.of("..", "scenarios", "ambiguous_answers_revised.json")), Map.class);
        Map<String, String> answers = new java.util.TreeMap<>();
        for (Map.Entry<?, ?> e : revised.entrySet()) {
            answers.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
        }
        run.answers = answers;
        // the revised code really compiles and passes its tests
        BuildRunner maven = new MavenBuildRunner(MavenBuildRunner.findWrapper(Path.of("")),
                "offline=true".equals(System.getProperty("sdlc.build.offline")), Duration.ofMinutes(8));
        assertEquals(RunStatus.COMPLETED, run.run("ambiguous", requirement, new MockChatModel(), maven),
                run.engine.stopReason());

        List<String> reused = new ArrayList<>();
        List<String> started = new ArrayList<>();
        for (AuditEvent event : run.events().subList(before, run.events().size())) {
            if (event.type().equals("stage_reused")) {
                reused.add(event.stage());
            } else if (event.type().equals("stage_started")) {
                started.add(event.stage());
            }
        }
        assertEquals(List.of("codebase_analysis", "intake"), reused.stream().sorted().toList());
        assertEquals(List.of("design", "docs", "implement", "plan", "release_readiness", "requirements",
                "security_review", "tests"), started.stream().sorted().toList());
        assertEquals(StageStatus.SKIPPED, run.engine.statuses().get("clarify"));
        assertTrue(Files.readString(run.workspace().resolve(JAVA + "CodeGenerator.java")).contains("LENGTH = 10"));
        assertTrue(Files.readString(run.workspace().resolve(JAVA + "UrlValidator.java")).contains("isInternal"));
        assertTrue(Files.readString(run.workspace().resolve("README.md")).contains("10-character"));
    }
}
