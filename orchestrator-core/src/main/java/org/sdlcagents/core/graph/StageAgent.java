package org.sdlcagents.core.graph;

import java.util.Map;

import org.sdlcagents.core.context.WorkflowContext;

/** The work a stage performs. Agents return data; they never write files or approve anything themselves. */
@FunctionalInterface
public interface StageAgent {

    Map<String, Object> run(WorkflowContext ctx) throws Exception;
}
