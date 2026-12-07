package org.sdlcagents.agents.graph;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.analysis.ExistingProject;
import org.sdlcagents.agents.observe.SpanTagFilter;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.InMemoryApprovalStore;
import org.sdlcagents.core.approval.PreApprovals;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.audit.InMemoryAuditStore;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.context.WorkflowServices;
import org.sdlcagents.core.engine.EngineSettings;
import org.sdlcagents.core.engine.InMemoryWorkflowStateStore;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.WorkflowEngine;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

/** One run of the real SDLC graph with the demo standing approvals. */
final class SdlcRun {

    static final String RUN_ID = "wf-42";

    final Path dir;
    final PolicyEngine policy = PolicyEngine.load(Path.of("..", "policy", "policy.json"));
    final InMemoryAuditStore auditStore = new InMemoryAuditStore();
    final List<Observation.Context> spans = new CopyOnWriteArrayList<>();
    final InMemoryApprovalStore approvalStore = new InMemoryApprovalStore();
    final InMemoryWorkflowStateStore stateStore = new InMemoryWorkflowStateStore();
    Map<String, String> answers = Map.of();
    Map<String, ApprovalRecord> standing = PreApprovals.load(Path.of("..", "policy", "approvals.demo.json"));
    WorkflowContext ctx;
    WorkflowEngine engine;

    SdlcRun(Path dir) {
        this.dir = dir;
    }

    RunStatus run(String scenario, String requirement, ChatModel model, BuildRunner builds) {
        ObservationRegistry observations = ObservationRegistry.create();
        observations.observationConfig().observationFilter(new SpanTagFilter()).observationHandler(
                new ObservationHandler<Observation.Context>() {
                    @Override
                    public void onStop(Observation.Context context) {
                        spans.add(context);
                    }

                    @Override
                    public boolean supportsContext(Observation.Context context) {
                        return true;
                    }
                });
        AuditLog audit = new AuditLog(RUN_ID, auditStore);
        ApprovalGateway approvals = new ApprovalGateway(RUN_ID, approvalStore, standing);
        GuardedWriter writer = new GuardedWriter(new Workspace(workspace()), policy, audit,
                dir.resolve("run").resolve("snapshots").resolve("baseline"));
        ctx = new WorkflowContext(RUN_ID, scenario, requirement, dir.resolve("run"), new WorkflowServices(
                policy, approvals, audit, new RunMetrics(new SimpleMeterRegistry(), scenario), writer));
        SdlcGraph graph = new SdlcGraph(ChatClient.create(model, observations), builds, policy, observations);
        ctx.putAnswers(answers);
        engine = new WorkflowEngine(graph.create(), ctx, Map.of(), stateStore, new KillSwitch(),
                EngineSettings.defaults().withInitialBackoff(Duration.ofMillis(1)));
        return engine.run();
    }

    void seedFromGreenfieldOutput() {
        ExistingProject.copyInto(Path.of("..", "scenarios", "greenfield", "workspace"), workspace());
    }

    Path workspace() {
        return dir.resolve("workspace");
    }

    List<String> auditTypes() {
        return auditStore.events(RUN_ID).stream().map(e -> e.type()).toList();
    }

    List<AuditEvent> events() {
        return auditStore.events(RUN_ID);
    }
}
