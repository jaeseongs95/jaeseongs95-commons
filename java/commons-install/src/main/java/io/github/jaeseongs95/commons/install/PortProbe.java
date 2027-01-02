// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Objects;

import io.github.jaeseongs95.commons.files.AtomicFiles;

/**
 * Whether a service can take a port of the loopback address. A port that cannot be bound is either one that a program listens on or one that is only held: a Windows server
 * that was just stopped keeps its port until the connections it accepted are gone, and the system reserves ranges of ports.
 */
public final class PortProbe {

    /** What a port is. */
    public enum State {
        /** It can be bound. */
        FREE,
        /** A program listens on it. */
        LISTENING,
        /** It cannot be bound and nothing answers: left-over connections of a stopped program, or a port that the system reserves. */
        HELD
    }

    /** One look at the port. */
    @FunctionalInterface
    interface Probe {
        State get() throws IOException;
    }

    private PortProbe() {
    }

    /**
     * Binds the port and, when that is refused, connects to it.
     *
     * @param port the port, 1 to 65535
     * @param connectTimeout how long the connection may take; a system that retries a refused connection (Windows) answers after it, which is read as nothing listening
     * @return what the port is
     * @throws IllegalArgumentException when the port is out of range or the timeout is less than a millisecond
     * @throws IOException when the port cannot be looked at
     */
    public static State loopback(int port, Duration connectTimeout) throws IOException {
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("Not a port: " + port);
        }
        long millis = connectTimeout.toMillis();
        if (millis < 1) {
            // zero would wait without end
            throw new IllegalArgumentException("The connect timeout is less than a millisecond");
        }
        InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), port);
        try (ServerSocket bound = new ServerSocket()) {
            bound.bind(address);
            return State.FREE;
        } catch (BindException held) {
            System.getLogger(PortProbe.class.getName()).log(System.Logger.Level.DEBUG, "Port {0} cannot be bound ({1})", port, held.getMessage());
        }
        try (Socket client = new Socket()) {
            client.connect(address, (int) Math.min(millis, Integer.MAX_VALUE));
            return State.LISTENING;
        } catch (IOException silent) {
            System.getLogger(PortProbe.class.getName()).log(System.Logger.Level.DEBUG, "Nothing answers on port {0} ({1})", port,
                    silent.getClass().getSimpleName());
            return State.HELD;
        }
    }

    /**
     * Waits for a port that is held. A port that a program listens on is answered at once.
     *
     * @param port as for {@link #loopback}
     * @param limit how long a held port is waited for; zero looks once
     * @param connectTimeout as for {@link #loopback}
     * @param pause the time between two looks
     * @return the state at the last look: {@link State#HELD} when the limit is spent
     * @throws IllegalArgumentException when the limit is negative, or there is a limit and no pause
     * @throws IOException when the port cannot be looked at
     * @throws InterruptedException when the thread is interrupted while it waits
     */
    public static State awaitFree(int port, Duration limit, Duration connectTimeout, Duration pause) throws IOException, InterruptedException {
        return awaitFree(limit, pause, () -> loopback(port, connectTimeout), AtomicFiles.Waiting.SYSTEM);
    }

    /** As {@link #awaitFree(int, Duration, Duration, Duration)}, with the look and the clock given, for a test. */
    static State awaitFree(Duration limit, Duration pause, Probe probe, AtomicFiles.Waiting waiting) throws IOException, InterruptedException {
        Objects.requireNonNull(probe, "probe");
        if (limit.isNegative() || !limit.isZero() && (pause.isNegative() || pause.isZero())) {
            throw new IllegalArgumentException("The limit is negative, or there is a limit and no pause");
        }
        long started = waiting.nanoTime();
        while (true) {
            State state = probe.get();
            long left = limit.toNanos() - (waiting.nanoTime() - started);
            if (state != State.HELD || left <= 0) {
                return state;
            }
            waiting.pause(Duration.ofNanos(Math.min(pause.toNanos(), left)));
        }
    }
}
