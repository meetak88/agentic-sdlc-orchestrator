package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/** Governance 4: human approval checkpoints pause the run; resume reuses completed work. */
class ApprovalCheckpointTest {

    @TempDir
    Path tmp;

    private static StageGraph graph(Harness h) {
        return new StageGraph()
                .add(StageDefinition.builder("requirements", c -> {
                    h.call("requirements");
                    return Map.of("text", c.requirement());
                }).usesInputs(true).build())
                .add(StageDefinition.builder("plan", c -> {
                    h.call("plan");
                    return Map.of("tasks", 3, "for", c.output("requirements").get("text"));
                }).dependsOn("requirements")
                        .approval((c, out) -> Optional.of(new ApprovalRequest("design_approval", "3 tasks")))
                        .build())
                .add(h.simple("implement", "plan").build());
    }

    private static ApprovalGateway gateway(Harness h) {
        return new ApprovalGateway(Harness.RUN_ID, h.approvalStore);
    }

    @Test
    void runPausesAtCheckpointThenResumesWithoutRedoingWork() throws Exception {
        Harness h = new Harness(tmp);

        assertEquals(RunStatus.AWAITING_APPROVAL, h.run(graph(h), "shorten urls"));
        assertEquals(StageStatus.AWAITING_APPROVAL, h.engine.statuses().get("plan"));
        assertEquals(0, h.calls("implement"));
        assertTrue(gateway(h).pending().containsKey("design_approval"));
        assertTrue(Files.exists(h.runDir().resolve("artifacts/approval_request_design_approval.md")));

        gateway(h).decidePending("design_approval", ApprovalDecision.APPROVED, "tech-lead", "looks good");
        assertEquals(RunStatus.COMPLETED, h.run(graph(h), "shorten urls"));

        assertEquals(1, h.calls("requirements"), "completed stage reused on resume");
        assertEquals(1, h.calls("plan"), "the evidence the human approved is reused, not regenerated");
        assertEquals(1, h.calls("implement"));
        assertEquals(1, h.count("stage_reused"));
        assertTrue(h.ctx.decisions().stream().anyMatch(d -> d.actor().equals("tech-lead")));
    }

    @Test
    void deniedCheckpointFailsTheRun() {
        Harness h = new Harness(tmp);
        h.run(graph(h), "shorten urls");
        gateway(h).decidePending("design_approval", ApprovalDecision.DENIED, "tech-lead", "too risky");

        assertEquals(RunStatus.FAILED, h.run(graph(h), "shorten urls"));
        assertEquals(0, h.calls("implement"));
    }

    @Test
    void approvalIsVoidWhenTheEvidenceChanges() {
        Harness h = new Harness(tmp);
        h.run(graph(h), "shorten urls");
        gateway(h).decidePending("design_approval", ApprovalDecision.APPROVED, "tech-lead", "");

        // The requirement changes before resume: the plan changes, so the earlier approval no longer applies.
        assertEquals(RunStatus.AWAITING_APPROVAL, h.run(graph(h), "shorten urls with expiry"));
        assertEquals(2, h.calls("plan"));
        assertEquals(0, h.calls("implement"));
    }

    @Test
    void decisionsNeedAPendingCheckpointAndANamedApprover() {
        Harness h = new Harness(tmp);
        assertThrows(IllegalStateException.class,
                () -> gateway(h).decidePending("design_approval", ApprovalDecision.APPROVED, "x", ""));
        h.run(graph(h), "shorten urls");
        assertThrows(IllegalArgumentException.class,
                () -> gateway(h).decidePending("design_approval", ApprovalDecision.APPROVED, " ", ""));
    }
}
