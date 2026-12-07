package org.sdlcagents.agents.support;

import java.util.Map;

import org.sdlcagents.core.context.WorkflowContext;

/** The product owner's answers as a block for the system prompt, empty when there are none. */
public final class Answers {

    private Answers() {
    }

    public static String block(WorkflowContext ctx) {
        Map<String, String> answers = ctx.answers();
        if (answers.isEmpty()) {
            return "";
        }
        StringBuilder block = new StringBuilder("\nDecisions of the product owner, which override assumed defaults:\n");
        for (Map.Entry<String, String> answer : answers.entrySet()) {
            block.append("Answer ").append(answer.getKey()).append(": ").append(answer.getValue()).append('\n');
        }
        return block.toString();
    }
}
