// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.RSAKey;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.VisibleText;
import io.github.jaeseongs95.commons.http.PinnedHttpGet;
import io.github.jaeseongs95.commons.http.PublicAddresses;

/**
 * The public keys of OpenID Connect issuers, read from their discovery documents and key sets. Only an {@code https} issuer is asked; its host is looked up once, every address must
 * be a public one unless the caller allows others, and both requests go to exactly those addresses, so that a second answer of the DNS is never used. The document must name the
 * issuer it was asked for, character for character. Only RSA keys of at least 2048 bits and P-256 keys that are meant for signatures are taken.
 *
 * <p>Keys are cached by issuer for as long as {@code Cache-Control} says, within the limits. A token that names a key that is not cached makes the keys be read again, but not within
 * the cooldown of the last read. Calls that miss the same issuer at once read it once. A read that fails is not cached.
 */
public final class RemoteJwks {

    private static final int OK = 200;
    private static final int HTTPS_PORT = 443;
    private static final int MIN_RSA_BITS = 2048;
    private static final BigInteger MIN_RSA_EXPONENT = BigInteger.valueOf(3);

    /**
     * The limits of the requests and of the cache.
     *
     * @param requestTime how long one request may take
     * @param maxResponseBytes the largest document that is taken
     * @param maxTtl the longest that keys are kept, and how long they are kept when the issuer does not say
     * @param briefTtl how long keys are kept that the issuer says not to store
     * @param kidMissCooldown how long after a read a missing {@code kid} does not make the keys be read again
     * @param maxIssuers the most issuers that are cached
     */
    public record Limits(Duration requestTime, int maxResponseBytes, Duration maxTtl, Duration briefTtl, Duration kidMissCooldown, int maxIssuers) {
        /** Refuses values that no cache can work with. */
        public Limits {
            if (requestTime.isNegative() || requestTime.isZero() || maxTtl.isNegative() || maxTtl.isZero() || briefTtl.isNegative() || briefTtl.isZero()
                    || kidMissCooldown.isNegative()) {
                throw new IllegalArgumentException("the times must be positive and the cooldown not negative");
            }
            if (maxResponseBytes < 1 || maxIssuers < 1) {
                throw new IllegalArgumentException("maxResponseBytes and maxIssuers must be positive");
            }
        }
    }

    /** Looks up a host; {@code InetAddress::getAllByName} does. */
    @FunctionalInterface
    public interface HostResolver {
        /**
         * The addresses of a host.
         *
         * @param host the host
         * @return its addresses
         * @throws UnknownHostException when it has none
         */
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /** One request to addresses that were checked; a {@link PinnedHttpGet} does ({@code pinned::get}). */
    @FunctionalInterface
    public interface Transport {
        /**
         * Reads an address without following a redirect.
         *
         * @param uri the address
         * @param checked the only addresses to connect to
         * @param headers the headers of the request
         * @param timeout the time of the exchange
         * @param maxBytes the largest body
         * @return the answer
         * @throws IOException when the exchange fails or the body is too large
         */
        PinnedHttpGet.Response get(URI uri, List<InetAddress> checked, Map<String, String> headers, Duration timeout, int maxBytes) throws IOException;
    }

    private final Limits limits;
    private final boolean requireSameHost;
    private final HostResolver resolver;
    private final Transport transport;
    private final Clock clock;
    private final Map<CacheKey, CachedKeys> cache = new ConcurrentHashMap<>();
    private final Map<CacheKey, FetchLock> fetches = new ConcurrentHashMap<>();

    /**
     * The keys of issuers.
     *
     * @param limits the limits
     * @param requireSameHost whether the key set must be on the host and port of the issuer
     * @param resolver looks the hosts up
     * @param transport makes the requests
     * @param clock tells the age of cached keys
     */
    public RemoteJwks(Limits limits, boolean requireSameHost, HostResolver resolver, Transport transport, Clock clock) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.requireSameHost = requireSameHost;
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the keys of an issuer. Which issuers may be asked at all is the caller's to decide before it calls.
     *
     * @param issuer the issuer, as the token names it
     * @param keyId the {@code kid} of the token, or null
     * @param allowPrivateAddresses whether the issuer may be on an address that is not public; keys read so are cached apart
     * @return every usable key of the issuer, never none
     * @throws JwksException when the keys cannot be had
     */
    public List<VerificationKey> keys(@Nullable String issuer, @Nullable String keyId, boolean allowPrivateAddresses) {
        if (issuer == null || issuer.isBlank()) {
            throw new JwksException("there is no issuer");
        }
        CacheKey key = new CacheKey(issuer, allowPrivateAddresses);
        List<VerificationKey> cached = usable(cache.get(key), keyId, clock.instant());
        if (cached != null) {
            return cached;
        }
        FetchLock lock = join(key);
        try {
            synchronized (lock) {
                Instant now = clock.instant();
                List<VerificationKey> fetched = usable(cache.get(key), keyId, now);
                if (fetched != null) {
                    return fetched;
                }
                CachedKeys loaded = fetch(issuer, allowPrivateAddresses, now);
                store(key, loaded);
                return loaded.keys();
            }
        } finally {
            leave(key);
        }
    }

