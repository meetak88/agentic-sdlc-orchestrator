package org.sdlcagents.agents.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.agents.mock.MockChatModel;
import org.sdlcagents.core.approval.ApprovalGateway;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.InMemoryApprovalStore;
import org.sdlcagents.core.approval.PreApprovals;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.audit.InMemoryAuditStore;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.context.WorkflowServices;
import org.sdlcagents.core.engine.EngineSettings;
import org.sdlcagents.core.engine.InMemoryWorkflowStateStore;
import org.sdlcagents.core.engine.KillSwitch;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.WorkflowEngine;
import org.sdlcagents.core.graph.PlanTask;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.metrics.RunMetrics;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.workspace.Edit;
import org.sdlcagents.core.workspace.GuardedWriter;
import org.sdlcagents.core.workspace.Workspace;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

/** The planner must declare every protected path and new dependency in its design_approval request. */
class PlannerAgentTest {

    private static final String RESOURCES = "src/main/resources/";

    @TempDir
    Path tmp;

    private final PolicyEngine policy = PolicyEngine.load(Path.of("..", "policy", "policy.json"));
    private final InMemoryApprovalStore approvalStore = new InMemoryApprovalStore();
    private final InMemoryAuditStore auditStore = new InMemoryAuditStore();
    private WorkflowContext ctx;

    @Test
    void greenfieldMockPlanDeclaresPomYmlMigrationAndEveryDependency() {
        Plan plan = planFor("greenfield", new MockChatModel(), Map.of(), RunStatus.AWAITING_APPROVAL);

        assertEquals(Set.of("pom.xml", RESOURCES + "application.yml",
                RESOURCES + "db/migration/V1__create_links.sql"), new TreeSet<>(plan.protectedPaths()));
        assertEquals(Set.of(
                "org.springframework.boot:spring-boot-starter-webmvc",
                "org.springframework.boot:spring-boot-starter-data-jpa",
                "org.springframework.boot:spring-boot-starter-validation",
                "org.springframework.boot:spring-boot-starter-cache",
                "org.springframework.boot:spring-boot-starter-actuator",
                "org.springframework.boot:spring-boot-starter-flyway",
                "org.springdoc:springdoc-openapi-starter-webmvc-ui",
                "com.h2database:h2",
                "org.springframework.boot:spring-boot-starter-test",
                "org.springframework.boot:spring-boot-starter-webmvc-test"), new TreeSet<>(plan.newDependencies()));
        assertEveryProtectedFileIsDeclared(plan);
        assertRequestCarriesTheDeclarations(plan);
    }

    @Test
    void brownfieldMockPlanDeclaresMigrationAndYmlAndAddsNoDependency() {
        Plan plan = planFor("brownfield", new MockChatModel(), Map.of(), RunStatus.AWAITING_APPROVAL);

        assertEquals(Set.of(RESOURCES + "application.yml", RESOURCES + "db/migration/V2__add_link_expiry.sql"),
                new TreeSet<>(plan.protectedPaths()));
        assertEquals(List.of(), plan.newDependencies());
        assertTrue(plan.tasks().stream().noneMatch(t -> t.files().contains("pom.xml")),
                "brownfield leaves the build file alone");
        assertEveryProtectedFileIsDeclared(plan);
        assertRequestCarriesTheDeclarations(plan);
    }

    @Test
    void autoApprovedGreenfieldPlanLetsEveryPlannedFileBeWritten() {
        planFor("greenfield", new MockChatModel(), PreApprovals.load(demo()), RunStatus.COMPLETED);
        assertTrue(Files.exists(tmp.resolve("workspace/pom.xml")));
        assertTrue(Files.exists(tmp.resolve("workspace/" + RESOURCES + "db/migration/V1__create_links.sql")));
    }

    @Test
    void autoApprovedBrownfieldPlanLetsEveryPlannedFileBeWritten() throws Exception {
        seed("pom.xml", "<project/>\n");
        seed(RESOURCES + "application.yml", "spring: {}\n");

        planFor("brownfield", new MockChatModel(), PreApprovals.load(demo()), RunStatus.COMPLETED);

        assertTrue(Files.readString(tmp.resolve("workspace/" + RESOURCES + "application.yml")).contains("stub"));
        assertTrue(Files.exists(tmp.resolve("workspace/" + RESOURCES + "db/migration/V2__add_link_expiry.sql")));
    }

