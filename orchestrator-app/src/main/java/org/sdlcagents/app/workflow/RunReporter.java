package org.sdlcagents.app.workflow;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.persistence.RunEntity;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.metrics.MetricsSummary;
import org.sdlcagents.core.workspace.ChangeStore;
import org.sdlcagents.core.engine.WorkflowStateStore;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * After each invocation: keeps the metrics report of the run and saves audit log, metrics and
 * engineering summary under {@code scenarios/<name>/}. A later run of a scenario replaces them.
 */
@Component
public class RunReporter {

    private static final List<String> EVIDENCE = List.of("clarifications.md", "release_report.md",
            "approval_request_release_approval.md");

    private final SdlcProperties properties;
    private final AuditStore audits;
    private final WorkflowStateStore states;
    private final ChangeStore changes;
    private final Environment environment;

    public RunReporter(SdlcProperties properties, AuditStore audits, WorkflowStateStore states, ChangeStore changes,
                       Environment environment) {
        this.properties = properties;
        this.audits = audits;
        this.states = states;
        this.changes = changes;
        this.environment = environment;
    }

    public synchronized void report(RunEntity run, RunStatus status, MetricsSummary latest) {
        Path runDir = Path.of(run.runDir());
        List<MetricsSummary> invocations = new ArrayList<>();
        Optional<MetricsReport> earlier = metrics(runDir);
        if (earlier.isPresent()) {
            invocations.addAll(earlier.get().invocations());
        }
        invocations.add(latest);
        MetricsReport report = new MetricsReport(run.runId(), run.scenario(), status, invocations);
        String json = CanonicalJson.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(report);
        write(runDir.resolve("artifacts").resolve("metrics.json"), json);

        List<AuditEvent> events = audits.events(run.runId());
        StringBuilder log = new StringBuilder();
        for (AuditEvent event : events) {
            log.append(CanonicalJson.write(event)).append('\n');
        }
        String profile = run.fault() == null && environment.acceptsProfiles(Profiles.of("real")) ? "real" : "mock";
        String summary = new EngineeringSummary(run, profile, report,
                states.load(run.runId()).orElseThrow(), events, changes.entries(run.runId())).markdown();

        Path folder = folder(run);
        write(folder.resolve("audit.jsonl"), log.toString());
        write(folder.resolve("metrics.json"), json);
        write(folder.resolve("summary.md"), summary);
        write(runDir.resolve("artifacts").resolve("summary.md"), summary);
        flagFallbacks(runDir.resolve("artifacts").resolve("release_report.md"), events);
        for (String name : EVIDENCE) {
            copy(runDir.resolve("artifacts").resolve(name), folder.resolve(name));
        }
    }

    /** Where the outputs of a run are saved: by scenario, or by fault drill. */
    public Path folder(RunEntity run) {
        if (run.fault() != null) {
            return properties.scenariosPath().resolve("faults").resolve(run.fault());
        }
        return properties.scenariosPath().resolve(run.scenario());
    }

    /** The release report must not read like the real model's work when some of it is canned. */
    private static void flagFallbacks(Path report, List<AuditEvent> events) {
        String warning = EngineeringSummary.fallbackWarning(events);
        if (warning.isEmpty() || !Files.isRegularFile(report)) {
            return;
        }
        try {
            String text = Files.readString(report, StandardCharsets.UTF_8);
            if (!text.startsWith(warning)) {
                write(report, warning + "\n" + text);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Copies an artifact next to the saved outputs, removing a stale copy of an earlier run. */
    private static void copy(Path artifact, Path target) {
        try {
            if (Files.isRegularFile(artifact)) {
                Files.copy(artifact, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.deleteIfExists(target);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<MetricsReport> metrics(Path runDir) {
        Path file = runDir.resolve("artifacts").resolve("metrics.json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(CanonicalJson.mapper().readValue(Files.readString(file, StandardCharsets.UTF_8),
                    MetricsReport.class));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
