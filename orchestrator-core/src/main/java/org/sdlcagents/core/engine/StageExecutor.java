package org.sdlcagents.core.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Callable;

import io.github.resilience4j.retry.Retry;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.context.GateFailedException;
import org.sdlcagents.core.context.PolicyViolationException;
import org.sdlcagents.core.context.StageException;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.Gate;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.workspace.GuardedWriter;

/**
 * Runs one stage under governance:
 * condition -> fingerprint reuse -> entry gates -> agent with bounded retries ->
 * exit gates -> fallback -> evidence-bound human approval -> record.
 */
final class StageExecutor {

    /** Outcome of the agent part of a stage (before approval). */
    private record Attempted(Map<String, Object> output, String error, boolean policyBlocked, int attempts) {
    }

    private final StageGraph graph;
    private final WorkflowContext ctx;
    private final RunLedger ledger;
    private final StageRetryFactory retries;
    private final EngineSettings settings;

    StageExecutor(StageGraph graph, WorkflowContext ctx, RunLedger ledger, EngineSettings settings) {
        this.graph = graph;
        this.ctx = ctx;
        this.ledger = ledger;
        this.settings = settings;
        this.retries = new StageRetryFactory(settings.initialBackoff());
    }

    StageStatus execute(StageDefinition stage) {
        String name = stage.name();
        AuditLog audit = ctx.services().audit();
        RunMetrics metrics = ctx.services().metrics();

        if (stage.condition() != null && !stage.condition().test(ctx)) {
            audit.record("stage_skipped", name, Map.of("reason", "condition not met"));
            ledger.record(name, new StageRecord(StageStatus.SKIPPED, null, null, 0, "", 0.0));
            return StageStatus.SKIPPED;
        }

        String fp = fingerprint(stage);
        StageRecord prior = ledger.prior(name);
        if (prior != null && prior.status() == StageStatus.SUCCEEDED && fp.equals(prior.fingerprint())
                && ctx.hasOutput(name)) {
            metrics.reused();
            audit.record("stage_reused", name, Map.of("fingerprint", fp, "reason", "inputs unchanged since last run"));
            ledger.record(name, prior);
            reapplyGrants(stage);
            return StageStatus.SUCCEEDED;
        }
        boolean resumeApproval = prior != null && prior.status() == StageStatus.AWAITING_APPROVAL
                && fp.equals(prior.fingerprint()) && ctx.hasOutput(name);
        if (prior != null && prior.status() == StageStatus.SUCCEEDED) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("old_fingerprint", prior.fingerprint());
            data.put("new_fingerprint", fp);
            data.put("changed_upstream", changedUpstream(name));
            audit.record("stage_invalidated", name, data);
            metrics.replan();
            ctx.forgetDecisions(name);
        }

        metrics.stageStarted(name);
        Map<String, Object> started = new LinkedHashMap<>();
        started.put("fingerprint", fp);
        started.put("deps", graph.depsOf(name));
        audit.record("stage_started", name, started);

        for (Gate gate : stage.entryGates()) {
            GateResult r = gate.check().check(ctx);
            auditGate(name, gate.name(), "entry", r);
            if (!r.passed()) {
                metrics.stageFinished(name, StageStatus.BLOCKED.name());
                record(name, StageStatus.BLOCKED, fp, null, 0, "entry gate " + gate.name() + ": " + r.detail());
                return StageStatus.BLOCKED;
            }
        }

        Attempted attempted;
        if (resumeApproval) {
            audit.record("stage_output_reused", name,
                    Map.of("reason", "awaiting approval: the evidence shown to the approver is kept"));
            attempted = new Attempted(ctx.output(name), null, false, prior.attempts());
        } else {
            ledger.countRun(name);
            attempted = runWithRetries(stage);
            attempted = maybeFallback(stage, attempted);
        }

        if (attempted.error() != null) {
            ctx.removeOutput(name);
            metrics.stageFinished(name, StageStatus.FAILED.name());
            record(name, StageStatus.FAILED, fp, null, attempted.attempts(), attempted.error());
            return StageStatus.FAILED;
        }
        Map<String, Object> output = attempted.output();

        if (stage.approval() != null) {
            Optional<ApprovalRequest> request = stage.approval().evaluate(ctx, output);
            if (request.isPresent()) {
                StageStatus decided = askHuman(stage, request.get(), output, fp, attempted.attempts());
                if (decided != null) {
                    return decided;
                }
            }
        }

