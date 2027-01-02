// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;
import org.veridger.adapter.junit5.VeridgerKind;

/** The check fails when an address takes the connection and passes when none does. */
@VeridgerKind("SEC")
class NonLoopbackAddressesTest {
    // TODO-CASE A server that listens on loopback only is refused on every other address of the host.
    @Test
    void aServerOnLoopbackIsRefusedEverywhereElse() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            try {
                NonLoopbackAddresses.assertAllRefuse(server.getLocalPort());
            } catch (TestAbortedException noOtherAddress) {
                // A host with loopback only has nothing to try; the two cases below do not depend on the network of the host.
                assertTrue(noOtherAddress.getMessage().contains("no IPv4 address"), noOtherAddress.getMessage());
            }
        }
    }

    // TODO-CASE An address that accepts the connection fails the check, and one that refuses it passes.
    @Test
    void anAddressThatAcceptsFails() throws IOException, InterruptedException {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket server = new ServerSocket(0, 50, loopback)) {
            AssertionError failure = assertThrows(AssertionError.class, () -> NonLoopbackAddresses.assertAllRefuse(List.of(loopback), server.getLocalPort()));
            assertTrue(failure.getMessage().contains("127.0.0.1"), failure.getMessage());
        }
        NonLoopbackAddresses.assertAllRefuse(List.of(loopback), LoopbackPorts.next());
        assertThrows(TestAbortedException.class, () -> NonLoopbackAddresses.assertAllRefuse(List.of(), 1));
    }
}
