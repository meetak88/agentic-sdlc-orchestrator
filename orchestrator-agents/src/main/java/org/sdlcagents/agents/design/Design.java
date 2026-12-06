package org.sdlcagents.agents.design;

import java.util.List;

import org.sdlcagents.agents.support.Outputs;

public record Design(String overview, List<Component> components, List<String> apiChanges, List<String> dataChanges,
                     List<Choice> decisions, List<String> risks) {

    public Design {
        components = Outputs.copy(components);
        apiChanges = Outputs.copy(apiChanges);
        dataChanges = Outputs.copy(dataChanges);
        decisions = Outputs.copy(decisions);
        risks = Outputs.copy(risks);
    }

    /** {@code covers} lists the functional requirement ids this component implements. */
    public record Component(String name, String responsibility, List<String> covers) {
        public Component {
            covers = Outputs.copy(covers);
        }
    }

    public record Choice(String decision, String reason, List<String> alternatives) {
        public Choice {
            alternatives = Outputs.copy(alternatives);
        }
    }
}
