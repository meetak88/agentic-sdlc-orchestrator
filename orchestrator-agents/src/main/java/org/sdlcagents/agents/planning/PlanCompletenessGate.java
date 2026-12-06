package org.sdlcagents.agents.planning;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GateCheck;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.GraphException;
import org.sdlcagents.core.graph.PlanTask;
import org.sdlcagents.core.graph.TaskDag;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.policy.PolicyFinding;
import org.sdlcagents.core.policy.Severity;

/**
 * Exit gate of the plan stage: rejects a plan before a human sees it if its approval request would
 * be incomplete (a protected file not declared) or too broad (a declared path no task touches).
 * Dependencies cannot be derived from file names; an undeclared one is blocked at write time.
 */
public final class PlanCompletenessGate implements GateCheck {

    private static final Pattern COORDINATES = Pattern.compile("[A-Za-z0-9_.\\-]+:[A-Za-z0-9_.\\-]+");

    private final PolicyEngine policy;

    public PlanCompletenessGate(PolicyEngine policy) {
        this.policy = policy;
    }

    @Override
    public GateResult check(WorkflowContext ctx) {
        Plan plan = Plan.from(ctx.output("plan"));
        if (plan.tasks().isEmpty()) {
            return GateResult.fail("the plan has no tasks");
        }
        try {
            TaskDag.schedule(plan.tasks());
        } catch (GraphException e) {
            return GateResult.fail(e.getMessage());
        }
        List<String> problems = new ArrayList<>();
        Set<String> touched = new TreeSet<>();
        for (PlanTask task : plan.tasks()) {
            touched.addAll(task.files());
        }
        boolean touchesPom = false;
        for (String file : touched) {
            if (file.equals("pom.xml") || file.endsWith("/pom.xml")) {
                touchesPom = true;
            }
            for (PolicyFinding f : policy.checkPath(file)) {
                if (f.severity() == Severity.BLOCK) {
                    problems.add("agents may not write " + file + " (" + f.rule() + ")");
                } else if (f.severity() == Severity.APPROVAL && !plan.protectedPaths().contains(file)) {
                    problems.add("protected path not declared: " + file);
                }
            }
        }
        for (String path : plan.protectedPaths()) {
            if (!touched.contains(path)) {
                problems.add("declared protected path is not touched by any task: " + path);
            }
        }
        for (String dependency : plan.newDependencies()) {
            if (!COORDINATES.matcher(dependency).matches()) {
                problems.add("dependency is not groupId:artifactId: " + dependency);
            }
        }
        if (!plan.newDependencies().isEmpty() && !touchesPom) {
            problems.add("new dependencies declared but no task touches a pom.xml");
        }
        if (!problems.isEmpty()) {
            return GateResult.fail(String.join("; ", problems));
        }
        return GateResult.pass(plan.tasks().size() + " tasks, approval request complete");
    }
}
