// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * The URI rules of an OAuth 2.1 authorization server: the canonical form of its own and of its resources' addresses (RFC 8414, RFC 8707, RFC 9728), which redirect URIs a
 * client may register (RFC 7591) and which redirect URI of a request matches a registered one (RFC 8252). An address is refused, never shortened or repaired: a value with
 * invisible characters at an edge loses them only where a method says that it returns the canonical form, and a character that a text of one line may not hold refuses it
 * everywhere. Which scopes a server has, how a client name is limited and how a refusal is worded are the caller's.
 *
 * <p>An instance holds the two length limits of the redirect URIs; the rules that have no limit are static.
 *
 * @param maxLength the most {@code char} units a redirect URI may have
 * @param maxWildcardSegmentLength the most {@code char} units of the one path segment that a registered trailing wildcard takes
 */
public record RedirectUris(int maxLength, int maxWildcardSegmentLength) {
    private static final Set<String> LOOPBACK_HOSTS = Set.of("127.0.0.1", "[::1]", "::1", "localhost");
    private static final Set<String> LOOPBACK_IP_LITERALS = Set.of("127.0.0.1", "[::1]");
    private static final int MAX_HOST_NAME_LENGTH = 253;
    private static final Pattern HOST_LABEL = Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");
    private static final Pattern DOT = Pattern.compile("\\.");
    private static final Pattern WILDCARD_SEGMENT = Pattern.compile("[A-Za-z0-9._-]+");

    /**
     * Checks the limits.
     *
     * @throws IllegalArgumentException when a limit is less than 1
     */
    public RedirectUris {
        if (maxLength < 1 || maxWildcardSegmentLength < 1) {
            throw new IllegalArgumentException("the length limits must be positive");
        }
    }