    private record CacheKey(String issuer, boolean allowPrivateAddresses) {
    }

    private record CachedKeys(List<VerificationKey> keys, Instant fetchedAt, Instant expiresAt) {
        boolean has(@Nullable String keyId) {
            if (keyId == null || keyId.isBlank()) {
                return !keys.isEmpty();
            }
            return keys.stream().anyMatch(key -> keyId.equals(key.keyId()));
        }
    }

    /** The lock of one issuer, which leaves the map when no call uses it. */
    private static final class FetchLock {
        private int calls;
    }

    private FetchLock join(CacheKey key) {
        return fetches.compute(key, (_, current) -> {
            FetchLock lock = current == null ? new FetchLock() : current;
            lock.calls++;
            return lock;
        });
    }

    private void leave(CacheKey key) {
        fetches.computeIfPresent(key, (_, lock) -> {
            lock.calls--;
            return lock.calls == 0 ? null : lock;
        });
    }

    int fetchesInProgress() {
        return fetches.size();
    }

    int cachedIssuers() {
        return cache.size();
    }

    private @Nullable List<VerificationKey> usable(@Nullable CachedKeys cached, @Nullable String keyId, Instant now) {
        if (cached == null || !cached.expiresAt().isAfter(now)) {
            return null;
        }
        return cached.has(keyId) || cached.fetchedAt().plus(limits.kidMissCooldown()).isAfter(now) ? cached.keys() : null;
    }

    /** A new issuer in a full cache drops the ended entries and then, still full, the one read longest ago. One call stores at a time. */
    private void store(CacheKey key, CachedKeys loaded) {
        synchronized (cache) {
            if (cache.size() >= limits.maxIssuers() && !cache.containsKey(key)) {
                Instant now = clock.instant();
                cache.values().removeIf(cached -> !cached.expiresAt().isAfter(now));
                if (cache.size() >= limits.maxIssuers()) {
                    Comparator<Map.Entry<CacheKey, CachedKeys>> byRead = Comparator.comparing(entry -> entry.getValue().fetchedAt());
                    cache.entrySet().stream().min(byRead).map(Map.Entry::getKey).ifPresent(cache::remove);
                }
            }
            cache.put(key, loaded);
        }
    }

    private CachedKeys fetch(String issuer, boolean allowPrivateAddresses, Instant now) {
        URI issuerUri = httpsUri(issuer);
        List<InetAddress> addresses = checkedAddresses(issuerUri.getHost(), allowPrivateAddresses);
        String base = issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer;
        Map<String, Object> discovery = object(get(httpsUri(base + "/.well-known/openid-configuration"), addresses));
        // OpenID Connect Discovery 1.0, 4.3: the document names exactly the issuer it was asked for
        if (!issuer.equals(discovery.get("issuer"))) {
            throw new JwksException("the discovery document names another issuer");
        }
        if (!(discovery.get("jwks_uri") instanceof String jwksAddress)) {
            throw new JwksException("the discovery document has no jwks_uri");
        }
        URI jwksUri = httpsUri(VisibleText.stripEdges(jwksAddress));
        if (requireSameHost && !sameHost(issuerUri, jwksUri)) {
            throw new JwksException("the key set is on another host than the issuer");
        }
        PinnedHttpGet.Response answer = get(jwksUri, addresses);
        if (!(object(answer).get("keys") instanceof List<?> entries)) {
            throw new JwksException("the key set has no keys");
        }
        List<VerificationKey> keys = new ArrayList<>();
        for (Object entry : entries) {
            VerificationKey key = entry instanceof Map<?, ?> members ? key(members) : null;
            if (key != null) {
                keys.add(key);
            }
        }
        if (keys.isEmpty()) {
            throw new JwksException("the key set has no usable key");
        }
        return new CachedKeys(List.copyOf(keys), now, now.plus(ttl(answer.headers())));
    }

