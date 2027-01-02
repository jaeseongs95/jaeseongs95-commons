// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.util.backoff.BackOffExecution;
import org.springframework.util.backoff.FixedBackOff;
import org.veridger.adapter.junit5.VeridgerKind;

/** Asking again until a service answers. */
@VeridgerKind("UNIT")
class ReadinessPollingTest {

    private static final Duration CEILING = Duration.ofMinutes(1);

    /** Two waits of nothing, so three questions. */
    private static ReadinessPolling twoWaits() {
        return new ReadinessPolling(_ -> new FixedBackOff(0, 2), Clock.systemUTC(), CEILING);
    }

    // TODO-CASE a wait between two health questions that is interrupted ends the polling as an interruption
    @Test
    void anInterruptedWaitEndsThePollingAsAnInterruption() {
        ReadinessPolling polling = new ReadinessPolling(ceiling -> ReadinessPolling.waits(Duration.ofSeconds(1), ceiling), Clock.systemUTC(), CEILING);
        // set before the wait, which then ends at once
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> polling.await(() -> Optional.of(new IOException("down")))).isInstanceOf(InterruptedException.class);
        } finally {
            assertThat(Thread.interrupted()).isFalse();
        }
    }

    // TODO-CASE the polling asks until the answer is yes, and throws the last failure when the waits are used up
    @Test
    void theLastFailureStandsWhenTheWaitsAreUsedUp() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        twoWaits().await(() -> asked.incrementAndGet() < 3 ? Optional.of(new IOException("down")) : Optional.empty());
        assertThat(asked).hasValue(3);

        asked.set(0);
        assertThatThrownBy(() -> twoWaits().await(() -> Optional.of(new IOException("down " + asked.incrementAndGet()))))
                .isInstanceOf(IOException.class).hasMessage("down 3");
    }

    // TODO-CASE a failure that the question throws ends the polling at once
    @Test
    void aThrownFailureIsNotAskedAgain() {
        AtomicInteger asked = new AtomicInteger();
        assertThatThrownBy(() -> twoWaits().await(() -> {
            asked.incrementAndGet();
            throw new IOException("broken");
        })).isInstanceOf(IOException.class).hasMessage("broken");
        assertThat(asked).hasValue(1);
    }

    // TODO-CASE the waits are the given interval, also a long one, until they add up to the ceiling
    @Test
    void theWaitsAddUpToTheCeiling() {
        BackOffExecution waits = ReadinessPolling.waits(Duration.ofMinutes(1), Duration.ofMinutes(3)).start();

        assertThat(new long[] {waits.nextBackOff(), waits.nextBackOff(), waits.nextBackOff(), waits.nextBackOff()})
                .containsExactly(60_000, 60_000, 60_000, BackOffExecution.STOP);
        assertThatThrownBy(() -> ReadinessPolling.waits(Duration.ZERO, CEILING)).isInstanceOf(IllegalArgumentException.class);
    }
}
