package org.sdlcagents.app.workflow;

import io.micrometer.observation.ObservationRegistry;
import org.sdlcagents.agents.fault.Fault;
import org.sdlcagents.agents.graph.SdlcGraph;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.policy.PolicyEngine;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

/** The stage graph for a run: the normal one, or one with the run's fault drill injected. */
@Component
public class GraphSource {

    private final SdlcGraph normal;
    private final BuildRunner builds;
    private final PolicyEngine policy;
    private final ObservationRegistry observations;

    public GraphSource(SdlcGraph normal, BuildRunner builds, PolicyEngine policy, ObservationRegistry observations) {
        this.normal = normal;
        this.builds = builds;
        this.policy = policy;
        this.observations = observations;
    }

    /** {@code fault} is null for a normal run. */
    public StageGraph create(String fault) {
        if (fault == null) {
            return normal.create();
        }
        Fault drill = Fault.of(fault);
        ChatClient chat = ChatClient.create(drill.model(), observations);
        return new SdlcGraph(chat, drill.builds(builds), policy, observations).create();
    }
}
