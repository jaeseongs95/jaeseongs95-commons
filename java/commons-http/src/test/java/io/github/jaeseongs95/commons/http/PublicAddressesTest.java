// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which addresses are of the public internet. Every address here is a literal, so nothing is looked up. */
@VeridgerKind("SEC")
class PublicAddressesTest {
    private static boolean isPublic(String literal) throws UnknownHostException {
        return PublicAddresses.isPublic(InetAddress.getByName(literal));
    }

    // TODO-CASE Private, loopback, link-local, shared, reserved and documentation IPv4 blocks are not public; their neighbours are.
    @Test
    void ipv4Blocks() throws UnknownHostException {
        for (String global : List.of("8.8.8.8", "100.63.255.255", "100.128.0.1", "169.253.1.1", "172.15.0.1", "172.32.0.1", "192.167.1.1", "192.0.1.1", "198.17.0.1", "198.20.0.1",
                "192.0.3.1", "198.51.101.1", "203.0.114.1", "192.88.98.1")) {
            assertTrue(isPublic(global), global);
        }
        for (String reserved : List.of("0.0.0.1", "10.0.0.1", "127.0.0.1", "100.64.0.1", "169.254.169.254", "172.16.0.1", "192.168.1.1", "192.0.0.1", "198.18.0.1", "198.19.0.1",
                "224.0.0.1", "240.0.0.1", "192.0.2.1", "198.51.100.1", "203.0.113.1", "192.88.99.1")) {
            assertFalse(isPublic(reserved), reserved);
        }
    }

    // TODO-CASE Of IPv6 only global unicast outside the reserved blocks is public, 6to4 as its IPv4 address is.
    @Test
    void ipv6Blocks() throws UnknownHostException {
        for (String global : List.of("2606:4700:4700::1111", "2001:4860:4860::8888", "2002:808:808::1", "2a00:1450:4001::1", "3ffe::1")) {
            assertTrue(isPublic(global), global);
        }
        for (String reserved : List.of("::", "::1", "fe80::1", "ff02::1", "fc00::1", "fd12:3456:789a::1", "64:ff9b::a00:1", "64:ff9b::808:808", "64:ff9b:1::1", "::808:808", "::a00:1",
                "2002:a00:1::1", "2002:7f00:1::", "2001::1", "2001:0:4136:e378::1", "2001:db8::1", "2001:10::1", "3fff::1", "100::1", "5f00::1", "4000::1", "e000::1")) {
            assertFalse(isPublic(reserved), reserved);
        }
    }

    private static boolean isPublicAs16Bytes(int eleventh, int twelfth, int a, int b, int c, int d) throws UnknownHostException {
        byte[] raw = new byte[16];
        raw[10] = (byte) eleventh;
        raw[11] = (byte) twelfth;
        raw[12] = (byte) a;
        raw[13] = (byte) b;
        raw[14] = (byte) c;
        raw[15] = (byte) d;
        return PublicAddresses.isPublic(Inet6Address.getByAddress("mapped", raw, -1));
    }

    // TODO-CASE An IPv4-mapped IPv6 address is as public as its IPv4 address; an almost mapped one is not public.
    @Test
    void mappedAddresses() throws UnknownHostException {
        assertTrue(isPublicAs16Bytes(0xFF, 0xFF, 8, 8, 8, 8));
        int[][] reserved = {{0, 0, 0, 1}, {10, 0, 0, 1}, {127, 0, 0, 1}, {169, 254, 1, 1}, {172, 16, 0, 1}, {192, 168, 1, 1}};
        for (int[] v4 : reserved) {
            assertFalse(isPublicAs16Bytes(0xFF, 0xFF, v4[0], v4[1], v4[2], v4[3]), v4[0] + "." + v4[1]);
        }
        assertFalse(isPublicAs16Bytes(0xFF, 0x00, 10, 0, 0, 1));
        assertFalse(isPublicAs16Bytes(0x00, 0xFF, 10, 0, 0, 1));
    }
}
