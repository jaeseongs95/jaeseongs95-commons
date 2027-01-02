// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.health;

import java.io.IOException;
import java.io.Serial;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.BackOffExecution;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Asks again until services answer, on a {@link RetryTemplate}. One polling has one ceiling for everything that is asked of it: the waits of its {@link BackOff} add up to it
 * at most, and no wait starts that would end after it on the clock.
 */
public final class ReadinessPolling {

    /** One question. */
    @FunctionalInterface
    public interface Check {
        /**
         * Asks once.
         *
         * @return empty when the service answers; otherwise the failure that stands if no more is asked
         * @throws IOException a failure that ends the polling at once
         * @throws InterruptedException when the thread is interrupted
         */
        Optional<IOException> stillDown() throws IOException, InterruptedException;
    }

    /** The answer was no: asked again while the polling has waits left. */
    private static final class Down extends Exception {

        @Serial
        private static final long serialVersionUID = 1L;

        private final IOException failure;

        private Down(IOException failure) {
            super(failure);
            this.failure = failure;
        }
    }

    private final BackOffExecution waits;
    private final Clock clock;
    private final Instant deadline;

    /**
     * Starts the time of one polling.
     *
     * @param waits the waits between two questions of a ceiling, such as {@code ceiling -> ReadinessPolling.waits(interval, ceiling)}
     * @param clock the clock of the ceiling
     * @param ceiling how long is asked in all
     */
    public ReadinessPolling(Function<Duration, BackOff> waits, Clock clock, Duration ceiling) {
        this.waits = waits.apply(Objects.requireNonNull(ceiling, "ceiling")).start();
        this.clock = Objects.requireNonNull(clock, "clock");
        this.deadline = clock.instant().plus(ceiling);
    }

    /**
     * The same wait between two questions, until the waits add up to the ceiling.
     *
     * @param interval the wait between two questions
     * @param ceiling what the waits add up to
     * @return the waits
     * @throws IllegalArgumentException when the interval is less than a millisecond
     */
    public static BackOff waits(Duration interval, Duration ceiling) {
        if (interval.toMillis() < 1) {
            throw new IllegalArgumentException("interval must be at least a millisecond");
        }
        ExponentialBackOff waits = new ExponentialBackOff(interval.toMillis(), 1);
        // without this an interval above the default maximum of the class would be cut to it
        waits.setMaxInterval(interval.toMillis());
        waits.setMaxElapsedTime(ceiling.toMillis());
        return waits;
    }

    /**
     * Returns when {@code check} finds nothing wrong.
     *
     * @param check the question
     * @throws IOException the last failure of the check when the ceiling is reached, or one that the check itself throws, which ends the polling at once
     * @throws InterruptedException when the thread is interrupted while it waits or the check is; its interrupt mark is cleared
     */
    public void await(Check check) throws IOException, InterruptedException {
        Duration remaining = Duration.between(clock.instant(), deadline);
        // a timeout of zero would mean none
        RetryTemplate tries = new RetryTemplate(RetryPolicy.builder().backOff(() -> waits).includes(Down.class)
                .timeout(remaining.isPositive() ? remaining : Duration.ofMillis(1)).build());
        try {
            tries.execute(() -> {
                Optional<IOException> failure = check.stillDown();
                if (failure.isPresent()) {
                    throw new Down(failure.orElseThrow());
                }
                return null;
            });
        } catch (RetryException given) {
            // a wait that was interrupted leaves the flag set and no InterruptedException
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            switch (given.getCause()) {
                case Down down -> throw down.failure;
                case IOException failure -> throw failure;
                case InterruptedException interrupted -> throw interrupted;
                case RuntimeException failure -> throw failure;
                case Error error -> throw error;
                case Throwable other -> throw new IllegalStateException(other);
            }
        }
    }
}
