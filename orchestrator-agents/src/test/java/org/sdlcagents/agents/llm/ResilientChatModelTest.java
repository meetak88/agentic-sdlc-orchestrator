package org.sdlcagents.agents.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

class ResilientChatModelTest {

    private final AtomicInteger primaryCalls = new AtomicInteger();
    private final CircuitBreaker breaker = CircuitBreaker.of("t", CircuitBreakerConfig.custom()
            .slidingWindowSize(4).minimumNumberOfCalls(4).failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofMinutes(5)).build());
    private final Retry retry = Retry.of("t", RetryConfig.custom()
            .maxAttempts(3).waitDuration(Duration.ofMillis(1))
            .ignoreExceptions(CallNotPermittedException.class).build());

    private static ChatModel answering(String text) {
        return new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
            }
        };
    }

    private ChatModel failing(int times) {
        return new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                if (primaryCalls.incrementAndGet() <= times) {
                    throw new IllegalStateException("provider down");
                }
                return answering("real").call(prompt);
            }
        };
    }

    private static long count(String type) {
        return LlmFallbacks.drain().stream().filter(n -> n.type().equals(type)).count();
    }

    private static String text(ChatModel model) {
        return model.call(new Prompt("hi")).getResult().getOutput().getText();
    }

    @Test
    void retriesBeforeGivingUp() {
        LlmFallbacks.drain();
        ChatModel model = new ResilientChatModel(failing(2), answering("mock"), retry, breaker);

        assertEquals("real", text(model));
        assertEquals(3, primaryCalls.get());
        assertEquals(2, count(LlmFallbacks.ATTEMPT_FAILED), "both failed attempts are noted, no fallback");
    }

    @Test
    void fallsBackAfterBoundedRetriesAndStopsCallingOnceTheCircuitIsOpen() {
        LlmFallbacks.drain();
        ChatModel model = new ResilientChatModel(failing(100), answering("mock"), retry, breaker);

        assertEquals("mock", text(model));
        assertEquals(3, primaryCalls.get());
        assertEquals("mock", text(model));
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
        assertEquals(4, primaryCalls.get());
        assertEquals("mock", text(model));
        assertEquals(4, primaryCalls.get());
        List<LlmFallbacks.Note> notes = LlmFallbacks.drain();
        assertEquals(3, notes.stream().filter(n -> n.type().equals(LlmFallbacks.FALLBACK)).count(),
                "every fallback is recorded for the audit log");
        assertEquals(1, notes.stream().filter(n -> n.type().equals(LlmFallbacks.CIRCUIT_OPENED)).count());
    }
}
