package org.sdlcagents.agents.llm;

import java.time.Duration;
import java.util.function.Supplier;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Real model with bounded retries, a circuit breaker and a fallback model. Each attempt is recorded by
 * the breaker; once it is open the primary is not called and the fallback answers immediately.
 */
public final class ResilientChatModel implements ChatModel {

    private final ChatModel primary;
    private final ChatModel fallback;
    private final Retry retry;
    private final CircuitBreaker breaker;

    public ResilientChatModel(ChatModel primary, ChatModel fallback, Retry retry, CircuitBreaker breaker) {
        this.primary = primary;
        this.fallback = fallback;
        this.retry = retry;
        this.breaker = breaker;
    }

    /** 3 attempts with exponential backoff; opens at 50 % failures over 10 calls (minimum 6), for 60 s. */
    public static ResilientChatModel withDefaults(ChatModel primary, ChatModel fallback) {
        RetryConfig retries = RetryConfig.custom()
                .maxAttempts(3)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofSeconds(1), 2.0))
                .ignoreExceptions(CallNotPermittedException.class)
                .build();
        CircuitBreakerConfig breaking = CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(6)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .build();
        return new ResilientChatModel(primary, fallback, Retry.of("llm", retries), CircuitBreaker.of("llm", breaking));
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        Supplier<ChatResponse> guarded = CircuitBreaker.decorateSupplier(breaker, () -> primary.call(prompt));
        try {
            return Retry.decorateSupplier(retry, guarded).get();
        } catch (RuntimeException e) {
            LlmFallbacks.record(e.getClass().getSimpleName() + ": " + e.getMessage());
            return fallback.call(prompt);
        }
    }

    @Override
    public ChatOptions getOptions() {
        return primary.getOptions();
    }
}
