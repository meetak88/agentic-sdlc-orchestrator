package org.sdlcagents.agents.observe;

import java.util.Map;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.llm.LlmFallbacks;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.StageAgent;

/** Wraps an agent in a span tagged with workflowId, stage and agent, and audits model fallbacks. */
public final class ObservedAgent implements StageAgent {

    public static final String SPAN = "sdlc.stage";

    private final String stage;
    private final String agentName;
    private final StageAgent agent;
    private final ObservationRegistry observations;

    public ObservedAgent(String stage, String agentName, StageAgent agent, ObservationRegistry observations) {
        this.stage = stage;
        this.agentName = agentName;
        this.agent = agent;
        this.observations = observations;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) throws Exception {
        Observation span = Observation.createNotStarted(SPAN, observations)
                .contextualName("stage " + stage)
                .lowCardinalityKeyValue("stage", stage)
                .lowCardinalityKeyValue("agent", agentName)
                .highCardinalityKeyValue("workflowId", ctx.runId());
        LlmFallbacks.drain();
        span.start();
        try (Observation.Scope scope = span.openScope()) {
            return agent.run(ctx);
        } catch (Exception e) {
            span.error(e);
            throw e;
        } finally {
            for (LlmFallbacks.Note note : LlmFallbacks.drain()) {
                if (note.type().equals(LlmFallbacks.FALLBACK)) {
                    ctx.services().metrics().fallback();
                }
                ctx.services().audit().record(note.type(), stage, Map.of("agent", agentName, "reason", note.detail()));
            }
            span.stop();
        }
    }
}
