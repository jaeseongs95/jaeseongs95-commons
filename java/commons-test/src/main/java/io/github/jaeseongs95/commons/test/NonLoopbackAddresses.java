// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Assumptions;

/** The addresses of this host that other computers can reach it by: the IPv4 addresses that are not loopback. */
public final class NonLoopbackAddresses {
    private static final int CONNECT_MILLIS = 2_000;

    private NonLoopbackAddresses() {
    }

    /**
     * Requires that no address of this host but loopback accepts a connection to {@code port}: a server that listens on loopback only. The addresses are tried at once, because
     * some systems try a refused connection again for as long as the time limit. An address that does not answer within two seconds counts as refusing.
     *
     * <p>A host with no such address ends the test as an assumption: the refusal cannot be tried there.
     *
     * @param port the port the server listens on
     * @throws IOException if the interfaces of the host cannot be read
     * @throws InterruptedException if interrupted
     * @throws AssertionError if an address accepted the connection
     */
    public static void assertAllRefuse(int port) throws IOException, InterruptedException {
        assertAllRefuse(ofThisHost(), port);
    }

    static void assertAllRefuse(List<InetAddress> addresses, int port) throws InterruptedException {
        Assumptions.assumeFalse(addresses.isEmpty(), "this host has no IPv4 address besides loopback: the refusal on another address cannot be tried");
        List<Callable<InetAddress>> connections = addresses.stream().<Callable<InetAddress>>map(address -> () -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(address, port), CONNECT_MILLIS);
            }
            return address;
        }).toList();
        List<Future<InetAddress>> attempts;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            attempts = pool.invokeAll(connections);
        }
        List<InetAddress> accepted = attempts.stream().filter(attempt -> attempt.state() == Future.State.SUCCESS).map(Future::resultNow).toList();
        assertTrue(accepted.isEmpty(), () -> "port " + port + " accepted a connection on " + accepted);
        attempts.stream().map(Future::exceptionNow).filter(failure -> !(failure instanceof IOException)).findFirst().ifPresent(failure -> {
            throw new AssertionError("a connection was not tried", failure);
        });
    }

    private static List<InetAddress> ofThisHost() throws SocketException {
        return NetworkInterface.networkInterfaces().filter(NonLoopbackAddresses::isUpAndExternal).flatMap(NetworkInterface::inetAddresses)
                .filter(address -> address instanceof Inet4Address && !address.isLoopbackAddress() && !address.isLinkLocalAddress()).toList();
    }

    /** An interface that goes away while it is asked takes no connection. */
    private static boolean isUpAndExternal(NetworkInterface network) {
        try {
            return network.isUp() && !network.isLoopback();
        } catch (SocketException gone) {
            return false;
        }
    }
}
