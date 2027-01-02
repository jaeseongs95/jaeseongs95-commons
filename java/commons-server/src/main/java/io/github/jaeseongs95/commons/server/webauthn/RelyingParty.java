// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.webauthn;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The site passkeys are bound to: the host name of the relying party (the {@code rpId} of WebAuthn) and the origins a browser may show, as the address bar writes them.
 *
 * @param id the host name
 * @param origins the allowed origins
 */
public record RelyingParty(String id, Set<String> origins) {
    /**
     * The names of the settings of the application, which the messages of {@link #of} show.
     *
     * @param id the setting of the host name
     * @param allowedHosts the setting of the host names the server answers to
     * @param origins the setting of the origins
     */
    public record SettingNames(String id, String allowedHosts, String origins) {
        /**
         * Checks the values.
         *
         * @throws NullPointerException when one is null
         */
        public SettingNames {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(allowedHosts, "allowedHosts");
            Objects.requireNonNull(origins, "origins");
        }
    }

    private static final String LOOPBACK = "localhost";
    private static final Set<String> LOOPBACK_NAMES = Set.of(LOOPBACK, "127.0.0.1", "::1", "[::1]");

    /**
     * Copies the origins.
     *
     * @throws NullPointerException when a value is null
     */
    public RelyingParty {
        Objects.requireNonNull(id, "id");
        origins = Set.copyOf(origins);
    }

    /**
     * Decides the relying party from settings and checks it. Without an id it is the one host of {@code allowedHosts} that is no loopback name, or {@code localhost} when there is none. Without
     * origins it is {@code https://<id>}, or {@code http://localhost:<port>} for {@code localhost}. An origin must use {@code https} (only {@code localhost} may use {@code http}), be scheme, host and
     * port only, and have the id or a name below it as its host.
     *
     * @param id the configured host name, or null or blank to derive it
     * @param allowedHosts the host names the server answers to
     * @param origins the configured origins, or empty to derive the one
     * @param port the port of the server, for the origin of {@code localhost}
     * @param names the names of the settings
     * @return the relying party
     * @throws IllegalArgumentException when a setting is an address, several public hosts leave the id open, or an origin breaks a rule; the message names the setting
     * @throws NullPointerException when {@code allowedHosts}, {@code origins} or {@code names} is null
     */
    public static RelyingParty of(@Nullable String id, List<String> allowedHosts, List<String> origins, int port, SettingNames names) {
        Objects.requireNonNull(names, "names");
        String host = id == null || id.isBlank() ? derived(allowedHosts, names) : configured(id, names);
        Set<String> allowed = new LinkedHashSet<>();
        if (origins.isEmpty()) {
            // A browser treats the loopback host as a secure context, so its origin is plain HTTP on the port of the server.
            allowed.add(LOOPBACK.equals(host)
                    ? UriComponentsBuilder.newInstance().scheme("http").host(LOOPBACK).port(port).build().toUriString()
                    : UriComponentsBuilder.newInstance().scheme("https").host(host).build().toUriString());
        } else {
            origins.forEach(origin -> allowed.add(origin.strip()));
        }
        allowed.forEach(origin -> check(origin, host, names));
        return new RelyingParty(host, allowed);
    }

    private static String configured(String id, SettingNames names) {
        String host = id.strip().toLowerCase(Locale.ROOT);
        if (host.contains(":") || host.chars().allMatch(c -> Character.isDigit(c) || c == '.')) {
            throw new IllegalArgumentException(names.id() + " must be a host name, never an address");
        }
        return host;
    }

    private static String derived(List<String> allowedHosts, SettingNames names) {
        List<String> hosts = allowedHosts.stream().map(host -> host.strip().toLowerCase(Locale.ROOT)).filter(host -> !LOOPBACK_NAMES.contains(host)).distinct().toList();
        if (hosts.size() > 1) {
            throw new IllegalArgumentException(names.id() + " must be set: " + names.allowedHosts() + " names several public hosts and a passkey belongs to one");
        }
        return hosts.isEmpty() ? LOOPBACK : hosts.getFirst();
    }

    private static void check(String origin, String id, SettingNames names) {
        URI uri;
        try {
            uri = new URI(origin);
        } catch (URISyntaxException notAnOrigin) {
            throw new IllegalArgumentException(names.origins() + ": " + origin + " is not an origin", notAnOrigin);
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        boolean secure = "https".equals(uri.getScheme());
        boolean plainLoopback = "http".equals(uri.getScheme()) && LOOPBACK.equals(host);
        if (!secure && !plainLoopback) {
            throw new IllegalArgumentException(names.origins() + ": " + origin + " must use https (only localhost may use http)");
        }
        if (uri.getPath() != null && !uri.getPath().isEmpty() || uri.getQuery() != null || uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException(names.origins() + ": " + origin + " must be scheme, host and port only");
        }
        if (!host.equals(id) && !host.endsWith("." + id)) {
            throw new IllegalArgumentException(names.origins() + ": the host of " + origin + " is not " + names.id() + " or a name below it");
        }
    }
}
