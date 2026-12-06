package org.sdlcagents.agents.requirements;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.sdlcagents.agents.support.AgentModel;
import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;

/** Turns the request into requirements, assumptions and open questions, and flags ambiguity. */
public final class RequirementsAgent implements StageAgent {

    private static final String INSTRUCTIONS = """
            You are the requirements analyst of a software delivery pipeline.
            Normalise the request into functional (FR-n) and non-functional (NFR-n) requirements with acceptance
            criteria that cover every FR. Never guess silently: record each guess as an assumption with a safe
            default and an impact of high, medium or low. Impact is high when a wrong guess would change the API,
            the data model or security behaviour. List the questions a product owner should answer.
            """;

    private final AgentModel model;

    public RequirementsAgent(AgentModel model) {
        this.model = model;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        List<String> lint = AmbiguityLint.findings(ctx.requirement());
        String request = "Requirement:\n" + ctx.requirement()
                + "\n\nVague terms found:\n" + String.join("\n", lint)
                + "\n\nAnswers already given by the product owner (by assumption key):\n" + ctx.answers();
        RequirementsSpec raw = model.ask("requirements", ctx, INSTRUCTIONS, request, RequirementsSpec.class);

        Map<String, String> answers = ctx.answers();
        List<RequirementsSpec.Assumption> assumptions = new ArrayList<>();
        boolean needsClarification = false;
        for (RequirementsSpec.Assumption a : raw.assumptions()) {
            boolean answered = a.key() != null && answers.containsKey(a.key());
            assumptions.add(new RequirementsSpec.Assumption(a.id(), a.key(), a.question(), a.defaultValue(), a.impact(),
                    answered ? "answered" : "assumed", answered ? answers.get(a.key()) : null));
            if (!answered && "high".equalsIgnoreCase(a.impact())) {
                needsClarification = true;
            }
        }
        RequirementsSpec spec = new RequirementsSpec(raw.title(), raw.summary(), raw.functional(), raw.nonFunctional(),
                raw.acceptance(), assumptions, raw.openQuestions(), raw.outOfScope(), lint, needsClarification);

        String first = ctx.decide("requirements", "Normalised into " + spec.functional().size() + " functional and "
                + spec.nonFunctional().size() + " non-functional requirements",
                lint.size() + " ambiguity findings, " + assumptions.size() + " assumptions", List.of());
        for (RequirementsSpec.Assumption a : assumptions) {
            ctx.decide("requirements", a.id() + ": " + a.question(),
                    a.status() + ": " + (a.answer() == null ? a.defaultValue() : a.answer()), List.of(first), List.of(),
                    a.answer() == null ? "agent" : "human");
        }
        ctx.writeArtifact("requirements.json", spec);
        return Outputs.of(spec);
    }
}
