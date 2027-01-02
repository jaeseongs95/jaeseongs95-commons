// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Ports for servers that are configured with a port long before they bind it (an installed program), so nothing else may take the port in between, whatever other servers and
 * connections begin meanwhile:
 *
 * <ul>
 * <li>the ports are below those that the operating system gives to connections and to servers that ask for any port (from 32768 on
 * Linux, from 49152 on Windows and macOS);</li>
 * <li>the port after each one is bound until this test JVM ends. That is the claim on the port before it, and no other test, in this
 * JVM or in another one, chooses a port whose claim is taken.</li>
 * </ul>
 */
public final class LoopbackPorts {

    private static final int FIRST = 20_000;
    private static final int END = 32_000;

    /** The claims of this JVM, in the order of their ports. */
    private static final List<ServerSocket> CLAIMS = new ArrayList<>();

    private LoopbackPorts() {
    }

    /**
     * A port that is free and stays so for the caller.
     *
     * @return the port
     * @throws IOException if closing a probe socket fails
     */
    public static synchronized int next() throws IOException {
        int first = CLAIMS.isEmpty() ? FIRST : CLAIMS.getLast().getLocalPort() + 1;
        for (int port = first; port < END; port += 2) {
            Optional<ServerSocket> claim = bound(port + 1);
            if (claim.isEmpty()) {
                continue;
            }
            Optional<ServerSocket> free = bound(port);
            if (free.isPresent()) {
                free.orElseThrow().close();
                CLAIMS.add(claim.orElseThrow());
                return port;
            }
            claim.orElseThrow().close();
        }
        throw new IllegalStateException("no port of the loopback address is free from " + first + " to " + END);
    }

    private static Optional<ServerSocket> bound(int port) {
        try {
            return Optional.of(new ServerSocket(port, 1, InetAddress.getLoopbackAddress()));
        } catch (IOException _) {
            return Optional.empty();
        }
    }
}
