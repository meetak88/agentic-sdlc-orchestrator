package org.sdlcagents.app.workflow;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

import org.sdlcagents.agents.mock.MockTemplates;
import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.persistence.RunEntity;
import org.sdlcagents.app.persistence.RunRepository;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.ApprovalStore;
import org.sdlcagents.core.approval.PendingApproval;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.audit.AuditVerification;
import org.sdlcagents.core.audit.AuditVerifier;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageRecord;
import org.sdlcagents.core.engine.StageStatus;
import org.sdlcagents.core.engine.WorkflowSnapshot;
import org.sdlcagents.core.engine.WorkflowStateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Lifecycle of workflow runs: start, decide, resume, halt, inspect. The blocking methods are used by
 * the demo runner; the {@code *InBackground} ones by the REST API, so that a run can be halted while
 * it executes. A run is never executed twice at the same time.
 */
@Service
public class WorkflowService {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowService.class);
    private static final Set<String> SCENARIOS = Set.of("greenfield", "brownfield", "ambiguous");

    private final SdlcProperties properties;
    private final KillSwitch killSwitch;
    private final RunRepository runs;
    private final WorkflowStateStore states;
    private final ApprovalStore approvals;
    private final AuditStore auditStore;
    private final AuditLogs audits;
    private final RunExecutor executor;
    private final ExecutorService background;
    private final Set<String> executing = ConcurrentHashMap.newKeySet();

    public WorkflowService(SdlcProperties properties, KillSwitch killSwitch, RunRepository runs,
                           WorkflowStateStore states, ApprovalStore approvals, AuditStore auditStore, AuditLogs audits,
                           RunExecutor executor, ExecutorService background) {
        this.properties = properties;
        this.killSwitch = killSwitch;
        this.runs = runs;
        this.states = states;
        this.approvals = approvals;
        this.auditStore = auditStore;
        this.audits = audits;
        this.executor = executor;
        this.background = background;
    }

    /** Creates a run and executes it until it completes, fails, or needs a human. */
    public RunView start(String scenario, String requirement, boolean autoApprove) {
        String runId = create(scenario, requirement, autoApprove);
        claim(runId);
        return executeClaimed(runId, Map.of());
    }

    public String startInBackground(String scenario, String requirement, boolean autoApprove) {
        String runId = create(scenario, requirement, autoApprove);
        claim(runId);
        submit(runId, Map.of());
        return runId;
    }

    /** Continues a run; completed work is reused. {@code answers} are keyed by assumption key. */
    public RunView resume(String runId, Map<String, String> answers) {
        claimForResume(runId);
        return executeClaimed(runId, answers);
    }

    public void resumeInBackground(String runId, Map<String, String> answers) {
        claimForResume(runId);
        submit(runId, answers);
    }

    /** Records a human decision on a pending checkpoint. Resume the run to act on it. */
    public ApprovalRecord decide(String runId, String checkpoint, ApprovalDecision decision, String approver,
                                 String note) {
        find(runId);
        if (executing.contains(runId)) {
            throw new IllegalStateException("run " + runId + " is still executing; decide when it has paused");
        }
        ApprovalRecord record = new ApprovalGateway(runId, approvals).decidePending(checkpoint, decision, approver, note);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("checkpoint", checkpoint);
        data.put("decision", decision.name());
        data.put("auto_approved", false);
        data.put("note", record.note());
        data.put("evidence_hash", record.evidenceHash());
        audits.of(runId).record("approval", null, approver, data);
        return record;
    }

    /** Operator safe-stop: no new stage starts, and approvals do not continue the run until it is resumed. */
    public void halt(String runId, String reason) {
        RunEntity run = find(runId);
        run.halt(reason);
        runs.save(run);
        killSwitch.halt(runId, reason);
        audits.of(runId).record("halt_requested", null, "operator", Map.of("reason", reason));
    }

    public boolean isHalted(String runId) {
        return find(runId).haltReason() != null;
    }

    public AuditVerification verifyAudit(String runId) {
        find(runId);
        return AuditVerifier.verify(auditStore.events(runId));
    }

    public RunStatus status(String runId) {
        return describe(runId).status();
    }

    public Path runDir(String runId) {
        return Path.of(find(runId).runDir());
    }

    public RunStatusView describe(String runId) {
        RunEntity run = find(runId);
        boolean busy = executing.contains(runId);
        Map<String, StageStatus> stages = new LinkedHashMap<>();
        Map<String, PendingApproval> waiting = new TreeMap<>();
        RunStatus status = RunStatus.RUNNING;
        String stopReason = null;
        if (states.load(runId).isPresent()) {
            WorkflowSnapshot snapshot = states.load(runId).get();
            for (String stage : snapshot.graph().keySet()) {
                StageRecord record = snapshot.stages().get(stage);
                stages.put(stage, record == null ? StageStatus.PENDING : record.status());
            }
            for (PendingApproval p : approvals.pending(runId).values()) {
                if (stages.get(p.stage()) == StageStatus.AWAITING_APPROVAL) {
                    waiting.put(p.checkpoint(), p);
                }
            }
            if (!busy) {
                status = snapshot.status();
                stopReason = snapshot.stopReason();
            }
        }
        return new RunStatusView(runId, run.scenario(), status, stopReason, busy, run.autoApprove(), run.haltReason(),
                stages, waiting);
    }

    private String create(String scenario, String requirement, boolean autoApprove) {
        if (scenario == null || !SCENARIOS.contains(scenario)) {
            throw new IllegalArgumentException("unknown scenario " + scenario + ", expected one of " + SCENARIOS);
        }
        if (requirement == null || requirement.isBlank()) {
            throw new IllegalArgumentException("a requirement is needed");
        }
        String runId = scenario + "-" + UUID.randomUUID().toString().substring(0, 8);
        Path runDir = properties.runsPath().resolve(runId).toAbsolutePath();
        if (scenario.equals("brownfield")) {
            MockTemplates.seedBrownfield(runDir.resolve("workspace"));
        }
        runs.save(new RunEntity(runId, scenario, requirement, runDir.toString(), autoApprove));
        return runId;
    }

    private RunEntity find(String runId) {
        return runs.findById(runId).orElseThrow(() -> new UnknownRunException("unknown run " + runId));
    }

    private void claim(String runId) {
        if (!executing.add(runId)) {
            throw new IllegalStateException("run " + runId + " is already executing");
        }
    }

    /** Resuming is the explicit way to lift a halt. */
    private void claimForResume(String runId) {
        RunEntity run = find(runId);
        claim(runId);
        run.halt(null);
        runs.save(run);
        killSwitch.clear(runId);
    }

    private RunView executeClaimed(String runId, Map<String, String> answers) {
        try {
            return executor.execute(find(runId), answers);
        } finally {
            executing.remove(runId);
        }
    }

    private void submit(String runId, Map<String, String> answers) {
        background.submit(() -> {
            try {
                executeClaimed(runId, answers);
            } catch (RuntimeException e) {
                LOG.error("run {} stopped with an error", runId, e);
            }
        });
    }
}
