package org.sdlcagents.app.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.sdlcagents.app.config.SdlcProperties;
import org.sdlcagents.app.workflow.MetricsReport;
import org.sdlcagents.app.workflow.RunReporter;
import org.sdlcagents.app.workflow.RunStatusView;
import org.sdlcagents.app.workflow.UnknownRunException;
import org.sdlcagents.app.workflow.WorkflowService;
import org.sdlcagents.core.approval.ApprovalDecision;
import org.sdlcagents.core.audit.AuditVerification;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator API. Runs execute in the background; poll the status. Every POST requires a JSON content
 * type, so a web page open in a browser on this machine cannot trigger one without a CORS preflight.
 */
@RestController
@RequestMapping("/workflows")
public class WorkflowController {

    private static final Set<String> DEFAULT_REQUIREMENTS = Set.of("greenfield", "brownfield", "ambiguous");

    private final WorkflowService service;
    private final RunReporter reporter;
    private final SdlcProperties properties;

    public WorkflowController(WorkflowService service, RunReporter reporter, SdlcProperties properties) {
        this.service = service;
        this.reporter = reporter;
        this.properties = properties;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunStatusView start(@RequestBody StartRequest request) {
        String requirement = request.requirement();
        if (requirement == null && request.scenario() != null && DEFAULT_REQUIREMENTS.contains(request.scenario())) {
            requirement = defaultRequirement(request.scenario());
        }
        return service.describe(service.startInBackground(request.scenario(), requirement, request.autoApprove()));
    }

    @GetMapping("/{id}")
    public RunStatusView status(@PathVariable String id) {
        return service.describe(id);
    }

    /** Records the decision and, unless the run is halted, resumes it. */
    @PostMapping(path = "/{id}/approvals/{checkpoint}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunStatusView decide(@PathVariable String id, @PathVariable String checkpoint,
                                @RequestBody DecisionRequest request) {
        service.decide(id, checkpoint, decision(request.decision()), request.approver(), request.note());
        if (!service.isHalted(id)) {
            service.resumeInBackground(id, Map.of());
        }
        return service.describe(id);
    }

    @PostMapping(path = "/{id}/resume", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunStatusView resume(@PathVariable String id, @RequestBody ResumeRequest request) {
        service.resumeInBackground(id, request.answers() == null ? Map.of() : request.answers());
        return service.describe(id);
    }

    @PostMapping(path = "/{id}/halt", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunStatusView halt(@PathVariable String id, @RequestBody HaltRequest request) {
        String reason = request.reason() == null || request.reason().isBlank() ? "operator request" : request.reason();
        service.halt(id, reason);
        return service.describe(id);
    }

    @GetMapping("/{id}/audit/verify")
    public AuditVerification verifyAudit(@PathVariable String id) {
        return service.verifyAudit(id);
    }

    @GetMapping("/{id}/metrics")
    public MetricsReport metrics(@PathVariable String id) {
        return reporter.metrics(service.runDir(id))
                .orElseThrow(() -> new UnknownRunException("no metrics yet for run " + id));
    }

    private static ApprovalDecision decision(String text) {
        String value = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (value.equals("approve") || value.equals("approved")) {
            return ApprovalDecision.APPROVED;
        }
        if (value.equals("deny") || value.equals("denied")) {
            return ApprovalDecision.DENIED;
        }
        throw new IllegalArgumentException("decision must be approve or deny");
    }

    private String defaultRequirement(String scenario) {
        Path file = properties.homePath().resolve("scenarios").resolve(scenario).resolve("requirement.txt");
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
