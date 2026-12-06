package org.sdlcagents.app.workflow;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.micrometer.core.instrument.MeterRegistry;
import org.sdlcagents.agents.graph.SdlcGraph;
import org.sdlcagents.agents.mock.MockTemplates;
import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.persistence.RunEntity;
import org.sdlcagents.app.persistence.RunRepository;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.ApprovalStore;
import org.sdlcagents.core.approval.PreApprovals;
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
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.ChangeStore;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;
import org.springframework.stereotype.Service;

/**
 * Starts, decides, resumes and halts workflow runs. Everything a run needs is read back from the
 * database and its run directory, so each call may happen in a new process.
 */
@Service
public class WorkflowService {

    private static final Set<String> SCENARIOS = Set.of("greenfield", "brownfield", "ambiguous");

    private final SdlcProperties properties;
    private final SdlcGraph graph;
    private final PolicyEngine policy;
    private final KillSwitch killSwitch;
    private final MeterRegistry meters;
    private final RunRepository runs;
    private final WorkflowStateStore states;
    private final ApprovalStore approvals;
    private final AuditStore audits;
    private final ChangeStore changes;
    private final Set<String> executing = ConcurrentHashMap.newKeySet();

    public WorkflowService(SdlcProperties properties, SdlcGraph graph, PolicyEngine policy, KillSwitch killSwitch,
                           MeterRegistry meters, RunRepository runs, WorkflowStateStore states, ApprovalStore approvals,
                           AuditStore audits, ChangeStore changes) {
        this.properties = properties;
        this.graph = graph;
        this.policy = policy;
        this.killSwitch = killSwitch;
        this.meters = meters;
        this.runs = runs;
        this.states = states;
        this.approvals = approvals;
        this.audits = audits;
        this.changes = changes;
    }

    /** Creates a run and executes it until it completes, fails, or needs a human. */
    public RunView start(String scenario, String requirement, boolean autoApprove) {
        if (!SCENARIOS.contains(scenario)) {
            throw new IllegalArgumentException("unknown scenario " + scenario + ", expected one of " + SCENARIOS);
        }
        String runId = scenario + "-" + UUID.randomUUID().toString().substring(0, 8);
        Path runDir = properties.runsPath().resolve(runId).toAbsolutePath();
        if (scenario.equals("brownfield")) {
            MockTemplates.seedBrownfield(runDir.resolve("workspace"));
        }
        RunEntity run = runs.save(new RunEntity(runId, scenario, requirement, runDir.toString(), autoApprove));
        return execute(run, Map.of());
    }

    /** Records a human decision on a pending checkpoint. Call {@link #resume} to continue. */
    public ApprovalRecord decide(String runId, String checkpoint, ApprovalDecision decision, String approver,
                                 String note) {
        find(runId);
        ApprovalRecord record = new ApprovalGateway(runId, approvals).decidePending(checkpoint, decision, approver, note);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("checkpoint", checkpoint);
        data.put("decision", decision.name());
        data.put("note", record.note());
        data.put("evidence_hash", record.evidenceHash());
        new AuditLog(runId, audits).record("approval", null, approver, data);
        return record;
    }

    /** Continues a run; completed work is reused. {@code answers} are keyed by assumption key. */
    public RunView resume(String runId, Map<String, String> answers) {
        RunEntity run = find(runId);
        killSwitch.clear(runId);
        return execute(run, answers);
    }

    /** Operator safe-stop: no new stage starts. */
    public void halt(String runId, String reason) {
        find(runId);
        killSwitch.halt(runId, reason);
    }

    public AuditVerification verifyAudit(String runId) {
        return AuditVerifier.verify(audits.events(runId));
    }

    public RunStatus status(String runId) {
        return states.load(runId).map(s -> s.status())
                .orElseThrow(() -> new IllegalArgumentException("no saved state for run " + runId));
    }

    private RunEntity find(String runId) {
        return runs.findById(runId).orElseThrow(() -> new IllegalArgumentException("unknown run " + runId));
    }

    private RunView execute(RunEntity run, Map<String, String> answers) {
        String runId = run.runId();
        if (!executing.add(runId)) {
            throw new IllegalStateException("run " + runId + " is already executing");
        }
        try {
            Path runDir = Path.of(run.runDir());
            AuditLog audit = new AuditLog(runId, audits);
            Map<String, ApprovalRecord> standing = run.autoApprove()
                    ? PreApprovals.load(properties.demoApprovalsFile()) : Map.of();
            ApprovalGateway gateway = new ApprovalGateway(runId, approvals, standing);
            GuardedWriter writer = new GuardedWriter(new Workspace(runDir.resolve("workspace")), policy, audit,
                    runDir.resolve("snapshots").resolve("baseline"), changes);
            RunMetrics metrics = new RunMetrics(meters, run.scenario());
            WorkflowContext ctx = new WorkflowContext(runId, run.scenario(), run.requirement(), runDir,
                    new WorkflowServices(policy, gateway, audit, metrics, writer));
            ctx.putAnswers(answers);
            WorkflowEngine engine = new WorkflowEngine(graph.create(), ctx, Map.of(), states, killSwitch,
                    EngineSettings.defaults());
            RunStatus status = engine.run();
            ctx.writeArtifact("metrics.json", metrics.summary());
            return new RunView(runId, status, engine.stopReason(), engine.statuses(), gateway.pending(), runDir);
        } finally {
            executing.remove(runId);
        }
    }
}
