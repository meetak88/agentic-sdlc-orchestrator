package org.sdlcagents.agents.release;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.agents.support.WorkspaceHash;
import org.sdlcagents.agents.testing.BuildResult;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.policy.PolicyFinding;

/**
 * CI/CD box of the design: {@code mvn verify}, coverage, policy and release notes. The checklist is
 * computed from facts; the model only writes the notes. Nothing is deployed.
 */
public final class ReleaseReadinessAgent implements StageAgent {

    static final double MIN_LINE_COVERAGE = 0.70;

    private static final String INSTRUCTIONS = """
            You write release notes from the evidence given: version, highlights, a rollback plan and open risks.
            Do not claim anything the evidence does not show.
            """;

    public record ReleaseNotes(String version, List<String> highlights, String rollbackPlan, List<String> risks) {
        public ReleaseNotes {
            highlights = Outputs.copy(highlights);
            risks = Outputs.copy(risks);
        }
    }

    public record Check(String check, boolean ok, String detail) {
    }

    private final AgentModel model;
    private final BuildRunner builds;

    public ReleaseReadinessAgent(AgentModel model, BuildRunner builds) {
        this.model = model;
        this.builds = builds;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        BuildResult build = builds.run(ctx.services().writer().workspace().root(), "verify");
        Map<String, Integer> changed = ctx.services().writer().changeLog().changedLines();
        List<PolicyFinding> size = ctx.services().policy().checkChangeset(changed);

        List<Check> checklist = new ArrayList<>();
        checklist.add(new Check("mvn verify succeeds", build.success(), build.success() ? "green" : build.outputTail()));
        checklist.add(new Check("tests pass", build.tests() > 0 && build.failures() + build.errors() == 0,
                build.tests() + " run, " + build.failures() + " failed, " + build.errors() + " errors"));
        checklist.add(new Check("line coverage >= " + MIN_LINE_COVERAGE,
                build.lineCoverage() != null && build.lineCoverage() >= MIN_LINE_COVERAGE,
                build.lineCoverage() == null ? "no coverage report" : String.valueOf(build.lineCoverage())));
        Object blocking = ctx.output("security_review").get("blocking");
        checklist.add(new Check("no blocking policy finding", blocking instanceof List<?> l && l.isEmpty(),
                String.valueOf(blocking)));
        checklist.add(new Check("documentation updated", ctx.hasOutput("docs"), String.valueOf(ctx.output("docs"))));
        checklist.add(new Check("change within policy limits", size.isEmpty(),
                changed.size() + " files, " + total(changed) + " lines"));
        boolean ready = checklist.stream().allMatch(c -> c.ok());

        String request = "Requirement:\n" + ctx.requirement() + "\n\nChecklist:\n" + checklist
                + "\n\nChanged files (lines):\n" + changed;
        ReleaseNotes notes = model.ask("release", ctx, INSTRUCTIONS, request, ReleaseNotes.class);

        writeReport(ctx, ready, checklist, changed, notes);
        List<String> basedOn = new ArrayList<>(ctx.decisionsFor("tests"));
        basedOn.addAll(ctx.decisionsFor("docs"));
        ctx.decide("release_readiness", ready ? "Release candidate " + notes.version() + " is ready" : "Not ready",
                "checklist computed from build, policy and change log", basedOn);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ready", ready);
        out.put("checklist", checklist.stream().map(c -> Outputs.of(c)).toList());
        out.put("changedFiles", changed);
        // binds release_approval to the code: the same line counts must not carry an approval to new content
        out.put("workspaceHash", WorkspaceHash.of(ctx.services().writer().workspace()));
        out.put("lineCoverage", build.lineCoverage());
        out.put("notes", Outputs.of(notes));
        return out;
    }

    private static void writeReport(WorkflowContext ctx, boolean ready, List<Check> checklist,
                                    Map<String, Integer> changed, ReleaseNotes notes) {
        StringBuilder md = new StringBuilder("# Release readiness " + notes.version() + "\n\nReady: " + ready + "\n\n");
        md.append("## Checklist\n");
        for (Check c : checklist) {
            md.append("- [").append(c.ok() ? "x" : " ").append("] ").append(c.check()).append(": ").append(c.detail()).append('\n');
        }
        md.append("\n## Changes (").append(changed.size()).append(" files, ").append(total(changed)).append(" lines)\n");
        for (Map.Entry<String, Integer> e : changed.entrySet()) {
            md.append("- ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        md.append("\n## Highlights\n");
        for (String h : notes.highlights()) {
            md.append("- ").append(h).append('\n');
        }
        md.append("\n## Rollback plan\n").append(notes.rollbackPlan()).append("\n\n## Open risks\n");
        for (String r : notes.risks()) {
            md.append("- ").append(r).append('\n');
        }
        ctx.writeArtifact("release_report.md", md.toString());
        ctx.writeArtifact("changes.diff", String.join("", ctx.services().writer().changeLog().diffs().values()));
    }

    private static int total(Map<String, Integer> changed) {
        int total = 0;
        for (Integer n : changed.values()) {
            total += n;
        }
        return total;
    }

    public static GateResult checklistGreen(WorkflowContext ctx) {
        if (Boolean.TRUE.equals(ctx.output("release_readiness").get("ready"))) {
            return GateResult.pass("release checklist green");
        }
        return GateResult.fail("release checklist failed: " + ctx.output("release_readiness").get("checklist"));
    }
}