    /**
     * The canonical form of an absolute resource or endpoint URI: scheme and host in lower case, the default port left out, no trailing slash. It has no user information,
     * query or fragment. The scheme is {@code https}; plain {@code http} is taken for a loopback host only ({@link WebAddress#isLoopback}), as RFC 8414 section 2 requires TLS
     * for an issuer.
     *
     * @param raw the address, or {@code null}
     * @return the canonical form, empty when the address is malformed or not allowed
     */
    public static Optional<String> canonicalHttpUri(@Nullable String raw) {
        // a blank or refused address is the empty text, which parses as a URI without a scheme
        URI parsed = parse(oneLine(raw)).orElse(null);
        if (parsed == null || parsed.getScheme() == null || parsed.getHost() == null || parsed.getRawUserInfo() != null
                || parsed.getRawQuery() != null || parsed.getRawFragment() != null) {
            return Optional.empty();
        }
        String scheme = parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return Optional.empty();
        }
        String host = parsed.getHost().toLowerCase(Locale.ROOT);
        if ("http".equals(scheme) && !WebAddress.isLoopback(host)) {
            return Optional.empty();
        }
        int port = parsed.getPort();
        boolean defaultPort = port < 0 || "http".equals(scheme) && port == 80 || "https".equals(scheme) && port == 443;
        return Optional.of(scheme + "://" + host + (defaultPort ? "" : ":" + port) + withoutTrailingSlashes(parsed.getRawPath()));
    }

    /**
     * The origin ({@code scheme://host}, with the port when it is not the default one) of an address that {@link #canonicalHttpUri} takes.
     *
     * @param raw the address, or {@code null}
     * @return the origin, empty when the address is not taken
     */
    public static Optional<String> originOf(@Nullable String raw) {
        return canonicalHttpUri(raw).map(URI::create)
                .map(uri -> uri.getScheme() + "://" + uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : ""));
    }

    /**
     * A concrete redirect URI, as it is: an absolute {@code https} URI, or an {@code http} URI of {@code 127.0.0.1}, {@code [::1]} or {@code localhost}, without user
     * information, fragment or {@code *}, without invisible edges and no longer than {@link #maxLength()}.
     *
     * @param raw the URI, or {@code null}
     * @return the URI, empty when it is not allowed
     */
    public Optional<String> validateRedirectUri(@Nullable String raw) {
        if (!isWhole(raw) || raw.indexOf('*') >= 0) {
            return Optional.empty();
        }
        URI parsed = parse(raw).orElse(null);
        if (parsed == null || parsed.getScheme() == null || parsed.getHost() == null || parsed.getRawUserInfo() != null || parsed.getRawFragment() != null) {
            return Optional.empty();
        }
        String scheme = parsed.getScheme().toLowerCase(Locale.ROOT);
        boolean allowed = "https".equals(scheme) || "http".equals(scheme) && LOOPBACK_HOSTS.contains(parsed.getHost().toLowerCase(Locale.ROOT));
        return allowed ? Optional.of(raw) : Optional.empty();
    }

    /**
     * A redirect URI that a person registers for a client: what {@link #validateRedirectUri} takes, or an {@code https} URI that ends in one wildcard segment
     * ({@code https://<host>/<prefix>/*}) behind at least one fixed, non-empty segment, without user information, query or fragment.
     *
     * @param raw the URI, or {@code null}
     * @return the URI, empty when it is not allowed
     */
    public Optional<String> validateManualRedirectUri(@Nullable String raw) {
        if (!isWhole(raw)) {
            return Optional.empty();
        }
        int star = raw.indexOf('*');
        if (star < 0) {
            return validateRedirectUri(raw);
        }
        if (!raw.endsWith("/*") || star != raw.length() - 1) {
            return Optional.empty();
        }
        URI parsed = parse(raw.substring(0, raw.length() - 1)).orElse(null);
        if (parsed == null || parsed.getScheme() == null || !"https".equalsIgnoreCase(parsed.getScheme()) || parsed.getHost() == null
                || parsed.getRawUserInfo() != null || parsed.getRawQuery() != null || parsed.getRawFragment() != null
                || isNoWildcardPrefix(parsed.getRawPath()) || isNoWildcardPrefix(parsed.getPath())) {
            return Optional.empty();
        }
        return Optional.of(raw);
    }

    /**
     * Whether the redirect URI of an authorization request matches a registered one. The requested URI is a concrete redirect URI and matches when it is the registered text,
     * when it fills the wildcard segment of a registered one with one safe segment on the same host and port, or when both are {@code http} URIs of the same loopback IP
     * literal with the same path and query, on any port (RFC 8252 section 7.3).
     *
     * @param registered the registered URI, or {@code null}
     * @param requested the URI of the request, or {@code null}
     * @return {@code true} if they match
     */
    public boolean redirectUriMatches(@Nullable String registered, @Nullable String requested) {
        if (registered == null || requested == null || validateRedirectUri(requested).isEmpty()) {
            return false;
        }
        if (registered.equals(requested)) {
            return true;
        }
        if (registered.indexOf('*') >= 0) {
            return validateManualRedirectUri(registered).isPresent() && fillsWildcard(registered, requested);
        }
        URI left = loopbackIpRedirect(registered).orElse(null);
        URI right = loopbackIpRedirect(requested).orElse(null);
        return left != null && right != null && left.getHost().equalsIgnoreCase(right.getHost())
                && Objects.equals(left.getRawPath(), right.getRawPath()) && Objects.equals(left.getRawQuery(), right.getRawQuery());
    }

    /**
     * Whether the text is a concrete redirect URI whose host is this machine ({@code 127.0.0.1}, {@code [::1]} or {@code localhost}).
     *
     * @param raw the URI, or {@code null}
     * @return {@code true} if it is one
     */
    public boolean isLoopbackRedirectUri(@Nullable String raw) {
        return validateRedirectUri(raw).filter(uri -> LOOPBACK_HOSTS.contains(hostOf(uri))).isPresent();
    }

    /**
     * Whether a client that registers itself may have the redirect URI: a loopback one always, another {@code https} one only when its host, in lower case, is one of the
     * allowed hosts.
     *
     * @param raw the URI, or {@code null}
     * @param allowedHttpsHosts the allowed hosts in lower case ({@link #validateRedirectHost}); empty allows loopback URIs only
     * @return {@code true} if it is allowed
     * @throws NullPointerException when {@code allowedHttpsHosts} is {@code null}
     */
    public boolean isAllowedDcrRedirectUri(@Nullable String raw, Collection<String> allowedHttpsHosts) {
        Objects.requireNonNull(allowedHttpsHosts, "allowedHttpsHosts");
        return validateRedirectUri(raw).filter(uri -> LOOPBACK_HOSTS.contains(hostOf(uri)) || allowedHttpsHosts.contains(hostOf(uri))).isPresent();
    }

    /**
     * An exact host name for the list of the hosts of redirect URIs (no scheme, port, path, wildcard or white space inside), in lower case: labels of ASCII letters, digits
     * and inner hyphens, at most 63 characters each and 253 in all (RFC 1123).
     *
     * @param raw the host name, or {@code null}
     * @return the name in lower case, empty when it is none
     */
    public static Optional<String> validateRedirectHost(@Nullable String raw) {
        String host = oneLine(raw).toLowerCase(Locale.ROOT);
        if (host.length() > MAX_HOST_NAME_LENGTH) {
            return Optional.empty();
        }
        for (String label : DOT.split(host, -1)) {
            if (!HOST_LABEL.matcher(label).matches()) {
                return Optional.empty();
            }
        }
        return Optional.of(host);
    }

    /**
     * The host of a redirect URI in lower case, to show it where a person consents.
     *
     * @param redirectUri the URI, or {@code null}
     * @return the host, empty when the text is no URI with a host
     */
    public static String extractRedirectHost(@Nullable String redirectUri) {
        return parse(oneLine(redirectUri)).map(URI::getHost).map(host -> host.toLowerCase(Locale.ROOT)).orElse("");
    }

    /** Whether a redirect URI is there, within the length and free of invisible edges and of characters that a line may not hold. */
    private boolean isWhole(@Nullable String raw) {
        return raw != null && VisibleText.hasVisibleGlyph(raw) && raw.length() <= maxLength && raw.equals(oneLine(raw));
    }

    private boolean fillsWildcard(String registered, String requested) {
        URI pattern = URI.create(registered.substring(0, registered.length() - 1));
        URI uri = URI.create(requested);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !pattern.getHost().equalsIgnoreCase(uri.getHost())
                || httpsPort(pattern) != httpsPort(uri) || uri.getRawQuery() != null) {
            return false;
        }
        String prefix = pattern.getRawPath();
        String path = uri.getRawPath();
        if (!path.startsWith(prefix)) {
            return false;
        }
        String segment = path.substring(prefix.length());
        return segment.length() <= maxWildcardSegmentLength && !".".equals(segment) && !"..".equals(segment) && WILDCARD_SEGMENT.matcher(segment).matches();
    }

    private Optional<URI> loopbackIpRedirect(String raw) {
        return validateRedirectUri(raw).map(URI::create)
                .filter(uri -> "http".equalsIgnoreCase(uri.getScheme()) && LOOPBACK_IP_LITERALS.contains(uri.getHost().toLowerCase(Locale.ROOT)));
    }

    private static String hostOf(String validUri) {
        return URI.create(validUri).getHost().toLowerCase(Locale.ROOT);
    }

    private static int httpsPort(URI uri) {
        return uri.getPort() < 0 ? 443 : uri.getPort();
    }

    private static boolean isNoWildcardPrefix(String path) {
        if (path.length() <= 1 || path.contains("//")) {
            return true;
        }
        for (String segment : path.substring(1, path.length() - 1).split("/", -1)) {
            if (".".equals(segment) || "..".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private static Optional<URI> parse(String text) {
        try {
            return Optional.of(new URI(text));
        } catch (URISyntaxException invalid) {
            return Optional.empty();
        }
    }

    private static String withoutTrailingSlashes(@Nullable String rawPath) {
        if (rawPath == null) {
            return "";
        }
        int end = rawPath.length();
        while (end > 0 && rawPath.charAt(end - 1) == '/') {
            end--;
        }
        return rawPath.substring(0, end);
    }

    /**
     * The address without its invisible edges; empty when it is blank or holds a character that a text of one line may not hold, which is refused at an edge too and never
     * trimmed away.
     */
    private static String oneLine(@Nullable String raw) {
        String value = VisibleText.token(raw);
        return VisibleText.firstDisallowed(value, false) < 0 ? value : "";
    }
}
