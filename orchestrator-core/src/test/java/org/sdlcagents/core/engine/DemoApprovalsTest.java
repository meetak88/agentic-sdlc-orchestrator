package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.approval.ApprovalRecord;
import org.sdlcagents.core.approval.ApprovalRequest;
import org.sdlcagents.core.approval.PreApprovals;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.workspace.Edit;

/**
 * policy/approvals.demo.json lets unattended (--auto-approve) runs finish: design_approval
 * also unlocks the protected paths (pom.xml, migrations) and new dependencies the plan lists.
 */
class DemoApprovalsTest {

    private static final Path DEMO = Path.of("..", "policy", "approvals.demo.json");
    private static final String WEB = "org.springframework.boot:spring-boot-starter-web";
    private static final String H2 = "com.h2database:h2";
    private static final String VALIDATION = "org.springframework.boot:spring-boot-starter-validation";
    private static final String MIGRATION = "src/main/resources/db/migration/V2__add_expiry.sql";

    @TempDir
    Path tmp;

    /** What the plan says it will touch, and the edits implement then makes. */
    private record Plan(Set<String> paths, Set<String> dependencies, List<Edit> edits) {
    }

    private static Plan greenfield() {
        return new Plan(Set.of("pom.xml"), Set.of(WEB, H2), List.of(
                Edit.create("pom.xml", pom(WEB, H2), "T1"),
                Edit.create("src/main/java/org/example/Link.java", "record Link(String code) {}\n", "T2")));
    }

    private static Plan brownfield() {
        return new Plan(Set.of("pom.xml", MIGRATION), Set.of(VALIDATION), List.of(
                Edit.replace("pom.xml", "</dependencies>", dep(VALIDATION) + "</dependencies>", "T1"),
                Edit.create(MIGRATION, "ALTER TABLE link ADD COLUMN expires_at TIMESTAMP;\n", "T2")));
    }

    private static StageGraph graph(Harness h, Plan plan, boolean planRequestsGrants) {
        return new StageGraph()
                .add(StageDefinition.builder("plan", c -> {
                    h.call("plan");
                    return Map.of("paths", new ArrayList<>(plan.paths()),
                            "dependencies", new ArrayList<>(plan.dependencies()));
                }).approval((c, out) -> Optional.of(planRequestsGrants
                        ? new ApprovalRequest("design_approval", "plan", plan.paths(), plan.dependencies())
                        : new ApprovalRequest("design_approval", "plan"))).build())
                .add(StageDefinition.builder("implement", c -> {
                    h.call("implement");
                    c.services().writer().apply("T", plan.edits());
                    return Map.of("files", plan.edits().size());
                }).dependsOn("plan").maxRetries(0).build())
                .add(h.simple("release_readiness", "implement")
                        .approval((c, out) -> Optional.of(new ApprovalRequest("release_approval", "release")))
                        .build());
    }

    @Test
    void demoFilePreApprovesDesignAndReleaseButNotClarify() {
        Map<String, ApprovalRecord> demo = PreApprovals.load(DEMO);
        assertEquals(Set.of("design_approval", "release_approval"), demo.keySet());
        assertEquals(ApprovalDecision.APPROVED, demo.get("design_approval").decision());
        assertFalse(demo.containsKey("clarify"), "the ambiguous scenario must stop for a human");
    }

    @Test
    void greenfieldAutoApprovedRunWritesThePomAndFinishes() {
        Harness h = new Harness(tmp);
        h.preapprovals = PreApprovals.load(DEMO);

        assertEquals(RunStatus.COMPLETED, h.run(graph(h, greenfield(), true), "build a URL shortener"));

        assertTrue(Files.exists(h.workspaceDir().resolve("pom.xml")));
        assertEquals(1, h.count("change_grant"));
        assertTrue(h.events("change_grant").get(0).actor().equals("demo-tech-lead"));
    }

    @Test
    void brownfieldAutoApprovedRunChangesThePomAndAddsAMigration() throws Exception {
        Harness h = new Harness(tmp);
        Files.createDirectories(h.workspaceDir());
        Files.writeString(h.workspaceDir().resolve("pom.xml"), pom(WEB, H2));
        h.preapprovals = PreApprovals.load(DEMO);

        assertEquals(RunStatus.COMPLETED, h.run(graph(h, brownfield(), true), "add link expiry"));

        assertTrue(Files.readString(h.workspaceDir().resolve("pom.xml")).contains("spring-boot-starter-validation"));
        assertTrue(Files.exists(h.workspaceDir().resolve(MIGRATION)));
    }

    @Test
    void withoutTheDemoFileTheRunWaitsForAHuman() {
        Harness h = new Harness(tmp);
        assertEquals(RunStatus.AWAITING_APPROVAL, h.run(graph(h, greenfield(), true), "build a URL shortener"));
        assertEquals(0, h.calls("implement"));
    }

    @Test
    void checkpointApprovalWithoutGrantsDoesNotUnlockThePom() {
        Harness h = new Harness(tmp);
        h.preapprovals = PreApprovals.load(DEMO);

        assertEquals(RunStatus.FAILED, h.run(graph(h, greenfield(), false), "build a URL shortener"));
        assertEquals(1, h.count("policy_block"));
        assertFalse(Files.exists(h.workspaceDir().resolve("pom.xml")));
    }

    @Test
    void grantsAreReappliedWhenTheApprovedPlanIsReusedOnResume() {
        Harness h = new Harness(tmp);
        h.preapprovals = PreApprovals.load(DEMO);
        Plan plan = greenfield();
        StageGraph full = graph(h, plan, true);
        // First invocation: the operator halts right after the plan is approved, before implement.
        StageGraph haltAfterPlan = new StageGraph()
                .add(full.stage("plan"))
                .add(StageDefinition.builder("operator_pause", c -> {
                    h.killSwitch.halt(Harness.RUN_ID, "operator pause");
                    return Map.of();
                }).dependsOn("plan").build())
                .add(StageDefinition.builder("implement", full.stage("implement").agent())
                        .dependsOn("plan", "operator_pause").build());

        assertEquals(RunStatus.HALTED, h.run(haltAfterPlan, "build a URL shortener"));
        assertEquals(0, h.calls("implement"));

        h.killSwitch.clear(Harness.RUN_ID);
        assertEquals(RunStatus.COMPLETED, h.run(graph(h, plan, true), "build a URL shortener"));
        assertEquals(1, h.calls("plan"), "plan reused, not regenerated");
        assertEquals(2, h.count("change_grant"), "grants re-applied in the new invocation");
        assertTrue(Files.exists(h.workspaceDir().resolve("pom.xml")));
    }

    @Test
    void standingApprovalsNeedANamedApproverAndADecision() {
        assertThrows(IllegalArgumentException.class, () -> PreApprovals.fromJson(
                "{\"design_approval\": {\"decision\": \"APPROVED\", \"approver\": \"\"}}"));
        assertThrows(IllegalArgumentException.class, () -> PreApprovals.fromJson(
                "{\"design_approval\": {\"decision\": \"PENDING\", \"approver\": \"x\"}}"));
    }

    private static String dep(String ga) {
        String[] p = ga.split(":");
        return "<dependency><groupId>" + p[0] + "</groupId><artifactId>" + p[1] + "</artifactId></dependency>";
    }

    private static String pom(String... deps) {
        StringBuilder sb = new StringBuilder("<project><dependencies>");
        for (String d : deps) {
            sb.append(dep(d));
        }
        return sb.append("</dependencies></project>\n").toString();
    }
}
