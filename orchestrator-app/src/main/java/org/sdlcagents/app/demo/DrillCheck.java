package org.sdlcagents.app.demo;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.sdlcagents.agents.fault.Fault;
import org.sdlcagents.agents.support.WorkspaceHash;
import org.sdlcagents.app.workflow.RunView;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.workspace.Workspace;
import org.springframework.stereotype.Component;

/** Checks from the audit log and the disk that the orchestrator reacted to a drill as intended. */
@Component
public class DrillCheck {

    private final AuditStore audits;
    private final PrintStream out = System.out;

    public DrillCheck(AuditStore audits) {
        this.audits = audits;
    }

    public boolean passed(Fault fault, RunView view) {
        Map<String, Boolean> checks = checks(fault, view);
        out.println("Drill " + fault.id() + ":");
        boolean passed = true;
        for (Map.Entry<String, Boolean> check : checks.entrySet()) {
            out.println("  [" + (check.getValue() ? "ok" : "FAILED") + "] " + check.getKey());
            passed = passed && check.getValue();
        }
        out.println(passed ? "Drill outcome: as intended" : "Drill outcome: NOT as intended");
        out.println();
        return passed;
    }

    Map<String, Boolean> checks(Fault fault, RunView view) {
        List<AuditEvent> events = audits.events(view.runId());
        Map<String, Boolean> checks = new LinkedHashMap<>();
        if (fault == Fault.LLM_OUTAGE) {
            checks.put("run completed on the fallback", view.status() == RunStatus.COMPLETED);
            checks.put("failed attempts were retried and audited", count(events, "llm_attempt_failed", null) >= 3);
            checks.put("circuit breaker opened", count(events, "llm_circuit_opened", null) >= 1);
            checks.put("every fallback is audited", count(events, "llm_fallback", null) >= 1);
            checks.put("release report is flagged", text(view.runDir().resolve("artifacts").resolve("release_report.md"))
                    .contains("MOCK FALLBACK USED"));
        } else if (fault == Fault.BAD_PATCH) {
            checks.put("run failed", view.status() == RunStatus.FAILED);
            checks.put("tests failed 3 times", count(events, "stage_attempt_failed", "tests") == 3);
            checks.put("feedback loop exhausted", count(events, "feedback_exhausted", null) == 1);
            checks.put("rolled back", count(events, "rollback", null) == 1);
            checks.put("workspace equals the seeded baseline", atBaseline(events, view));
            checks.put("safe stop", count(events, "safe_stop", null) >= 1);
        } else if (fault == Fault.SECRET_LEAK) {
            checks.put("run failed", view.status() == RunStatus.FAILED);
            checks.put("blocked by policy", count(events, "policy_block", "implement") == 1);
            checks.put("no edit was applied", count(events, "edits_applied", null) == 0);
            checks.put("workspace equals the seeded baseline", atBaseline(events, view));
            checks.put("the value is in no file of the run", !onDisk(view.runDir(), Fault.FAKE_SECRET));
            checks.put("the value is not in the audit log", events.stream()
                    .noneMatch(e -> e.dataJson().contains(Fault.FAKE_SECRET)));
        } else {
            checks.put("run completed", view.status() == RunStatus.COMPLETED);
            checks.put("test stage was retried", count(events, "stage_retry", "tests") == 1);
            checks.put("no loop back to the coding agent", count(events, "feedback_loop", null) == 0);
            checks.put("no rollback", count(events, "rollback", null) == 0);
        }
        return checks;
    }

    private static long count(List<AuditEvent> events, String type, String stage) {
        return events.stream()
                .filter(e -> e.type().equals(type) && (stage == null || stage.equals(e.stage())))
                .count();
    }

    private static boolean atBaseline(List<AuditEvent> events, RunView view) {
        for (AuditEvent event : events) {
            if (event.type().equals("workspace_seeded")) {
                Map<?, ?> data = CanonicalJson.mapper().readValue(event.dataJson(), Map.class);
                return WorkspaceHash.of(new Workspace(view.runDir().resolve("workspace")))
                        .equals(data.get("workspace_hash"));
            }
        }
        return false;
    }

    private static boolean onDisk(Path dir, String value) {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(p -> Files.isRegularFile(p)).anyMatch(p -> text(p).contains(value));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** File content, read byte for byte so that binary build output cannot fail the scan. */
    private static String text(Path file) {
        if (!Files.isRegularFile(file)) {
            return "";
        }
        try {
            return Files.readString(file, StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
