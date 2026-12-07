package org.sdlcagents.app.demo;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.workflow.MetricsReport;
import org.sdlcagents.app.workflow.RunReporter;
import org.sdlcagents.app.workflow.RunView;
import org.sdlcagents.app.workflow.WorkflowService;
import org.sdlcagents.core.approval.PendingApproval;
import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.audit.AuditVerification;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.engine.StageStatus;
import org.sdlcagents.core.json.CanonicalJson;
import org.sdlcagents.core.metrics.MetricsSummary;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;

/** Runs one scenario from the command line and prints the outcome. Does nothing without {@code demo}. */
@Component
public class DemoRunner implements ApplicationRunner, ExitCodeGenerator {

    private final WorkflowService service;
    private final RunReporter reporter;
    private final AuditStore audits;
    private final SdlcProperties properties;
    private final PrintStream out = System.out;
    private int exitCode;

    public DemoRunner(WorkflowService service, RunReporter reporter, AuditStore audits, SdlcProperties properties) {
        this.service = service;
        this.reporter = reporter;
        this.audits = audits;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Optional<DemoCommand> command = DemoCommand.parse(args.getSourceArgs());
        if (command.isEmpty()) {
            return;
        }
        String scenario = command.get().scenario();
        Path file = properties.homePath().resolve("scenarios").resolve(scenario).resolve("requirement.txt");
        if (!Files.isRegularFile(file)) {
            out.println("unknown scenario: " + scenario);
            exitCode = 2;
            return;
        }
        out.println();
        out.println("=== demo " + scenario + (command.get().autoApprove() ? " (--auto-approve)" : "") + " ===");
        out.println("Running. Greenfield and brownfield build the generated code with Maven, which takes a minute or two.");
        RunView view = service.start(scenario, Files.readString(file, StandardCharsets.UTF_8),
                command.get().autoApprove());
        print(scenario, view);
        if (view.status() != RunStatus.COMPLETED && view.status() != RunStatus.AWAITING_APPROVAL) {
            exitCode = 1;
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    private void print(String scenario, RunView view) {
        out.println();
        out.println("Run:    " + view.runId());
        out.println("Status: " + view.status() + (view.stopReason() == null ? "" : " (" + view.stopReason() + ")"));
        out.println();
        out.println("Stages:");
        for (Map.Entry<String, StageStatus> stage : view.stages().entrySet()) {
            out.printf("  %-20s %s%n", stage.getKey(), stage.getValue());
        }
        out.println();
        out.println("Approvals:");
        for (AuditEvent event : audits.events(view.runId())) {
            if (event.type().equals("approval")) {
                Map<?, ?> data = CanonicalJson.mapper().readValue(event.dataJson(), Map.class);
                boolean auto = Boolean.TRUE.equals(data.get("auto_approved"));
                out.printf("  %-18s %-9s %s%n", data.get("checkpoint"), data.get("decision"),
                        "PENDING".equals(data.get("decision")) ? "waiting for a human"
                                : (auto ? "AUTO-APPROVED, standing approval of " : "by ") + event.actor());
            }
        }
        Optional<MetricsReport> report = reporter.metrics(view.runDir());
        if (report.isPresent()) {
            MetricsSummary m = report.get().invocations().get(report.get().invocations().size() - 1);
            out.println();
            out.println("Metrics: " + m.endToEndSeconds() + " s end to end, success rate " + m.stageSuccessRate()
                    + ", retries " + m.retries() + ", rollbacks " + m.rollbacks() + ", fallbacks " + m.fallbacks());
        }
        AuditVerification audit = service.verifyAudit(view.runId());
        out.println("Audit:   " + audit.events() + " events, chain " + (audit.valid() ? "valid" : "BROKEN"));
        printArtifact(view.runDir().resolve("artifacts").resolve("release_report.md"));
        for (PendingApproval pending : view.pendingApprovals().values()) {
            printPending(view.runId(), pending);
        }
        out.println();
        out.println("Workspace: " + view.runDir().resolve("workspace"));
        out.println("Saved:     " + properties.scenariosPath().resolve(scenario).toAbsolutePath().normalize()
                + " (audit.jsonl, metrics.json, summary.md)");
        out.println();
    }

    private void printArtifact(Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            out.println();
            out.println(Files.readString(file, StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            out.println("could not read " + file + ": " + e.getMessage());
        }
    }

    private void printPending(String runId, PendingApproval pending) {
        out.println();
        out.println("--- waiting at checkpoint '" + pending.checkpoint() + "' ---");
        out.println(pending.summary().strip());
        out.println();
        out.println("Start the API:   mvnw.cmd -pl orchestrator-app spring-boot:run");
        out.println("Then decide:     curl -X POST http://127.0.0.1:8080/workflows/" + runId + "/approvals/"
                + pending.checkpoint() + " -H \"Content-Type: application/json\""
                + " -d \"{\\\"decision\\\":\\\"approve\\\",\\\"approver\\\":\\\"your-name\\\"}\"");
        out.println("Check progress:  curl http://127.0.0.1:8080/workflows/" + runId);
    }
}
