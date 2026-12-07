package org.sdlcagents.agents.graph;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.analysis.BaselineView;
import org.sdlcagents.agents.analysis.CodebaseAnalysisAgent;
import org.sdlcagents.agents.design.Design;
import org.sdlcagents.agents.design.DesignAgent;
import org.sdlcagents.agents.docs.DocsAgent;
import org.sdlcagents.agents.implementation.ImplementationAgent;
import org.sdlcagents.agents.implementation.PlannedFiles;
import org.sdlcagents.agents.observe.ObservedAgent;
import org.sdlcagents.agents.planning.PlanStage;
import org.sdlcagents.agents.planning.PlannerAgent;
import org.sdlcagents.agents.release.ReleaseReadinessAgent;
import org.sdlcagents.agents.requirements.ClarifyAgent;
import org.sdlcagents.agents.requirements.RequirementsAgent;
import org.sdlcagents.agents.requirements.RequirementsSpec;
import org.sdlcagents.agents.review.SecurityReview;
import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.agents.testing.TestAgent;
import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.policy.PolicyEngine;
import org.springframework.ai.chat.client.ChatClient;

/**
 * The SDLC graph:
 * intake -> {requirements -> clarify?, codebase_analysis?} -> design -> plan [design_approval]
 * -> implement -> {tests, security_review, docs} -> release_readiness [release_approval].
 */
public final class SdlcGraph {

    private final ChatClient chat;
    private final BuildRunner builds;
    private final PolicyEngine policy;
    private final ObservationRegistry observations;

    public SdlcGraph(ChatClient chat, BuildRunner builds, PolicyEngine policy, ObservationRegistry observations) {
        this.chat = chat;
        this.builds = builds;
        this.policy = policy;
        this.observations = observations;
    }

    /** A new graph for one engine invocation (the engine may insert stages into it). */
    public StageGraph create() {
        AgentModel model = new AgentModel(chat);
        StageGraph graph = new StageGraph();
        graph.add(stage("intake", "Orchestrator", new IntakeAgent())
                .fingerprintExtra(ctx -> requirementAndCode(ctx))
                .build());
        graph.add(stage("requirements", "RequirementsAgent", new RequirementsAgent(model))
                .dependsOn("intake")
                .usesInputs(true)
                .maxRetries(2)
                .retryOnGateFailure(true)
                .exitGate("every FR has acceptance criteria", ctx -> acceptanceCoversRequirements(ctx))
                .build());
        graph.add(stage("clarify", "ClarifyGate", new ClarifyAgent())
                .dependsOn("requirements")
                .condition(ctx -> Boolean.TRUE.equals(ctx.output("requirements").get("needsClarification")))
                .approval((ctx, out) -> Optional.of(new ApprovalRequest("clarify", String.valueOf(out.get("summary")))))
                .build());
        graph.add(stage("codebase_analysis", "CodebaseAnalysisAgent", new CodebaseAnalysisAgent(model))
                .dependsOn("intake")
                .condition(ctx -> BaselineView.hasJavaSources(ctx))
                .fingerprintExtra(ctx -> requirementAndCode(ctx))
                .build());
        graph.add(stage("design", "DesignAgent", new DesignAgent(model))
                .dependsOn("requirements", "clarify", "codebase_analysis")
                .maxRetries(2)
                .retryOnGateFailure(true)
                .entryGate("requirements are available", ctx -> ctx.hasOutput("requirements")
                        ? GateResult.pass("present") : GateResult.fail("no requirements"))
                .exitGate("every FR maps to a component", ctx -> designCoversRequirements(ctx))
                .build());
        graph.add(PlanStage.builder(observed("plan", "PlannerAgent", new PlannerAgent(chat)), policy)
                .dependsOn("design")
                .build());
        graph.add(stage("implement", "ImplementationAgent", new ImplementationAgent(model))
                .dependsOn("plan", "design")
                .maxRetries(1)
                .retryOnGateFailure(true)
                .rollbackOnFailure(true)
                .exitGate("every planned code file was written", ctx -> plannedFilesWritten(ctx))
                .build());
        graph.add(stage("tests", "TestAgent", new TestAgent(builds))
                .dependsOn("implement")
                .maxRetries(2)
                .feedbackTo("implement", 3)
                .rollbackOnFailure(true)
                .exitGate("tests ran and passed", ctx -> TestAgent.testsRan(ctx))
                .build());
        graph.add(stage("security_review", "SecurityReview", new SecurityReview())
                .dependsOn("implement")
                .maxRetries(0)
                .rollbackOnFailure(true)
                .exitGate("no blocking policy finding", ctx -> SecurityReview.noBlockingFindings(ctx))
                .build());
        graph.add(stage("docs", "DocsAgent", new DocsAgent(model))
                .dependsOn("implement")
                .maxRetries(1)
                .rollbackOnFailure(true)
                .exitGate("API contract covers every route", ctx -> DocsAgent.contractCoversRoutes(ctx))
                .build());
        graph.add(stage("release_readiness", "ReleaseReadinessAgent", new ReleaseReadinessAgent(model, builds))
                .dependsOn("tests", "security_review", "docs")
                .maxRetries(0)
                .rollbackOnFailure(true)
                .exitGate("release checklist is green", ctx -> ReleaseReadinessAgent.checklistGreen(ctx))
                .approval((ctx, out) -> Optional.of(new ApprovalRequest("release_approval",
                        mockFallbackWarning(ctx) + "UAT: release candidate is ready.\nChecklist: " + out.get("checklist")
                                + "\nChanged files: " + out.get("changedFiles"))))
                .build());
        graph.validate();
        return graph;
    }

