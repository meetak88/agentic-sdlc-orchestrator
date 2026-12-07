package org.sdlcagents.agents.planning;

import java.util.LinkedHashMap;
import java.util.Map;

import org.sdlcagents.agents.support.Answers;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;
import org.sdlcagents.core.json.CanonicalJson;
import org.springframework.ai.chat.client.ChatClient;

/** Task Planner: turns the design into an ordered task plan and declares what needs approval. */
public final class PlannerAgent implements StageAgent {

    private static final String INSTRUCTIONS = """
            You are the task planner of a software delivery pipeline.
            Break the design into small tasks with ids, titles, dependencies and the workspace-relative files each one touches.
            The plan is approved by a human before any code is written, and the approval only unlocks what you declare:
            - protectedPaths: every file in your tasks that is a pom.xml, an application.yml, a db/migration script or a SecurityConfig.java.
            - newDependencies: every dependency you add to a pom.xml, including test dependencies, as groupId:artifactId.
            Anything you leave out is blocked when the code is written. Do not declare files no task touches.
            """;

    private final ChatClient chat;

    public PlannerAgent(ChatClient chat) {
        this.chat = chat;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        String system = "[agent:planner] [scenario:" + ctx.scenario() + "]\n" + INSTRUCTIONS + Answers.block(ctx);
        String request = "Requirement:\n" + ctx.requirement()
                + "\n\nDesign:\n" + CanonicalJson.write(ctx.output("design"))
                + "\n\nFeedback on earlier attempts:\n" + String.join("\n", ctx.feedbackFor("plan"));
        Plan plan;
        try {
            plan = chat.prompt()
                    .system(s -> s.text("{system}").param("system", system))
                    .user(u -> u.text("{request}").param("request", request))
                    .call()
                    .entity(Plan.class);
        } catch (RuntimeException e) {
            throw new TransientStageException("planner model call failed: " + e.getMessage(), e);
        }
        if (plan == null) {
            throw new TransientStageException("planner model returned no plan");
        }
        ctx.decide("plan", plan.tasks().size() + " tasks; protected paths " + plan.protectedPaths()
                + "; new dependencies " + plan.newDependencies(), plan.summary(), ctx.decisionsFor("design"));
        ctx.writeArtifact("plan.json", plan);
        // binds design_approval to the design: a changed design is asked again even if the tasks are the same
        Map<String, Object> output = new LinkedHashMap<>(plan.toOutput());
        output.put("designHash", CanonicalJson.fingerprint(ctx.output("design")));
        return output;
    }

}
