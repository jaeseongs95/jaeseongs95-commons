// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AtomicFiles;

/** Whether a service can take a port. */
@VeridgerKind("UNIT")
class PortProbeTest {

    private static final Duration SECOND = Duration.ofSeconds(1);

    /** A clock that only the pauses move. */
    private static final class Clock implements AtomicFiles.Waiting {
        private final List<Duration> pauses = new ArrayList<>();
        private long now;

        @Override
        public long nanoTime() {
            return now;
        }

        @Override
        public void pause(Duration duration) {
            pauses.add(duration);
            now += duration.toNanos();
        }
    }

    private static PortProbe.Probe answers(PortProbe.State... states) {
        Deque<PortProbe.State> left = new ArrayDeque<>(List.of(states));
        return left::removeFirst;
    }

    // TODO-CASE a port that a program listens on is told as such
    @Test
    void aListeningPortIsTold() throws IOException {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            assertThat(PortProbe.loopback(server.getLocalPort(), Duration.ofSeconds(10))).isEqualTo(PortProbe.State.LISTENING);
        }
        assertThatThrownBy(() -> PortProbe.loopback(0, SECOND)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PortProbe.loopback(1, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE a free or listening port is answered at once, without a pause
    @Test
    void freeAndListeningAreNotWaitedFor() throws Exception {
        Clock clock = new Clock();

        assertThat(PortProbe.awaitFree(SECOND, SECOND, answers(PortProbe.State.FREE), clock)).isEqualTo(PortProbe.State.FREE);
        assertThat(PortProbe.awaitFree(SECOND, SECOND, answers(PortProbe.State.LISTENING), clock)).isEqualTo(PortProbe.State.LISTENING);
        assertThat(clock.pauses).isEmpty();
    }

    // TODO-CASE a held port is looked at again until it is free
    @Test
    void aHeldPortIsWaitedFor() throws Exception {
        Clock clock = new Clock();

        assertThat(PortProbe.awaitFree(Duration.ofSeconds(10), SECOND,
                answers(PortProbe.State.HELD, PortProbe.State.HELD, PortProbe.State.FREE), clock)).isEqualTo(PortProbe.State.FREE);
        assertThat(clock.pauses).containsExactly(SECOND, SECOND);
    }

    // TODO-CASE a port held beyond the limit is answered as held, with the last pause no longer than what is left
    @Test
    void theLimitEndsTheWait() throws Exception {
        Clock clock = new Clock();

        assertThat(PortProbe.awaitFree(Duration.ofMillis(1500), SECOND,
                answers(PortProbe.State.HELD, PortProbe.State.HELD, PortProbe.State.HELD), clock)).isEqualTo(PortProbe.State.HELD);
        assertThat(clock.pauses).containsExactly(SECOND, Duration.ofMillis(500));
        assertThat(PortProbe.awaitFree(Duration.ZERO, Duration.ZERO, answers(PortProbe.State.HELD), clock)).isEqualTo(PortProbe.State.HELD);
        assertThatThrownBy(() -> PortProbe.awaitFree(SECOND, Duration.ZERO, answers(PortProbe.State.HELD), clock))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
