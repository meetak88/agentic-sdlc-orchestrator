package org.sdlcagents.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.app.workflow.RunView;
import org.sdlcagents.app.workflow.WorkflowService;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;
import org.sdlcagents.core.workspace.ChangeStore;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** A greenfield run carried through several application restarts on a file-based H2 database. */
class RestartTest {

    private static final String SERVICE = "src/main/java/org/sdlcagents/urlshortener/LinkService.java";

    @TempDir
    Path dir;

    /** Stands in for Maven. It halts the run during the test stage, so the release stage runs after a restart. */
    static class HaltingBuild {

        @Bean
        @Primary
        BuildRunner fakeBuilds(KillSwitch killSwitch) {
            return (project, goal) -> {
                if (goal.equals("test")) {
                    killSwitch.halt(project.getParent().getFileName().toString(), "stop before release");
                }
                return new BuildResult(true, 7, 0, 0, 0, List.of(), 0.9, "");
            };
        }
    }

    private ConfigurableApplicationContext boot() {
        return AppContext.start(List.of(HaltingBuild.class),
                "spring.datasource.url=jdbc:h2:file:" + dir.resolve("db").resolve("orchestrator").toString().replace('\\', '/'),
                "sdlc.home=..",
                "sdlc.runs-dir=" + dir.resolve("runs"),
                "sdlc.scenarios-dir=" + dir.resolve("scenarios"));
    }

    @Test
    void contextApprovalsAndChangeLogSurviveRestarts() throws IOException {
        String requirement = Files.readString(Path.of("..", "scenarios", "greenfield", "requirement.txt"));
        String runId;
        Path runDir;
        try (ConfigurableApplicationContext app = boot()) {
            RunView view = app.getBean(WorkflowService.class).start("greenfield", requirement, false);
            assertEquals(RunStatus.AWAITING_APPROVAL, view.status(), view.stopReason());
            assertTrue(view.pendingApprovals().containsKey("design_approval"));
            runId = view.runId();
            runDir = view.runDir();
        }
        try (ConfigurableApplicationContext app = boot()) {
            WorkflowService service = app.getBean(WorkflowService.class);
            service.decide(runId, "design_approval", ApprovalDecision.APPROVED, "tech-lead", "ok");
            RunView view = service.resume(runId, Map.of());
            assertEquals(RunStatus.HALTED, view.status(), view.stopReason());
            assertEquals(StageStatus.SUCCEEDED, view.stages().get("implement"));
        }
        assertTrue(Files.notExists(runDir.resolve("artifacts").resolve("release_report.md")));

        try (ConfigurableApplicationContext app = boot()) {
            WorkflowService service = app.getBean(WorkflowService.class);
            assertTrue(app.getBean(ChangeStore.class).entries(runId).size() >= 20);

            RunView view = service.resume(runId, Map.of());

            assertEquals(RunStatus.AWAITING_APPROVAL, view.status(), view.stopReason());
            assertTrue(app.getBean(AuditStore.class).events(runId).stream()
                    .anyMatch(e -> e.type().equals("stage_reused") && "implement".equals(e.stage())));
            String report = Files.readString(runDir.resolve("artifacts").resolve("release_report.md"));
            assertTrue(report.contains("## Changes (20 files"), report);
            assertTrue(report.contains("- " + SERVICE + ": "), report);
            assertTrue(Files.readString(runDir.resolve("artifacts").resolve("changes.diff")).contains("CodeGenerator"));
        }
        try (ConfigurableApplicationContext app = boot()) {
            WorkflowService service = app.getBean(WorkflowService.class);
            service.decide(runId, "release_approval", ApprovalDecision.APPROVED, "release-manager", "ship it");

            RunView view = service.resume(runId, Map.of());

            assertEquals(RunStatus.COMPLETED, view.status(), view.stopReason());
            assertEquals(RunStatus.COMPLETED, service.status(runId));
            assertTrue(service.verifyAudit(runId).valid(), "one unbroken chain across all restarts");
        }
    }
}
