package org.sdlcagents.app.workflow;

import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import io.micrometer.core.instrument.MeterRegistry;
import org.sdlcagents.agents.graph.SdlcGraph;
import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.persistence.RunEntity;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.ApprovalStore;
import org.sdlcagents.core.approval.PendingApproval;
import org.sdlcagents.core.approval.PreApprovals;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.context.WorkflowServices;
import org.sdlcagents.core.engine.EngineSettings;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;
import org.sdlcagents.core.engine.WorkflowEngine;
import org.sdlcagents.core.engine.WorkflowStateStore;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.ChangeStore;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;
import org.springframework.stereotype.Component;

/** One engine invocation: rebuilds the context from the database and run directory, runs, reports. */
@Component
public class RunExecutor {

    private final SdlcProperties properties;
    private final SdlcGraph graph;
    private final PolicyEngine policy;
    private final KillSwitch killSwitch;
    private final MeterRegistry meters;
    private final WorkflowStateStore states;
    private final ApprovalStore approvals;
    private final ChangeStore changes;
    private final AuditLogs audits;
    private final RunReporter reporter;

    public RunExecutor(SdlcProperties properties, SdlcGraph graph, PolicyEngine policy, KillSwitch killSwitch,
                       MeterRegistry meters, WorkflowStateStore states, ApprovalStore approvals, ChangeStore changes,
                       AuditLogs audits, RunReporter reporter) {
        this.properties = properties;
        this.graph = graph;
        this.policy = policy;
        this.killSwitch = killSwitch;
        this.meters = meters;
        this.states = states;
        this.approvals = approvals;
        this.changes = changes;
        this.audits = audits;
        this.reporter = reporter;
    }

    public RunView execute(RunEntity run, Map<String, String> answers) {
        String runId = run.runId();
        Path runDir = Path.of(run.runDir());
        AuditLog audit = audits.of(runId);
        Map<String, ApprovalRecord> standing = Map.of();
        if (run.autoApprove()) {
            standing = PreApprovals.load(properties.demoApprovalsFile());
        }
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
        reporter.report(run, status, metrics.summary());
        Map<String, PendingApproval> waiting = new TreeMap<>();
        for (PendingApproval p : gateway.pending().values()) {
            if (engine.statuses().get(p.stage()) == StageStatus.AWAITING_APPROVAL) {
                waiting.put(p.checkpoint(), p);
            }
        }
        return new RunView(runId, status, engine.stopReason(), engine.statuses(), waiting, runDir);
    }
}
