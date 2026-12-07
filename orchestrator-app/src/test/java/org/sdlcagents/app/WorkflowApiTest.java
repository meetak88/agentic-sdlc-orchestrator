package org.sdlcagents.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.json.CanonicalJson;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** The REST API driving the real graph with the mock model. Maven is replaced by a stand-in. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:api;DB_CLOSE_DELAY=-1", "sdlc.home=..",
        "sdlc.runs-dir=target/api-runs", "sdlc.scenarios-dir=target/api-scenarios"})
@AutoConfigureMockMvc
@Import(WorkflowApiTest.FakeBuilds.class)
class WorkflowApiTest {

    /** Lets a test hold a run inside its test stage. */
    static final class Gate {
        volatile CountDownLatch entered;
        volatile CountDownLatch release;
    }

    @TestConfiguration
    static class FakeBuilds {

        @Bean
        Gate gate() {
            return new Gate();
        }

        @Bean
        @Primary
        BuildRunner fakeBuildRunner(Gate gate) {
            return (project, goal) -> {
                if (gate.release != null && goal.equals("test")) {
                    gate.entered.countDown();
                    try {
                        gate.release.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                return new BuildResult(true, 7, 0, 0, 0, List.of(), 0.9, "");
            };
        }
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AuditStore audits;
    @Autowired
    private Gate gate;

    @BeforeEach
    void openGate() {
        gate.entered = null;
        gate.release = null;
    }

    private ResultActions send(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Map<?, ?> read(ResultActions result) throws Exception {
        return CanonicalJson.mapper().readValue(result.andReturn().getResponse().getContentAsString(), Map.class);
    }

    private String start(String scenario, boolean autoApprove) throws Exception {
        ResultActions result = send("/workflows", "{\"scenario\":\"" + scenario + "\",\"autoApprove\":" + autoApprove + "}")
                .andExpect(status().isAccepted());
        return (String) read(result).get("runId");
    }

    private Map<?, ?> awaitIdle(String runId) throws Exception {
        for (int i = 0; i < 600; i++) {
            Map<?, ?> view = read(mvc.perform(get("/workflows/" + runId)).andExpect(status().isOk()));
            if (Boolean.FALSE.equals(view.get("executing"))) {
                return view;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("run did not settle: " + runId);
    }

    private ResultActions decide(String runId, String checkpoint, String decision) throws Exception {
        return send("/workflows/" + runId + "/approvals/" + checkpoint,
                "{\"decision\":\"" + decision + "\",\"approver\":\"alice\"}");
    }

    private List<Map<?, ?>> approvals(String runId) {
        List<Map<?, ?>> out = new ArrayList<>();
        for (AuditEvent event : audits.events(runId)) {
            if (event.type().equals("approval")) {
                out.add(CanonicalJson.mapper().readValue(event.dataJson(), Map.class));
            }
        }
        return out;
    }

    @Test
    void pausesAtEachCheckpointAndIsResumedThroughTheApi() throws Exception {
        String runId = start("greenfield", false);
        Map<?, ?> view = awaitIdle(runId);
        assertEquals("AWAITING_APPROVAL", view.get("status"));
        assertTrue(((Map<?, ?>) view.get("pendingApprovals")).containsKey("design_approval"));

        decide(runId, "design_approval", "approve").andExpect(status().isAccepted());
        view = awaitIdle(runId);
        assertTrue(((Map<?, ?>) view.get("pendingApprovals")).containsKey("release_approval"), view.toString());

        decide(runId, "release_approval", "APPROVED").andExpect(status().isAccepted());
        assertEquals("COMPLETED", awaitIdle(runId).get("status"));

        mvc.perform(get("/workflows/" + runId + "/audit/verify")).andExpect(jsonPath("$.valid").value(true));
        mvc.perform(get("/workflows/" + runId + "/metrics"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.invocations.length()").value(3));
        for (Map<?, ?> approval : approvals(runId)) {
            assertEquals(Boolean.FALSE, approval.get("auto_approved"), approval.toString());
        }
        Path saved = Path.of("target", "api-scenarios", "greenfield");
        assertTrue(Files.readString(saved.resolve("audit.jsonl")).contains(runId));
        assertTrue(Files.readString(saved.resolve("metrics.json")).contains("endToEndSeconds"));
        assertTrue(Files.readString(saved.resolve("summary.md")).contains("| release_approval | APPROVED | alice | human |"));
    }

    @Test
    void autoApproveIsOptionalAndDefaultsToFalse() throws Exception {
        String runId = (String) read(send("/workflows", "{\"scenario\":\"greenfield\"}")
                .andExpect(status().isAccepted())).get("runId");

        Map<?, ?> view = awaitIdle(runId);

        assertEquals("AWAITING_APPROVAL", view.get("status"));
        assertTrue(((Map<?, ?>) view.get("pendingApprovals")).containsKey("design_approval"), view.toString());
        assertTrue(approvals(runId).stream().noneMatch(a -> Boolean.TRUE.equals(a.get("auto_approved"))));
    }

    @Test
    void autoApprovalsAreRecordedAsSuch() throws Exception {
        String runId = start("brownfield", true);
        assertEquals("COMPLETED", awaitIdle(runId).get("status"));

        List<Map<?, ?>> approvals = approvals(runId);
        assertEquals(2, approvals.size());
        for (Map<?, ?> approval : approvals) {
            assertEquals(Boolean.TRUE, approval.get("auto_approved"), approval.toString());
        }
        String summary = Files.readString(Path.of("target", "api-scenarios", "brownfield", "summary.md"));
        assertTrue(summary.contains("| design_approval | APPROVED | demo-tech-lead | AUTO (no human) |"), summary);
        assertTrue(summary.indexOf("| intake |") < summary.indexOf("| release_readiness |"), "stages in order");
    }

    @Test
    void ambiguousRequirementStopsEvenWithAutoApprove() throws Exception {
        Map<?, ?> view = awaitIdle(start("ambiguous", true));

        assertEquals("AWAITING_APPROVAL", view.get("status"));
        assertTrue(((Map<?, ?>) view.get("pendingApprovals")).containsKey("clarify"));
    }

    @Test
    void denialFailsTheRun() throws Exception {
        String runId = start("greenfield", false);
        awaitIdle(runId);

        decide(runId, "design_approval", "deny").andExpect(status().isAccepted());

        Map<?, ?> view = awaitIdle(runId);
        assertEquals("FAILED", view.get("status"));
        assertEquals("PENDING", ((Map<?, ?>) view.get("stages")).get("implement"));
    }

    @Test
    void haltStopsAnExecutingRunBeforeTheNextStage() throws Exception {
        gate.entered = new CountDownLatch(1);
        gate.release = new CountDownLatch(1);
        String runId = start("greenfield", true);
        assertTrue(gate.entered.await(30, TimeUnit.SECONDS));

        send("/workflows/" + runId + "/halt", "{\"reason\":\"incident\"}").andExpect(status().isAccepted());
        gate.release.countDown();

        Map<?, ?> view = awaitIdle(runId);
        assertEquals("HALTED", view.get("status"));
        assertEquals("PENDING", ((Map<?, ?>) view.get("stages")).get("release_readiness"));
        mvc.perform(get("/workflows/" + runId + "/audit/verify")).andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void anApprovalDoesNotRestartAHaltedRun() throws Exception {
        String runId = start("greenfield", false);
        awaitIdle(runId);
        send("/workflows/" + runId + "/halt", "{}").andExpect(status().isAccepted());

        decide(runId, "design_approval", "approve").andExpect(status().isAccepted());
        Map<?, ?> view = awaitIdle(runId);
        assertEquals("operator request", view.get("haltReason"));
        assertFalse("SUCCEEDED".equals(((Map<?, ?>) view.get("stages")).get("implement")));

        send("/workflows/" + runId + "/resume", "{}").andExpect(status().isAccepted());
        assertEquals("SUCCEEDED", ((Map<?, ?>) awaitIdle(runId).get("stages")).get("implement"));
    }

    @Test
    void badRequestsAreRejected() throws Exception {
        mvc.perform(get("/workflows/nope")).andExpect(status().isNotFound());
        send("/workflows", "{\"scenario\":\"other\"}").andExpect(status().isBadRequest());
        mvc.perform(post("/workflows/nope/halt").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType());
        String runId = start("greenfield", false);
        awaitIdle(runId);
        decide(runId, "release_approval", "approve").andExpect(status().isConflict());
        decide(runId, "design_approval", "maybe").andExpect(status().isBadRequest());
        send("/workflows/" + runId + "/approvals/design_approval", "{\"decision\":\"approve\"}")
                .andExpect(status().isBadRequest());
    }
}
