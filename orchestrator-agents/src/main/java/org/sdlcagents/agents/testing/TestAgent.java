package org.sdlcagents.agents.testing;

import java.util.LinkedHashMap;
import java.util.Map;

import org.sdlcagents.core.context.StageException;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GateResult;
import org.sdlcagents.core.graph.StageAgent;

/** Builds the workspace and runs its tests. A failure goes back to the coding agent as feedback. */
public final class TestAgent implements StageAgent {

    private final BuildRunner builds;

    public TestAgent(BuildRunner builds) {
        this.builds = builds;
    }

    @Override
    public Map<String, Object> run(WorkflowContext ctx) {
        BuildResult result = builds.run(ctx.services().writer().workspace().root(), "test");
        ctx.writeArtifact("test_result.json", result);
        if (!result.success() || result.failures() + result.errors() > 0) {
            String what = result.failedTests().isEmpty()
                    ? "build failed:\n" + result.outputTail()
                    : result.failures() + " failures, " + result.errors() + " errors in " + result.failedTests();
            throw new StageException(what);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tests", result.tests());
        out.put("failures", result.failures());
        out.put("errors", result.errors());
        out.put("skipped", result.skipped());
        ctx.decide("tests", result.tests() + " tests passed", "Maven test on the workspace", ctx.decisionsFor("implement"));
        return out;
    }

    public static GateResult testsRan(WorkflowContext ctx) {
        int tests = (Integer) ctx.output("tests").get("tests");
        return tests > 0 ? GateResult.pass(tests + " tests green") : GateResult.fail("no tests were run");
    }
}