    /** Neither intake nor analysis reads the human answers, so new answers must not re-run them. */
    private static List<String> requirementAndCode(WorkflowContext ctx) {
        return List.of(ctx.requirement(), BaselineView.treeHash(ctx));
    }

    private StageAgent observed(String stage, String agentName, StageAgent agent) {
        return new ObservedAgent(stage, agentName, agent, observations);
    }

    private StageDefinition.Builder stage(String name, String agentName, StageAgent agent) {
        return StageDefinition.builder(name, observed(name, agentName, agent));
    }

    private static GateResult acceptanceCoversRequirements(WorkflowContext ctx) {
        RequirementsSpec spec = Outputs.read(ctx.output("requirements"), RequirementsSpec.class);
        Set<String> covered = new LinkedHashSet<>();
        for (RequirementsSpec.Acceptance a : spec.acceptance()) {
            covered.addAll(a.covers());
        }
        return coverage(spec, covered, "acceptance criteria");
    }

    private static GateResult designCoversRequirements(WorkflowContext ctx) {
        RequirementsSpec spec = Outputs.read(ctx.output("requirements"), RequirementsSpec.class);
        Set<String> covered = new LinkedHashSet<>();
        for (Design.Component c : Outputs.read(ctx.output("design"), Design.class).components()) {
            covered.addAll(c.covers());
        }
        return coverage(spec, covered, "a component");
    }

    private static GateResult coverage(RequirementsSpec spec, Set<String> covered, String what) {
        List<String> missing = new ArrayList<>();
        for (RequirementsSpec.Item item : spec.functional()) {
            if (!covered.contains(item.id())) {
                missing.add(item.id());
            }
        }
        if (spec.functional().isEmpty()) {
            return GateResult.fail("no functional requirements");
        }
        return missing.isEmpty() ? GateResult.pass("every FR has " + what)
                : GateResult.fail("FRs without " + what + ": " + missing);
    }

    /**
     * Under the real profile a stage may have been answered by the mock after the provider failed. The
     * release approver must see that before anything else.
     */
    static String mockFallbackWarning(WorkflowContext ctx) {
        Set<String> stages = new LinkedHashSet<>();
        for (AuditEvent event : ctx.services().audit().events()) {
            if ("llm_fallback".equals(event.type())) {
                stages.add(event.stage());
            }
        }
        if (stages.isEmpty()) {
            return "";
        }
        return "WARNING: MOCK FALLBACK USED. The real model failed and canned mock output was used by: "
                + String.join(", ", stages) + ". Do not treat that output as the work of the real model.\n\n";
    }

    private static GateResult plannedFilesWritten(WorkflowContext ctx) {
        Object written = ctx.output("implement").get("files");
        List<String> missing = new ArrayList<>();
        for (String file : PlannedFiles.code(ctx)) {
            if (!(written instanceof List<?> list) || !list.contains(file)) {
                missing.add(file);
            }
        }
        return missing.isEmpty() ? GateResult.pass("all planned code files written")
                : GateResult.fail("planned files not written: " + missing);
    }
}
