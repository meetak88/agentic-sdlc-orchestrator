package org.sdlcagents.app.workflow;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
        String profile = environment.acceptsProfiles(Profiles.of("real")) ? "real" : "mock";
        String summary = new EngineeringSummary(run, profile, report,
                states.load(run.runId()).orElseThrow(), events, changes.entries(run.runId())).markdown();

        Path scenario = properties.scenariosPath().resolve(run.scenario());
        write(scenario.resolve("audit.jsonl"), log.toString());
        write(scenario.resolve("metrics.json"), json);
        write(scenario.resolve("summary.md"), summary);
        write(runDir.resolve("artifacts").resolve("summary.md"), summary);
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
