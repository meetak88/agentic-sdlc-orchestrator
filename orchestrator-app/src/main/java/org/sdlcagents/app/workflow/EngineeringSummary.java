package org.sdlcagents.app.workflow;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.sdlcagents.app.persistence.RunEntity;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditVerification;
import org.sdlcagents.core.audit.AuditVerifier;
import org.sdlcagents.core.context.DecisionRecord;
import org.sdlcagents.core.engine.StageRecord;
import org.sdlcagents.core.engine.WorkflowSnapshot;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.metrics.MetricsSummary;
import org.sdlcagents.core.workspace.ChangeEntry;

/** The readable outcome of a run, built only from persisted facts. */
final class EngineeringSummary {

    private final RunEntity run;
    private final String profile;
    private final MetricsReport metrics;
    private final WorkflowSnapshot snapshot;
    private final List<AuditEvent> events;
    private final List<ChangeEntry> changes;
    private final StringBuilder md = new StringBuilder();

    EngineeringSummary(RunEntity run, String profile, MetricsReport metrics, WorkflowSnapshot snapshot,
                       List<AuditEvent> events, List<ChangeEntry> changes) {
        this.run = run;
        this.profile = profile;
        this.metrics = metrics;
        this.snapshot = snapshot;
        this.events = events;
        this.changes = changes;
    }

    String markdown() {
        header();
        stages();
        replans();
        approvals();
        requirements();
        decisions();
        changes();
        evidence();
        metrics();
        return md.toString();
    }

    private void header() {
        AuditVerification audit = AuditVerifier.verify(events);
        md.append("# Engineering summary: ").append(run.scenario()).append("\n\n");
        md.append("- Run: `").append(run.runId()).append("`\n");
        md.append("- Status: **").append(snapshot.status()).append("**");
        if (snapshot.stopReason() != null) {
            md.append(" (").append(snapshot.stopReason()).append(")");
        }
        md.append("\n- Model profile: ").append(profile);
        md.append("\n- Standing approvals (--auto-approve): ").append(run.autoApprove() ? "yes" : "no");
        if (run.fault() != null) {
            md.append("\n- **Fault drill: ").append(run.fault()).append("** (the failure was injected on purpose)");
        }
        md.append("\n- Audit chain: ").append(audit.valid() ? "valid" : "BROKEN").append(", ")
                .append(audit.events()).append(" events\n");
        String warning = fallbackWarning(events);
        if (!warning.isEmpty()) {
            md.append("\n").append(warning);
        }
        md.append("\n## Requirement\n\n").append(run.requirement().strip()).append("\n");
    }

    /** A Markdown block naming the stages answered by the mock fallback, or empty when none were. */
    static String fallbackWarning(List<AuditEvent> events) {
        Set<String> stages = new LinkedHashSet<>();
        for (AuditEvent e : events) {
            if (e.type().equals("llm_fallback")) {
                stages.add(e.stage());
            }
        }
        if (stages.isEmpty()) {
            return "";
        }
        return "> **WARNING: MOCK FALLBACK USED** by " + String.join(", ", stages)
                + ". That output is canned, not the work of the real model.\n";
    }

    private void replans() {
        List<Replans.Invocation> resumes = Replans.of(events);
        if (resumes.isEmpty()) {
            return;
        }
        md.append("\n## Resumes and re-planning\n\n| Invocation | Reused | Run | Skipped |\n|---|---|---|---|\n");
        for (Replans.Invocation i : resumes) {
            md.append("| ").append(i.invocation()).append(" | ").append(String.join(", ", i.reused()))
                    .append(" | ").append(String.join(", ", i.rerun())).append(" | ")
                    .append(String.join(", ", i.skipped())).append(" |\n");
        }
    }

    private void stages() {
        md.append("\n## Stages\n\n| Stage | Depends on | Status | Attempts | Seconds |\n|---|---|---|---|---|\n");
        for (String name : dependencyOrder()) {
            StageRecord r = snapshot.stages().get(name);
            md.append("| ").append(name).append(" | ").append(String.join(", ", snapshot.graph().get(name)))
                    .append(" | ").append(r == null ? "PENDING" : r.status())
                    .append(" | ").append(r == null ? 0 : r.attempts())
                    .append(" | ").append(r == null ? 0.0 : r.seconds()).append(" |\n");
        }
    }

    /** The saved graph is a sorted map, so the execution order is rebuilt from the dependencies. */
    private List<String> dependencyOrder() {
        List<String> order = new ArrayList<>();
        boolean added = true;
        while (added) {
            added = false;
            for (Map.Entry<String, List<String>> stage : snapshot.graph().entrySet()) {
                if (!order.contains(stage.getKey()) && order.containsAll(stage.getValue())) {
                    order.add(stage.getKey());
                    added = true;
                }
            }
        }
        return order;
    }