    private PinnedHttpGet.Response get(URI uri, List<InetAddress> addresses) {
        try {
            PinnedHttpGet.Response answer = transport.get(uri, addresses, Map.of("Accept", "application/json"), limits.requestTime(), limits.maxResponseBytes());
            if (answer.status() != OK) {
                throw new JwksException("the issuer answered " + answer.status());
            }
            return answer;
        } catch (IOException failure) {
            throw new JwksException("the keys of the issuer could not be read from " + uri.getHost(), failure);
        }
    }

    private static Map<String, Object> object(PinnedHttpGet.Response answer) {
        return JsonObjects.read(answer.body()).orElseThrow(() -> new JwksException("a document of the issuer is no JSON object"));
    }

    private static URI httpsUri(String text) {
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException invalid) {
            throw new JwksException("an address of the issuer is no URI", invalid);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new JwksException("an address of the issuer is not a plain https address");
        }
        return uri;
    }

    private static boolean sameHost(URI issuer, URI jwks) {
        int issuerPort = issuer.getPort() == -1 ? HTTPS_PORT : issuer.getPort();
        int jwksPort = jwks.getPort() == -1 ? HTTPS_PORT : jwks.getPort();
        return issuer.getHost().equalsIgnoreCase(jwks.getHost()) && issuerPort == jwksPort;
    }

    private List<InetAddress> checkedAddresses(String host, boolean allowPrivateAddresses) {
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException unknown) {
            throw new JwksException("the host of the issuer is unknown", unknown);
        }
        if (addresses.length == 0) {
            throw new JwksException("the host of the issuer has no address");
        }
        for (InetAddress address : addresses) {
            if (!allowPrivateAddresses && !PublicAddresses.isPublic(address)) {
                throw new JwksException("the host " + host + " resolves to an address that is not public");
            }
        }
        return List.of(addresses);
    }

    private Duration ttl(Map<String, List<String>> headers) {
        List<String> values = headers.get("Cache-Control");
        if (values == null) {
            return limits.maxTtl();
        }
        String control = String.join(",", values).toLowerCase(Locale.ROOT);
        if (control.contains("no-store") || control.contains("no-cache")) {
            return limits.briefTtl();
        }
        for (String part : control.split(",")) {
            String directive = VisibleText.stripEdges(part);
            if (directive.startsWith("max-age=")) {
                try {
                    long seconds = Long.parseLong(VisibleText.stripEdges(directive.substring("max-age=".length())));
                    if (seconds <= 0) {
                        return limits.briefTtl();
                    }
                    return Duration.ofSeconds(Math.min(seconds, limits.maxTtl().toSeconds()));
                } catch (NumberFormatException unreadable) {
                    return limits.maxTtl();
                }
            }
        }
        return limits.maxTtl();
    }

    /** The key of one entry of a key set, or null when it is not a key that verifies signatures here. */
    private static @Nullable VerificationKey key(Map<?, ?> members) {
        Object use = members.get("use");
        if (use != null && !"sig".equals(use)) {
            return null;
        }
        PublicKey key = publicKey(members);
        return key == null ? null : new VerificationKey(text(members, "kid"), text(members, "alg"), key);
    }

    private static @Nullable String text(Map<?, ?> members, String name) {
        return members.get(name) instanceof String value ? value : null;
    }

    private static @Nullable PublicKey publicKey(Map<?, ?> members) {
        String type = text(members, "kty");
        boolean rsa = "RSA".equals(type);
        if (!rsa && !("EC".equals(type) && "P-256".equals(members.get("crv")))) {
            return null;
        }
        // only the members of the key itself are read: certificates and other members of an entry do not decide
        Map<String, Object> parts = new LinkedHashMap<>();
        for (String name : rsa ? List.of("kty", "n", "e") : List.of("kty", "crv", "x", "y")) {
            String value = text(members, name);
            if (value == null) {
                return null;
            }
            parts.put(name, value);
        }
        try {
            if (!rsa) {
                return ECKey.parse(parts).toECPublicKey();
            }
            RSAPublicKey key = RSAKey.parse(parts).toRSAPublicKey();
            return key.getModulus().bitLength() < MIN_RSA_BITS || key.getPublicExponent().compareTo(MIN_RSA_EXPONENT) < 0 ? null : key;
        } catch (ParseException | JOSEException | IllegalArgumentException | IllegalStateException invalid) {
            return null;
        }
    }
}
