package org.sdlcagents.app.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.sdlcagents.agents.fault.Fault;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.app.workflow.RunView;
import org.sdlcagents.app.workflow.WorkflowService;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.engine.RunStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** Drills and the scripted ambiguous steps through the application, with saved outputs. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:drill;DB_CLOSE_DELAY=-1", "sdlc.home=..",
        "sdlc.runs-dir=target/drill-runs", "sdlc.scenarios-dir=target/drill-scenarios"})
@Import(DemoFlowTest.FakeBuilds.class)
class DemoFlowTest {

    @TestConfiguration
    static class FakeBuilds {

        @Bean
        @Primary
        BuildRunner fakeBuildRunner() {
            return (project, goal) -> new BuildResult(true, 14, 0, 0, 0, List.of(), 0.9, "");
        }
    }

    @Autowired
    private WorkflowService service;
    @Autowired
    private DrillCheck drills;
    @Autowired
    private AuditStore audits;

    private static String requirement(String scenario) throws IOException {
        return Files.readString(Path.of("..", "scenarios", scenario, "requirement.txt"));
    }

    private static String saved(String folder, String file) throws IOException {
        return Files.readString(Path.of("target", "drill-scenarios").resolve(folder).resolve(file));
    }

    @Test
    void secretLeakDrillIsSavedUnderItsOwnFolder() throws IOException {
        RunView view = service.startDrill(Fault.SECRET_LEAK, requirement("brownfield"));

        assertTrue(drills.passed(Fault.SECRET_LEAK, view), drills.checks(Fault.SECRET_LEAK, view).toString());
        assertTrue(saved("faults/secret-leak", "summary.md").contains("Fault drill: secret-leak"));
        assertTrue(saved("faults/secret-leak", "audit.jsonl").contains("policy_block"));
        assertTrue(!saved("faults/secret-leak", "audit.jsonl").contains(Fault.FAKE_SECRET));
    }

    @Test
    void llmOutageDrillFlagsTheSavedReleaseReport() throws IOException {
        RunView view = service.startDrill(Fault.LLM_OUTAGE, requirement("brownfield"));

        assertTrue(drills.passed(Fault.LLM_OUTAGE, view), drills.checks(Fault.LLM_OUTAGE, view).toString());
        assertTrue(saved("faults/llm-outage", "release_report.md").startsWith("> **WARNING: MOCK FALLBACK USED**"));
        assertTrue(saved("faults/llm-outage", "approval_request_release_approval.md")
                .contains("WARNING: MOCK FALLBACK USED"));
    }

    @Test
    void aScriptedClarifyApprovalIsAuditedAsAutomatic() throws IOException {
        RunView view = service.start("ambiguous", requirement("ambiguous"), true);
        assertEquals(RunStatus.AWAITING_APPROVAL, view.status());

        service.decideScripted(view.runId(), "clarify", ApprovalDecision.APPROVED, "demo-product-owner", "scripted");
        view = service.resume(view.runId(), java.util.Map.of());

        assertEquals(RunStatus.COMPLETED, view.status(), view.stopReason());
        for (AuditEvent event : audits.events(view.runId())) {
            if (event.type().equals("approval") && !event.dataJson().contains("\"PENDING\"")) {
                assertTrue(event.dataJson().contains("\"auto_approved\":true"), event.dataJson());
            }
        }
        assertTrue(saved("ambiguous", "summary.md").contains("## Resumes and re-planning"));
        assertTrue(saved("ambiguous", "clarifications.md").contains("threat_scope"));
    }
}
