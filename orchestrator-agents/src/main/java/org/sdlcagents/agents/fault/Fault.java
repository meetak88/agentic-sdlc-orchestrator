package org.sdlcagents.agents.fault;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.sdlcagents.agents.llm.ResilientChatModel;
import org.sdlcagents.agents.mock.MockChatModel;
import org.sdlcagents.agents.testing.BuildRunner;
import org.sdlcagents.core.context.TransientStageException;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Fault drills: one deliberately injected failure each, to show how the orchestrator reacts. Only the
 * failure is simulated; retries, policy, rollback and audit are the production code. Drills are built on
 * the mock model in every profile, so they never call a provider. They apply to the brownfield scenario.
 */
public enum Fault {

    /** The primary provider is down: retries, circuit breaker, fallback to the mock. */
    LLM_OUTAGE("llm-outage"),
    /** The generated change breaks a test every time: three attempts, rollback, safe stop. */
    BAD_PATCH("bad-patch"),
    /** The generated code contains a credential: policy blocks the whole edit set. */
    SECRET_LEAK("secret-leak"),
    /** The first test run dies for a reason unrelated to the code: retried, then green. */
    FLAKY_TESTS("flaky-tests");

    /** Not a credential: the value the secret-leak drill puts into generated code. */
    public static final String FAKE_SECRET = "drill-not-a-real-secret-0000";

    private static final String JAVA = "src/main/java/org/sdlcagents/urlshortener/";

    private final String id;

    Fault(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Fault of(String id) {
        List<String> known = new ArrayList<>();
        for (Fault fault : values()) {
            if (fault.id.equals(id)) {
                return fault;
            }
            known.add(fault.id);
        }
        throw new IllegalArgumentException("unknown fault " + id + ", expected one of " + known);
    }

    /** The model of a run under this drill. Each call returns a fresh one, with its own circuit breaker. */
    public ChatModel model() {
        if (this == LLM_OUTAGE) {
            return ResilientChatModel.withDefaults(unavailableProvider(), new MockChatModel());
        }
        if (this == BAD_PATCH) {
            // a taken alias answers 500 again: the code compiles, the regression tests fail
            return new PatchingModel(new MockChatModel(), JAVA + "ApiExceptionHandler.java",
                    "HttpStatus.CONFLICT", "HttpStatus.INTERNAL_SERVER_ERROR");
        }
        if (this == SECRET_LEAK) {
            return new PatchingModel(new MockChatModel(), JAVA + "LinkService.java",
                    "public class LinkService {\n",
                    "public class LinkService {\n\n    private static final String API_KEY = \"" + FAKE_SECRET + "\";\n");
        }
        return new MockChatModel();
    }

    public BuildRunner builds(BuildRunner real) {
        if (this != FLAKY_TESTS) {
            return real;
        }
        AtomicBoolean failed = new AtomicBoolean();
        return (project, goal) -> {
            if (goal.equals("test") && failed.compareAndSet(false, true)) {
                throw new TransientStageException("simulated: the test JVM crashed before reporting any result");
            }
            return real.run(project, goal);
        };
    }

    private static ChatModel unavailableProvider() {
        return new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new IllegalStateException("simulated provider outage (HTTP 503)");
            }
        };
    }
}