        metrics.recovered(name);
        metrics.stageFinished(name, StageStatus.SUCCEEDED.name());
        String outputHash = CanonicalJson.fingerprint(output);
        record(name, StageStatus.SUCCEEDED, fp, outputHash, attempted.attempts(), "");
        audit.record("stage_succeeded", name, Map.of("attempts", attempted.attempts(), "output_hash", outputHash));
        return StageStatus.SUCCEEDED;
    }

    // ---------------------------------------------------------------- attempts

    private Attempted runWithRetries(StageDefinition stage) {
        String name = stage.name();
        AuditLog audit = ctx.services().audit();
        RunMetrics metrics = ctx.services().metrics();
        int[] attempts = {0};
        Callable<Map<String, Object>> body = () -> {
            attempts[0]++;
            metrics.attempt();
            ctx.forgetDecisions(name);
            Map<String, Object> out = runInStage(name, stage.agent());
            ctx.putOutput(name, out);
            checkExitGates(stage);
            return out;
        };
        Retry retry = retries.create(stage);
        retry.getEventPublisher().onRetry(event -> {
            metrics.failure(name);
            metrics.retry();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("attempt", event.getNumberOfRetryAttempts());
            data.put("error", describe(event.getLastThrowable()));
            data.put("backoff_ms", event.getWaitInterval().toMillis());
            audit.record("stage_retry", name, data);
        });
        try {
            Map<String, Object> out = Retry.decorateCallable(retry, body).call();
            return new Attempted(out, null, false, attempts[0]);
        } catch (PolicyViolationException pv) {
            metrics.policyBlock();
            metrics.failure(name);
            List<Object> findings = new ArrayList<>(pv.findings());
            audit.record("policy_block", name, Map.of("findings", findings));
            return new Attempted(null, "policy violation: " + pv.getMessage(), true, attempts[0]);
        } catch (Exception e) {
            metrics.failure(name);
            String error = describe(e);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("attempt", attempts[0]);
            data.put("error", error);
            data.put("retry", false);
            if (!(e instanceof StageException) && !(e instanceof TransientStageException)) {
                data.put("trace", shortTrace(e));
            }
            audit.record("stage_attempt_failed", name, data);
            return new Attempted(null, error, false, attempts[0]);
        }
    }

    private Attempted maybeFallback(StageDefinition stage, Attempted attempted) {
        if (attempted.error() == null || stage.fallback() == null || attempted.policyBlocked()) {
            return attempted;
        }
        String name = stage.name();
        ctx.services().metrics().fallback();
        ctx.services().audit().record("stage_fallback", name, Map.of("reason", attempted.error()));
        try {
            Map<String, Object> out = runInStage(name, stage.fallback());
            ctx.putOutput(name, out);
            checkExitGates(stage);
            return new Attempted(out, null, false, attempted.attempts());
        } catch (Exception e) {
            return new Attempted(null, "fallback failed: " + describe(e), false, attempted.attempts());
        }
    }

    /** Runs an agent on a clean slate and attributes its writes to the stage. */
    private Map<String, Object> runInStage(String name, StageAgent agent) throws Exception {
        GuardedWriter writer = ctx.services().writer();
        if (writer == null) {
            Map<String, Object> out = agent.run(ctx);
            return out == null ? new LinkedHashMap<>() : out;
        }
        undoEarlierWrites(name, writer);
        writer.enterStage(name);
        try {
            Map<String, Object> out = agent.run(ctx);
            return out == null ? new LinkedHashMap<>() : out;
        } finally {
            writer.leaveStage();
        }
    }

    /**
     * Before a stage runs (again), what an earlier attempt wrote is undone, so it cannot conflict with
     * the new edits or count twice against the change-size limits. The code-writing stage
     * ({@link EngineSettings#rollbackAnchor()}) goes back to the baseline; any other writing stage
     * (docs, tests) only loses its own writes, so the code it describes stays.
     */
    private void undoEarlierWrites(String name, GuardedWriter writer) {
        if (name.equals(settings.rollbackAnchor())) {
            if (writer.resetToBaseline()) {
                ctx.services().audit().record("workspace_reset", name,
                        Map.of("reason", "re-running from the baseline snapshot"));
                invalidateBuiltOn(name);
            }
            return;
        }
        List<String> restored = writer.revertStage(name);
        if (!restored.isEmpty()) {
            ctx.services().audit().record("workspace_reset", name,
                    Map.of("reason", "undoing this stage's earlier writes", "files", restored));
        }
    }

    /**
     * The reset removed everything written after the baseline, including what later stages added, so
     * none of their earlier results may be reused even if their inputs look unchanged.
     */
    private void invalidateBuiltOn(String anchor) {
        for (String later : graph.descendants(anchor)) {
            if (ledger.invalidatePrior(later)) {
                ctx.services().metrics().replan();
                ctx.services().audit().record("stage_invalidated", later,
                        Map.of("reason", "workspace rebuilt because " + anchor + " runs again"));
            }
        }
    }

    private void checkExitGates(StageDefinition stage) {
        for (Gate gate : stage.exitGates()) {
            GateResult r = gate.check().check(ctx);
            auditGate(stage.name(), gate.name(), "exit", r);
            if (!r.passed()) {
                throw new GateFailedException("exit gate " + gate.name() + ": " + r.detail());
            }
        }
    }

    // ----------------------------------------------------------------- approval

    /** Returns the final status if the approval stops the stage (pending / denied), or null when approved. */
    private StageStatus askHuman(StageDefinition stage, ApprovalRequest request, Map<String, Object> output,
                                 String fp, int attempts) {
        String name = stage.name();
        RunMetrics metrics = ctx.services().metrics();
        String evidence = evidence(output, request);
        ApprovalRecord decision = ctx.services().approvals().request(request.checkpoint(), request.summary(), evidence);
        metrics.approval(decision.decision().name());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("checkpoint", request.checkpoint());
        data.put("decision", decision.decision().name());
        data.put("auto_approved", decision.autoApproved());
        data.put("note", decision.note() == null ? "" : decision.note());
        data.put("evidence_hash", evidence);
        data.put("grant_paths", request.grantPaths());
        data.put("grant_dependencies", request.grantDependencies());
        String actor = decision.approver() == null ? "human" : decision.approver();
        ctx.services().audit().record("approval", name, actor, data);

        writeRequest(request, decision, evidence);
        if (decision.decision() == ApprovalDecision.PENDING) {
            ctx.services().approvals().markPending(request.checkpoint(), name, evidence, request.summary());
            metrics.stageFinished(name, StageStatus.AWAITING_APPROVAL.name());
            record(name, StageStatus.AWAITING_APPROVAL, fp, evidence, attempts, "");
            return StageStatus.AWAITING_APPROVAL;
        }
        if (decision.decision() == ApprovalDecision.DENIED) {
            ctx.removeOutput(name);
            metrics.stageFinished(name, StageStatus.FAILED.name());
            record(name, StageStatus.FAILED, fp, null, attempts, "approval denied at checkpoint " + request.checkpoint());
            return StageStatus.FAILED;
        }
        ctx.decide(name, "Approved checkpoint '" + request.checkpoint() + "'", decision.note(),
                ctx.decisionsFor(name), List.of(), decision.approver());
        applyGrants(request, decision.approver());
        return null;
    }

    /** Keeps what was put in front of the approver, also when a standing approval answered it. */
    private void writeRequest(ApprovalRequest request, ApprovalRecord decision, String evidence) {
        String grants = "";
        if (request.hasGrants()) {
            grants = "Approving also allows writes to protected paths " + request.grantPaths()
                    + " and the new dependencies " + request.grantDependencies() + ".\n\n";
        }
        String outcome;
        if (decision.decision() == ApprovalDecision.PENDING) {
            outcome = "Decide with:\n\n    POST /workflows/" + ctx.runId() + "/approvals/" + request.checkpoint()
                    + "  {\"decision\":\"APPROVED\",\"approver\":\"<name>\"}\n";
        } else {
            outcome = "Decision: " + decision.decision() + " by " + decision.approver()
                    + (decision.autoApproved() ? " (AUTO: no human looked at this run)" : "") + "\n";
        }
        ctx.writeArtifact("approval_request_" + request.checkpoint() + ".md",
                "# Approval: " + request.checkpoint() + "\n\n" + request.summary() + "\n\n" + grants
                        + "Evidence hash: `" + evidence + "`\n\n" + outcome);
    }

    /** The approver sees the output and the grants it unlocks; both are bound into the evidence hash. */
    private static String evidence(Map<String, Object> output, ApprovalRequest request) {
        if (!request.hasGrants()) {
            return CanonicalJson.fingerprint(output);
        }
        Map<String, Object> evidence = new TreeMap<>();
        evidence.put("output", output);
        evidence.put("grant_paths", request.grantPaths());
        evidence.put("grant_dependencies", request.grantDependencies());
        return CanonicalJson.fingerprint(evidence);
    }

    private void applyGrants(ApprovalRequest request, String approver) {
        if (request.hasGrants() && ctx.services().writer() != null) {
            ctx.services().writer().grant(request.grantPaths(), request.grantDependencies(), approver);
        }
    }

    /**
     * Grants live in the writer of the current invocation. When an approved stage is reused on resume,
     * its grants are re-applied, but only if the stored decision still matches this evidence.
     */
    private void reapplyGrants(StageDefinition stage) {
        if (stage.approval() == null) {
            return;
        }
        Map<String, Object> output = ctx.output(stage.name());
        Optional<ApprovalRequest> request = stage.approval().evaluate(ctx, output);
        if (request.isEmpty() || !request.get().hasGrants()) {
            return;
        }
        Optional<ApprovalRecord> decision = ctx.services().approvals().decision(request.get().checkpoint());
        if (decision.isPresent() && decision.get().decision() == ApprovalDecision.APPROVED
                && evidence(output, request.get()).equals(decision.get().evidenceHash())) {
            applyGrants(request.get(), decision.get().approver());
        }
    }

    // ------------------------------------------------------------- fingerprints

    /**
     * Hash of everything a stage's result depends on: its definition version, the
     * agent version, the output hashes of its dependencies, run inputs (if used),
     * stage-specific extras and feedback from failed downstream stages.
     */
    String fingerprint(StageDefinition stage) {
        Map<String, Object> parts = new TreeMap<>();
        parts.put("stage", stage.name());
        parts.put("version", stage.version());
        parts.put("agent_version", settings.agentVersion());
        Map<String, Object> deps = new TreeMap<>();
        for (String d : graph.depsOf(stage.name())) {
            StageRecord r = ledger.latest(d);
            deps.put(d, r == null ? null : r.outputHash());
        }
        parts.put("deps", deps);
        if (stage.usesInputs()) {
            parts.put("inputs", ctx.inputs());
        }
        if (stage.fingerprintExtra() != null) {
            parts.put("extra", stage.fingerprintExtra().value(ctx));
        }
        List<String> feedback = ctx.feedbackFor(stage.name());
        if (!feedback.isEmpty()) {
            parts.put("feedback", feedback);
        }
        return CanonicalJson.fingerprint(parts);
    }

    private List<String> changedUpstream(String name) {
        List<String> changed = new ArrayList<>();
        for (String d : graph.depsOf(name)) {
            StageRecord now = ledger.current(d);
            StageRecord before = ledger.prior(d);
            String nowHash = now == null ? null : now.outputHash();
            String beforeHash = before == null ? null : before.outputHash();
            if (nowHash == null ? beforeHash != null : !nowHash.equals(beforeHash)) {
                changed.add(d);
            }
        }
        if (changed.isEmpty()) {
            changed.add("run inputs");
        }
        return changed;
    }

    // ------------------------------------------------------------------ helpers

    private void record(String name, StageStatus status, String fp, String outputHash, int attempts, String error) {
        ledger.record(name, new StageRecord(status, fp, outputHash, attempts, error,
                ctx.services().metrics().stageSeconds(name)));
    }

    private void auditGate(String stage, String gate, String kind, GateResult r) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("gate", gate);
        data.put("kind", kind);
        data.put("passed", r.passed());
        data.put("detail", r.detail());
        ctx.services().audit().record("gate", stage, data);
    }

    static String describe(Throwable t) {
        if (t instanceof TransientStageException) {
            return "transient: " + t.getMessage();
        }
        if (t instanceof StageException) {
            return t.getMessage();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    private static String shortTrace(Throwable t) {
        StringBuilder sb = new StringBuilder();
        StackTraceElement[] trace = t.getStackTrace();
        for (int i = 0; i < Math.min(5, trace.length); i++) {
            sb.append(trace[i]).append('\n');
        }
        return sb.toString();
    }
}
