package org.sdlcagents.agents.review;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.policy.PolicyFinding;
import org.sdlcagents.core.policy.Severity;
import org.sdlcagents.core.workspace.Workspace;

/** Defence in depth: re-scans the whole workspace with the policy rules after the edits. */
public final class SecurityReview implements StageAgent {

    private static final List<String> SUFFIXES = List.of(".java", ".yml", ".yaml", ".xml", ".sql", ".properties", ".md");

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        PolicyEngine policy = ctx.services().policy();
        Workspace workspace = ctx.services().writer().workspace();
        List<PolicyFinding> findings = new ArrayList<>();
        int scanned = 0;
        for (String file : workspace.listFiles()) {
            if (SUFFIXES.stream().anyMatch(s -> file.endsWith(s))) {
                findings.addAll(policy.scanText(file, workspace.read(file)));
                scanned++;
            }
        }
        ctx.writeArtifact("security_review.json", findings);
        List<String> blocking = new ArrayList<>();
        int warnings = 0;
        for (PolicyFinding f : findings) {
            if (f.severity() == Severity.BLOCK) {
                blocking.add(f.rule() + " " + f.path() + ":" + f.line() + " " + f.message());
            } else if (f.severity() == Severity.WARN) {
                warnings++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("filesScanned", scanned);
        out.put("blocking", blocking);
        out.put("warnings", warnings);
        out.put("policyVersion", policy.version());
        return out;
    }

    public static GateResult noBlockingFindings(WorkflowContext ctx) {
        Object blocking = ctx.output("security_review").get("blocking");
        if (blocking instanceof List<?> list && list.isEmpty()) {
            return GateResult.pass("no blocking finding");
        }
        return GateResult.fail("blocking findings: " + blocking);
    }
}
