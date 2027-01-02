// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.net.InetAddress;
import java.util.Objects;

/**
 * Whether an address is one of the public internet, for a caller that connects to a host that someone else named: such a host must not resolve to a service of the own computer or
 * network. The caller checks every address it looked up and connects to those addresses only ({@link PinnedHttpGet}).
 */
public final class PublicAddresses {
    private static final int IPV4_BYTES = 4;
    private static final int IPV6_BYTES = 16;
    private static final int MAPPED_ZEROS = 10;

    private PublicAddresses() {
    }

    /**
     * Whether the address is public. Loopback, any-local, link-local, private, carrier-grade NAT, unique local, multicast, documentation, benchmarking and reserved addresses are not.
     *
     * @param address the address
     * @return {@code true} for a public address
     */
    public static boolean isPublic(InetAddress address) {
        Objects.requireNonNull(address, "address");
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] raw = address.getAddress();
        if (raw.length == IPV4_BYTES) {
            return isPublicIpv4(raw[0], raw[1], raw[2]);
        }
        if (raw.length != IPV6_BYTES) {
            return false;
        }
        // IPv4-mapped IPv6 ::ffff:0:0/96
        boolean mapped = (raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF;
        for (int i = 0; mapped && i < MAPPED_ZEROS; i++) {
            mapped = raw[i] == 0;
        }
        return mapped ? isPublicIpv4(raw[12], raw[13], raw[14]) : isPublicIpv6(raw);
    }

    /**
     * An IPv6 address (not IPv4-mapped): only the global unicast space 2000::/3 is public, so NAT64 (64:ff9b::/96), IPv4-compatible (::/96), unique local and every other reserved block
     * are not. Within it the IETF protocol assignments (2001::/23, which hold Teredo 2001::/32) and the documentation blocks (2001:db8::/32, 3fff::/20) are not public, and 6to4
     * (2002::/16) is as public as the IPv4 address it carries.
     */
    private static boolean isPublicIpv6(byte[] raw) {
        int b0 = raw[0] & 0xFF;
        int b1 = raw[1] & 0xFF;
        int b2 = raw[2] & 0xFF;
        int b3 = raw[3] & 0xFF;
        if ((b0 & 0xE0) != 0x20) {
            return false;
        }
        if (b0 == 0x20 && b1 == 0x01 && ((b2 & 0xFE) == 0x00 || b2 == 0x0D && b3 == 0xB8)) {
            return false;
        }
        if (b0 == 0x3F && b1 == 0xFF && (b2 & 0xF0) == 0x00) {
            return false;
        }
        return !(b0 == 0x20 && b1 == 0x02) || isPublicIpv4(raw[2], raw[3], raw[4]);
    }

    private static boolean isPublicIpv4(byte b0, byte b1, byte b2) {
        int o0 = b0 & 0xFF;
        int o1 = b1 & 0xFF;
        int o2 = b2 & 0xFF;
        // 0.0.0.0/8, 10.0.0.0/8, 127.0.0.0/8, 224.0.0.0/4 and above
        if (o0 == 0 || o0 == 10 || o0 == 127 || o0 >= 224) {
            return false;
        }
        // 100.64.0.0/10 (carrier-grade NAT), 169.254.0.0/16 (link-local), 172.16.0.0/12, 192.168.0.0/16
        if (o0 == 100 && (o1 & 0xC0) == 64 || o0 == 169 && o1 == 254 || o0 == 172 && o1 >= 16 && o1 <= 31 || o0 == 192 && o1 == 168) {
            return false;
        }
        // 192.0.0.0/24, 192.0.2.0/24, 192.88.99.0/24, 198.18.0.0/15, 198.51.100.0/24, 203.0.113.0/24
        return !(o0 == 192 && o1 == 0 && (o2 == 0 || o2 == 2) || o0 == 192 && o1 == 88 && o2 == 99 || o0 == 198 && (o1 == 18 || o1 == 19) || o0 == 198 && o1 == 51 && o2 == 100
                || o0 == 203 && o1 == 0 && o2 == 113);
    }
}