    @Test
    void planThatOmitsAProtectedPathIsRejectedBeforeAnyHumanSeesIt() {
        ChatModel forgetful = prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage("""
                {"summary": "x",
                 "tasks": [{"id": "T1", "title": "build", "deps": [], "files": ["pom.xml"]}],
                 "protectedPaths": [], "newDependencies": []}
                """))));

        planFor("greenfield", forgetful, PreApprovals.load(demo()), RunStatus.FAILED);

        assertTrue(auditStore.events("run-1").stream()
                .anyMatch(e -> e.type().equals("gate") && e.dataJson().contains("protected path not declared: pom.xml")));
        assertFalse(auditStore.events("run-1").stream().anyMatch(e -> e.type().equals("approval")));
    }

    // ------------------------------------------------------------------ setup

    private static Path demo() {
        return Path.of("..", "policy", "approvals.demo.json");
    }

    private void seed(String file, String text) throws Exception {
        Path p = tmp.resolve("workspace").resolve(file);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    /** Runs plan -> fake implement through the real engine and returns the plan the model produced. */
    private Plan planFor(String scenario, ChatModel model, Map<String, ApprovalRecord> preapprovals,
                         RunStatus expected) {
        PlannerAgent planner = new PlannerAgent(ChatClient.create(model));
        StageGraph graph = new StageGraph()
                .add(PlanStage.builder(planner, policy).build())
                .add(StageDefinition.builder("implement", c -> {
                    c.services().writer().apply("all", stubEdits(c, Plan.from(c.output("plan"))));
                    return Map.of();
                }).dependsOn("plan").build());
        AuditLog audit = new AuditLog("run-1", auditStore);
        GuardedWriter writer = new GuardedWriter(new Workspace(tmp.resolve("workspace")), policy, audit,
                tmp.resolve("run/snapshots/baseline"));
        ctx = new WorkflowContext("run-1", scenario, "requirement with {braces}", tmp.resolve("run"),
                new WorkflowServices(policy, new ApprovalGateway("run-1", approvalStore, preapprovals), audit,
                        new RunMetrics(new SimpleMeterRegistry(), scenario), writer));
        InMemoryWorkflowStateStore state = new InMemoryWorkflowStateStore();
        RunStatus status = new WorkflowEngine(graph, ctx, Map.of(), state, new KillSwitch(),
                EngineSettings.defaults().withInitialBackoff(Duration.ofMillis(1))).run();
        assertEquals(expected, status, () -> String.valueOf(auditStore.events("run-1")));
        return expected == RunStatus.FAILED ? null : Plan.from(ctx.output("plan"));
    }

    /** Stands in for the coding agent: touches every planned file and adds every declared dependency. */
    private static List<Edit> stubEdits(WorkflowContext c, Plan plan) {
        Set<String> files = new TreeSet<>();
        for (PlanTask t : plan.tasks()) {
            files.addAll(t.files());
        }
        List<Edit> edits = new ArrayList<>();
        for (String file : files) {
            String content = "// stub\n";
            if (file.equals("pom.xml")) {
                StringBuilder pom = new StringBuilder("<project><dependencies>");
                for (String d : plan.newDependencies()) {
                    String[] ga = d.split(":");
                    pom.append("<dependency><groupId>").append(ga[0]).append("</groupId><artifactId>").append(ga[1])
                            .append("</artifactId></dependency>");
                }
                content = pom.append("</dependencies></project>\n").toString();
            }
            if (c.services().writer().workspace().read(file) == null) {
                edits.add(Edit.create(file, content, "all"));
            } else {
                edits.add(Edit.append(file, content, "all"));
            }
        }
        return edits;
    }

    private void assertEveryProtectedFileIsDeclared(Plan plan) {
        for (PlanTask t : plan.tasks()) {
            for (String file : t.files()) {
                if (!policy.checkPath(file).isEmpty()) {
                    assertTrue(plan.protectedPaths().contains(file), "undeclared protected path " + file);
                }
            }
        }
    }

    private void assertRequestCarriesTheDeclarations(Plan plan) {
        assertTrue(approvalStore.pending("run-1").containsKey(PlanStage.CHECKPOINT));
        assertEquals(new TreeSet<>(plan.protectedPaths()), PlanStage.approvalRequest(plan.toOutput()).grantPaths());
        assertEquals(new TreeSet<>(plan.newDependencies()),
                PlanStage.approvalRequest(plan.toOutput()).grantDependencies());
    }
}
