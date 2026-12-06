package org.sdlcagents.agents.requirements;

import java.util.List;

import org.sdlcagents.agents.support.Outputs;

/** Normalised requirement. {@code needsClarification} is set by the agent, not by the model. */
public record RequirementsSpec(String title, String summary, List<Item> functional, List<Item> nonFunctional,
                               List<Acceptance> acceptance, List<Assumption> assumptions, List<String> openQuestions,
                               List<String> outOfScope, List<String> ambiguousTerms, Boolean needsClarification) {

    public RequirementsSpec {
        functional = Outputs.copy(functional);
        nonFunctional = Outputs.copy(nonFunctional);
        acceptance = Outputs.copy(acceptance);
        assumptions = Outputs.copy(assumptions);
        openQuestions = Outputs.copy(openQuestions);
        outOfScope = Outputs.copy(outOfScope);
        ambiguousTerms = Outputs.copy(ambiguousTerms);
    }

    public record Item(String id, String text) {
    }

    public record Acceptance(String id, List<String> covers, String text) {
        public Acceptance {
            covers = Outputs.copy(covers);
        }
    }

    /** {@code impact} is high, medium or low; {@code status} is assumed or answered. */
    public record Assumption(String id, String key, String question, String defaultValue, String impact,
                             String status, String answer) {
    }
}
