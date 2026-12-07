package org.sdlcagents.app.demo;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.sdlcagents.agents.fault.Fault;
import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.workflow.Replans;
import org.sdlcagents.app.workflow.RunView;
import org.sdlcagents.app.workflow.WorkflowService;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.audit.AuditStore;
import org.sdlcagents.core.engine.RunStatus;
import org.sdlcagents.core.json.CanonicalJson;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;

/** Runs one scenario or fault drill from the command line. Does nothing without {@code demo}. */
@Component
public class DemoRunner implements ApplicationRunner, ExitCodeGenerator {

    private final WorkflowService service;
    private final DemoReport report;
    private final DrillCheck drills;
    private final AuditStore audits;
    private final SdlcProperties properties;
    private final PrintStream out = System.out;
    private int exitCode;

    public DemoRunner(WorkflowService service, DemoReport report, DrillCheck drills, AuditStore audits,
                      SdlcProperties properties) {
        this.service = service;
        this.report = report;
        this.drills = drills;
        this.audits = audits;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Optional<DemoCommand> parsed = DemoCommand.parse(args.getSourceArgs());
        if (parsed.isEmpty()) {
            return;
        }
        DemoCommand command = parsed.get();
        Path file = input(command.scenario()).resolve("requirement.txt");
        if (!Files.isRegularFile(file)) {
            out.println("unknown scenario: " + command.scenario());
            exitCode = 2;
            return;
        }
        String requirement = Files.readString(file, StandardCharsets.UTF_8);
        out.println();
        out.println("=== demo " + command.scenario() + (command.autoApprove() ? " (--auto-approve)" : "")
                + (command.fault() == null ? "" : " FAULT DRILL " + command.fault()) + " ===");
        out.println("Running. Building the generated code with Maven takes a minute or two.");
        if (command.fault() != null) {
            drill(Fault.of(command.fault()), requirement);
        } else {
            scenario(command, requirement);
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    /** A drill succeeds when the orchestrator reacted as intended, even if the run itself failed. */
    private void drill(Fault fault, String requirement) {
        RunView view = service.startDrill(fault, requirement);
        report.print(view);
        if (!drills.passed(fault, view)) {
            exitCode = 1;
        }
    }

    private void scenario(DemoCommand command, String requirement) throws IOException {
        RunView view = service.start(command.scenario(), requirement, command.autoApprove());
        boolean finishExpected = false;
        if (command.approveClarify()) {
            view = approveClarify(view);
            finishExpected = true;
        }
        if (command.replan() && view.status() == RunStatus.COMPLETED) {
            view = replan(view);
        }
        report.print(view);
        boolean paused = view.status() == RunStatus.AWAITING_APPROVAL && !finishExpected;
        if (view.status() != RunStatus.COMPLETED && !paused) {
            exitCode = 1;
        }
    }

    private RunView approveClarify(RunView view) {
        if (!view.pendingApprovals().containsKey("clarify")) {
            return view;
        }
        out.println();
        out.println("--- step 1: stopped at 'clarify' ---");
        out.println(view.pendingApprovals().get("clarify").summary().strip());
        service.decideScripted(view.runId(), "clarify", ApprovalDecision.APPROVED, "demo-product-owner",
                "scripted by --approve-clarify: accepts the assumed defaults");
        out.println();
        out.println("--- step 2: the defaults are approved by the script (recorded as automatic); resuming ---");
        RunView resumed = service.resume(view.runId(), Map.of());
        out.println("Status: " + resumed.status());
        return resumed;
    }

    private RunView replan(RunView view) throws IOException {
        Path file = properties.homePath().resolve("scenarios").resolve("ambiguous_answers_revised.json");
        Map<?, ?> revised = CanonicalJson.mapper().readValue(Files.readString(file, StandardCharsets.UTF_8), Map.class);
        Map<String, String> answers = new TreeMap<>();
        for (Map.Entry<?, ?> answer : revised.entrySet()) {
            answers.put(String.valueOf(answer.getKey()), String.valueOf(answer.getValue()));
        }
        out.println();
        out.println("--- step 3: the product owner revises the answers; resuming ---");
        for (Map.Entry<String, String> answer : answers.entrySet()) {
            out.println("  " + answer.getKey() + ": " + answer.getValue());
        }
        RunView resumed = service.resume(view.runId(), answers);
        java.util.List<Replans.Invocation> resumes = Replans.of(audits.events(view.runId()));
        Replans.Invocation last = resumes.get(resumes.size() - 1);
        out.println();
        out.println("Re-plan: reused  " + last.reused());
        out.println("         re-run  " + last.rerun());
        out.println("         skipped " + last.skipped());
        return resumed;
    }

    private Path input(String scenario) {
        return properties.homePath().resolve("scenarios").resolve(scenario);
    }
}
