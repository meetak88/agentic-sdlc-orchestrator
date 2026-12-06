package org.sdlcagents.core.engine;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.InMemoryApprovalStore;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.audit.InMemoryAuditStore;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.context.WorkflowServices;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;

/**
 * Test fixture: durable stores shared across invocations (so a second {@link #run}
 * behaves like a resume after a restart) and fresh per-invocation context/metrics.
 */
public final class Harness {

    public static final String RUN_ID = "run-1";

    public final Path dir;
    public final InMemoryAuditStore auditStore = new InMemoryAuditStore();
    public final InMemoryApprovalStore approvalStore = new InMemoryApprovalStore();
    public final InMemoryWorkflowStateStore stateStore = new InMemoryWorkflowStateStore();
    public final KillSwitch killSwitch = new KillSwitch();
    public final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    public final PolicyEngine policy = PolicyEngine.load(Path.of("..", "policy", "policy.json"));
    public final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();
    public WorkflowContext ctx;
    public WorkflowEngine engine;
    /** Standing approvals by checkpoint (e.g. loaded from policy/approvals.demo.json). */
    public Map<String, ApprovalRecord> preapprovals = Map.of();

    public Harness(Path dir) {
        this.dir = dir;
    }

    public WorkflowContext newContext(String requirement) {
        AuditLog log = new AuditLog(RUN_ID, auditStore);
        RunMetrics metrics = new RunMetrics(registry, "test");
        ApprovalGateway approvals = new ApprovalGateway(RUN_ID, approvalStore, preapprovals);
        Workspace ws = new Workspace(workspaceDir());
        GuardedWriter writer = new GuardedWriter(ws, policy, log, runDir().resolve("snapshots").resolve("baseline"));
        ctx = new WorkflowContext(RUN_ID, "test", requirement, runDir(),
                new WorkflowServices(policy, approvals, log, metrics, writer));
        return ctx;
    }

    public RunStatus run(StageGraph graph, String requirement) {
        return run(graph, requirement, Map.of());
    }

    public RunStatus run(StageGraph graph, String requirement, Map<String, StageDefinition> optional) {
        newContext(requirement);
        EngineSettings settings = EngineSettings.defaults().withInitialBackoff(Duration.ofMillis(1));
        engine = new WorkflowEngine(graph, ctx, optional, stateStore, killSwitch, settings);
        return engine.run();
    }

    public Path workspaceDir() {
        return dir.resolve("workspace");
    }

    public Path runDir() {
        return dir.resolve("run");
    }

    /** Counts a call to the named agent and returns the new count. */
    public int call(String name) {
        if (!calls.containsKey(name)) {
            calls.put(name, new AtomicInteger());
        }
        return calls.get(name).incrementAndGet();
    }

    public int calls(String name) {
        if (calls.containsKey(name)) {
            return calls.get(name).get();
        }
        return 0;
    }

    public List<AuditEvent> events() {
        return auditStore.events(RUN_ID);
    }

    public List<String> eventTypes() {
        List<String> types = new ArrayList<>();
        for (AuditEvent e : events()) {
            types.add(e.type());
        }
        return types;
    }

    public List<AuditEvent> events(String type) {
        List<AuditEvent> out = new ArrayList<>();
        for (AuditEvent e : events()) {
            if (e.type().equals(type)) {
                out.add(e);
            }
        }
        return out;
    }

    public long count(String type) {
        return events(type).size();
    }

    /** A stage that counts its calls and returns {"by": name}. */
    public StageDefinition.Builder simple(String name, String... deps) {
        return StageDefinition.builder(name, c -> {
            call(name);
            return Map.of("by", name);
        }).dependsOn(deps);
    }
}
