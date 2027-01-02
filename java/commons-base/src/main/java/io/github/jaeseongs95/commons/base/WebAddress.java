// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.net.InetAddress;
import java.net.URI;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The one rule for an address that a program of the client side connects to or opens: {@code https}, or plain {@code http} for a loopback host only ({@code localhost},
 * {@code 127.0.0.0/8}, {@code ::1}). Whatever the program sends there (a bearer token, a ticket, the bytes of a file, the sign-in of a user) never leaves the machine in the
 * clear, and there is no option that allows more.
 *
 * <p>The rule says nothing about user information, a query or a fragment: each caller decides that for itself, because what may be part of an address differs.
 *
 * <p>A host that is no literal address is never looked up: only the name {@code localhost} and the literal addresses can be loopback, so judging an address makes no network
 * request and a name that a resolver could point at this machine is a remote one.
 */
public final class WebAddress {
    private static final int MAX_HOST_NAME_LENGTH = 253;
    private static final Pattern HOST_LABEL = Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?");
    private static final Pattern DOT = Pattern.compile("\\.");
    private static final HexFormat PERCENT = HexFormat.of().withPrefix("%").withUpperCase();

    private WebAddress() {
    }

    /**
     * Whether the address is an absolute {@code https} address with a host, or an {@code http} address with a loopback host.
     * An address without a scheme, with another scheme (also an opaque one such as {@code javascript:}) or without a host is
     * not allowed.
     *
     * @param uri the address
     * @return {@code true} if a program may connect to it
     * @throws NullPointerException when {@code uri} is {@code null}
     */
    public static boolean isAllowed(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (host == null) {
            return false;
        }
        return "https".equals(scheme) || "http".equals(scheme) && isLoopback(host);
    }

    /**
     * The origin of an address that a program may connect to: {@code scheme://authority}, the scheme in lower case. The path of the address is left out; a caller that takes
     * no path asks {@link #hasPath} first.
     *
     * @param uri the address
     * @return the origin, empty when the address is not {@linkplain #isAllowed allowed} or has user information, a query or a fragment
     * @throws NullPointerException when {@code uri} is {@code null}
     */
    public static Optional<URI> origin(URI uri) {
        if (!isAllowed(uri) || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return Optional.empty();
        }
        return Optional.of(URI.create(uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority()));
    }

    /**
     * Whether the address has a path beyond the root.
     *
     * @param uri the address
     * @return {@code true} if its path is neither empty nor {@code /}
     * @throws NullPointerException when {@code uri} is {@code null}
     */
    public static boolean hasPath(URI uri) {
        String path = uri.getRawPath();
        return path != null && !path.isEmpty() && !"/".equals(path);
    }

    /**
     * Whether a text is a host name (RFC 1123): labels of ASCII letters, digits and inner hyphens, at most 63 characters each, parted by dots, 253 characters in all. A
     * name with a trailing dot is none.
     *
     * @param host the text
     * @return {@code true} if it is a host name
     * @throws NullPointerException when {@code host} is {@code null}
     */
    public static boolean isHostName(String host) {
        if (host.length() > MAX_HOST_NAME_LENGTH) {
            return false;
        }
        for (String label : DOT.split(host, -1)) {
            if (!HOST_LABEL.matcher(label).matches()) {
                return false;
            }
        }
        return true;
    }

    /**
     * An address as a response header can carry it: each character outside ASCII as the percent-encoded octets of its UTF-8 form (RFC 3986 section 2.5); everything else,
     * an existing {@code %XX} and a control character included, stays. Unlike {@link URI#toASCIIString()} the text is not put in Unicode NFC first, which would name
     * another resource than the one given. Half of a surrogate pair that stands alone takes the bytes of {@link Digests#textBytes} and is not replaced.
     *
     * @param address the address
     * @return the address in ASCII
     * @throws NullPointerException when {@code address} is {@code null}
     */
    public static String asciiEncoded(String address) {
        StringBuilder ascii = new StringBuilder(address.length());
        for (byte octet : Digests.textBytes(address)) {
            if (octet < 0) {
                PERCENT.formatHex(ascii, new byte[] {octet});
            } else {
                ascii.append((char) octet);
            }
        }
        return ascii.toString();
    }

    /**
     * Whether the address has a host that is not a loopback host.
     *
     * @param uri the address
     * @return {@code true} if it has such a host
     * @throws NullPointerException when {@code uri} is {@code null}
     */
    public static boolean isRemote(URI uri) {
        String host = uri.getHost();
        return host != null && !isLoopback(host);
    }

    /**
     * Whether a host is a loopback host by its name or literal address; a host that is no literal is never looked up.
     *
     * @param host the host, an IPv6 address with or without its brackets
     * @return {@code true} for {@code localhost} and a literal loopback address
     * @throws NullPointerException when {@code host} is {@code null}
     */
    public static boolean isLoopback(String host) {
        String name = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        if ("localhost".equalsIgnoreCase(name)) {
            return true;
        }
        InetAddress address = literal(name);
        return address != null && address.isLoopbackAddress();
    }

    /**
     * Whether a text is an IPv4 address of four numbers or an IPv6 address without a zone.
     *
     * @param name the text
     * @return {@code true} if it is such an address
     * @throws NullPointerException when {@code name} is {@code null}
     */
    public static boolean isLiteral(String name) {
        return literal(name) != null;
    }

    /**
     * The address that the text is, or null when it is none. {@link InetAddress#ofLiteral} looks up no name; it also reads an IPv4
     * address of fewer numbers and an IPv6 address in brackets or with a zone, which are no address here, so the form is judged first.
     */
    private static @Nullable InetAddress literal(String name) {
        if (!isDottedQuad(name) && !isColonLiteral(name)) {
            return null;
        }
        try {
            return InetAddress.ofLiteral(name);
        } catch (IllegalArgumentException noAddress) {
            return null;
        }
    }

    /** Four groups of one to three ASCII digits, separated by dots; that each is at most 255 is judged by {@link #literal}. */
    private static boolean isDottedQuad(String name) {
        int groups = 1;
        int digits = 0;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= '0' && c <= '9') {
                digits++;
                if (digits > 3) {
                    return false;
                }
            } else if (c == '.' && digits > 0) {
                groups++;
                digits = 0;
            } else {
                return false;
            }
        }
        return groups == 4 && digits > 0;
    }

    /** Only hex digits, colons and dots, with at least one colon. */
    private static boolean isColonLiteral(String name) {
        boolean colon = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == ':') {
                colon = true;
            } else if (!(c == '.' || c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) {
                return false;
            }
        }
        return colon;
    }
}
