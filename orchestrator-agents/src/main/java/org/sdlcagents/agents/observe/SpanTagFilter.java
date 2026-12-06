package org.sdlcagents.agents.observe;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationFilter;
import io.micrometer.observation.ObservationView;

/** Copies the stage tags onto child spans (chat client and model calls made inside a stage). */
public final class SpanTagFilter implements ObservationFilter {

    @Override
    public Observation.Context map(Observation.Context context) {
        ObservationView parent = context.getParentObservation();
        while (parent != null) {
            if (ObservedAgent.SPAN.equals(parent.getContextView().getName())) {
                for (KeyValue tag : parent.getContextView().getAllKeyValues()) {
                    if (tag.getKey().equals("stage") || tag.getKey().equals("agent")) {
                        context.addLowCardinalityKeyValue(tag);
                    } else if (tag.getKey().equals("workflowId")) {
                        context.addHighCardinalityKeyValue(tag);
                    }
                }
                return context;
            }
            parent = parent.getContextView().getParentObservation();
        }
        return context;
    }
}