    private void approvals() {
        Set<String> rows = new LinkedHashSet<>();
        for (AuditEvent e : events) {
            if (!e.type().equals("approval")) {
                continue;
            }
            Map<?, ?> data = CanonicalJson.mapper().readValue(e.dataJson(), Map.class);
            String how = "PENDING".equals(data.get("decision")) ? "waiting"
                    : Boolean.TRUE.equals(data.get("auto_approved")) ? "AUTO (no human)" : "human";
            String who = "waiting".equals(how) ? "-" : e.actor();
            rows.add("| " + data.get("checkpoint") + " | " + data.get("decision") + " | " + who + " | " + how + " |\n");
        }
        md.append("\n## Approvals\n\n");
        if (rows.isEmpty()) {
            md.append("No checkpoint was reached.\n");
            return;
        }
        md.append("| Checkpoint | Decision | Approver | How |\n|---|---|---|---|\n");
        for (String row : rows) {
            md.append(row);
        }
    }

    private void requirements() {
        Map<String, Object> spec = snapshot.outputs().get("requirements");
        if (spec == null) {
            return;
        }
        md.append("\n## Assumptions and open questions\n\n");
        if (spec.get("assumptions") instanceof List<?> assumptions) {
            for (Object o : assumptions) {
                Map<?, ?> a = (Map<?, ?>) o;
                md.append("- ").append(a.get("id")).append(" [").append(a.get("impact")).append(", ")
                        .append(a.get("status")).append("] ").append(a.get("question")).append(" Default: ")
                        .append(a.get("defaultValue")).append('\n');
            }
        }
        if (spec.get("openQuestions") instanceof List<?> questions) {
            for (Object q : questions) {
                md.append("- Open: ").append(q).append('\n');
            }
        }
    }

    private void decisions() {
        md.append("\n## Decision lineage\n\n| Id | Stage | Decision | Reason | Based on | By |\n|---|---|---|---|---|---|\n");
        for (DecisionRecord d : snapshot.decisions()) {
            md.append("| ").append(d.id()).append(" | ").append(d.stage()).append(" | ").append(cell(d.decision()))
                    .append(" | ").append(cell(d.reason())).append(" | ").append(String.join(", ", d.basedOn()))
                    .append(" | ").append(d.actor()).append(" |\n");
        }
    }

    private void changes() {
        Map<String, Integer> lines = new TreeMap<>();
        for (ChangeEntry c : changes) {
            int before = 0;
            if (lines.containsKey(c.path())) {
                before = lines.get(c.path());
            }
            lines.put(c.path(), before + c.changedLines());
        }
        md.append("\n## Changed files (").append(lines.size()).append(")\n\n");
        for (Map.Entry<String, Integer> e : lines.entrySet()) {
            md.append("- `").append(e.getKey()).append("`: ").append(e.getValue()).append(" lines\n");
        }
    }

    private void evidence() {
        Map<String, Object> tests = snapshot.outputs().get("tests");
        Map<String, Object> release = snapshot.outputs().get("release_readiness");
        md.append("\n## Test and release evidence\n\n");
        md.append(tests == null ? "- Tests: not run\n"
                : "- Tests: " + tests.get("tests") + " run, " + tests.get("failures") + " failures, "
                        + tests.get("errors") + " errors\n");
        if (release == null) {
            md.append("- Release readiness: not reached\n");
            return;
        }
        md.append("- Line coverage: ").append(release.get("lineCoverage")).append('\n');
        if (release.get("checklist") instanceof List<?> checklist) {
            for (Object o : checklist) {
                Map<?, ?> c = (Map<?, ?>) o;
                md.append("- [").append(Boolean.TRUE.equals(c.get("ok")) ? "x" : " ").append("] ")
                        .append(c.get("check")).append('\n');
            }
        }
    }

    private void metrics() {
        md.append("\n## Metrics per invocation\n\n")
                .append("| # | End to end (s) | Success rate | Retries | Fallbacks | Rollbacks | MTTR (s) | Reused |\n")
                .append("|---|---|---|---|---|---|---|---|\n");
        int n = 1;
        for (MetricsSummary m : metrics.invocations()) {
            md.append("| ").append(n).append(" | ").append(m.endToEndSeconds()).append(" | ")
                    .append(m.stageSuccessRate() == null ? "-" : m.stageSuccessRate()).append(" | ")
                    .append(m.retries()).append(" | ").append(m.fallbacks()).append(" | ").append(m.rollbacks())
                    .append(" | ").append(m.mttrSeconds() == null ? "-" : m.mttrSeconds()).append(" | ")
                    .append(m.reusedStages()).append(" |\n");
            n++;
        }
    }

    private static String cell(String text) {
        return text == null ? "" : text.replace("|", "\\|").replace("\n", " ");
    }
}
