package org.sdlcagents.core.engine;

import java.time.Duration;

import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.sdlcagents.core.context.GateFailedException;
import org.sdlcagents.core.context.PolicyViolationException;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.graph.StageDefinition;

/**
 * Bounded retries with exponential backoff (Resilience4j). Only transient errors are
 * retried (and exit-gate failures when the stage opts in). Policy violations and
 * permanent errors are never retried.
 */
final class StageRetryFactory {

    private final Duration initialBackoff;

    StageRetryFactory(Duration initialBackoff) {
        this.initialBackoff = initialBackoff;
    }

    Retry create(StageDefinition stage) {
        RetryConfig config = RetryConfig.custom()
                .maxAttempts(stage.maxRetries() + 1)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(initialBackoff, 2.0))
                .retryOnException(t -> retryable(t, stage))
                .failAfterMaxAttempts(false)
                .build();
        return Retry.of("stage-" + stage.name(), config);
    }

    static boolean retryable(Throwable t, StageDefinition stage) {
        if (t instanceof PolicyViolationException) {
            return false;
        }
        if (t instanceof TransientStageException) {
            return true;
        }
        if (t instanceof GateFailedException) {
            return stage.retryOnGateFailure();
        }
        return false;
    }
}
