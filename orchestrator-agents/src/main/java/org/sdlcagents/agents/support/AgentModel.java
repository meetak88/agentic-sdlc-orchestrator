package org.sdlcagents.agents.support;

import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.context.WorkflowContext;
import org.springframework.ai.chat.client.ChatClient;

/** The one way agents call the model: marked prompt in, validated record out. */
public final class AgentModel {

    private final ChatClient chat;

    public AgentModel(ChatClient chat) {
        this.chat = chat;
    }

    /** A failed or unparseable answer is transient: the engine may retry the stage. */
    public <T> T ask(String agent, WorkflowContext ctx, String instructions, String request, Class<T> type) {
        String system = "[agent:" + agent + "] [scenario:" + ctx.scenario() + "]\n" + instructions + Answers.block(ctx);
        T answer;
        try {
            answer = chat.prompt()
                    .system(s -> s.text("{system}").param("system", system))
                    .user(u -> u.text("{request}").param("request", request))
                    .call()
                    .entity(type);
        } catch (RuntimeException e) {
            throw new TransientStageException(agent + " model call failed: " + e.getMessage(), e);
        }
        if (answer == null) {
            throw new TransientStageException(agent + " model returned nothing");
        }
        return answer;
    }
}
