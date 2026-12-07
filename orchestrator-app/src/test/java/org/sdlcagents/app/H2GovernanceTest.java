package org.sdlcagents.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.approval.ApprovalStore;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.audit.AuditVerification;
import org.sdlcagents.core.audit.AuditVerifier;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.context.WorkflowServices;
import org.sdlcagents.core.engine.EngineSettings;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.WorkflowEngine;
import org.sdlcagents.core.engine.WorkflowStateStore;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.ChangeStore;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** Governance requirements 4 and 7 against the real H2 / JPA stores, with fake agents. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:governance;DB_CLOSE_DELAY=-1", "sdlc.home=..",
        "sdlc.runs-dir=target/runs", "sdlc.scenarios-dir=target/scenarios"})
class H2GovernanceTest {

    @Autowired
    private WorkflowStateStore states;
    @Autowired
    private ApprovalStore approvals;
    @Autowired
    private AuditStore audits;
    @Autowired
    private ChangeStore changes;
    @Autowired
    private PolicyEngine policy;
    @Autowired
    private JdbcTemplate jdbc;

    @TempDir
    Path dir;

    private final String runId = "run-" + UUID.randomUUID();
    private final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();

    private RunStatus run(StageGraph graph) {
        AuditLog audit = new AuditLog(runId, audits);
        GuardedWriter writer = new GuardedWriter(new Workspace(dir.resolve("workspace")), policy, audit,
                dir.resolve("baseline"), changes);
        WorkflowContext ctx = new WorkflowContext(runId, "test", "req", dir, new WorkflowServices(policy,
                new ApprovalGateway(runId, approvals), audit, new RunMetrics(new SimpleMeterRegistry(), "test"), writer));
        return new WorkflowEngine(graph, ctx, new HashMap<>(), states, new KillSwitch(),
                EngineSettings.defaults().withInitialBackoff(Duration.ofMillis(1))).run();
    }

    private StageDefinition.Builder counting(String name, String... deps) {
        return StageDefinition.builder(name, ctx -> {
            calls.putIfAbsent(name, new AtomicInteger());
            calls.get(name).incrementAndGet();
            return Map.of("by", name);
        }).dependsOn(deps);
    }

    private StageGraph approvalGraph() {
        StageGraph graph = new StageGraph();
        graph.add(counting("design").build());
        graph.add(counting("plan", "design")
                .approval((ctx, out) -> Optional.of(new ApprovalRequest("design_approval", "approve the plan")))
                .build());
        graph.add(counting("implement", "plan").build());
        return graph;
    }

    private int calls(String name) {
        return calls.containsKey(name) ? calls.get(name).get() : 0;
    }

    @Test
    void requirement4_humanCheckpointPausesAndResumeReusesCompletedWork() {
        assertEquals(RunStatus.AWAITING_APPROVAL, run(approvalGraph()));
        assertEquals(0, calls("implement"));
        assertEquals(RunStatus.AWAITING_APPROVAL, states.load(runId).orElseThrow().status());
        assertTrue(approvals.pending(runId).containsKey("design_approval"));

        new ApprovalGateway(runId, approvals)
                .decidePending("design_approval", ApprovalDecision.APPROVED, "tech-lead", "ok");

        assertEquals(RunStatus.COMPLETED, run(approvalGraph()));
        assertEquals(1, calls("design"));
        assertEquals(1, calls("plan"));
        assertEquals(1, calls("implement"));
        assertEquals("tech-lead", approvals.decision(runId, "design_approval").orElseThrow().approver());
        assertTrue(approvals.pending(runId).isEmpty());
    }

    @Test
    void requirement7_auditLogIsHashChainedAndTamperingIsDetected() {
        run(new StageGraph().add(counting("design").build()));
        assertTrue(AuditVerifier.verify(audits.events(runId)).valid());

        assertEquals(1, jdbc.update("update audit_event set actor = 'intruder' where run_id = ? and seq_no = 2", runId));

        AuditVerification result = AuditVerifier.verify(audits.events(runId));
        assertFalse(result.valid());
        assertEquals(2, result.brokenAtSeq());
    }
}
