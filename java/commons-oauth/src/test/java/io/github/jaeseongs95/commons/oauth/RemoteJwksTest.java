// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.http.PinnedHttpGet;
import io.github.jaeseongs95.commons.test.Awaiting;
import io.github.jaeseongs95.commons.test.MutableClock;
import io.github.jaeseongs95.commons.test.TlsStandIn;

/** The keys of an issuer: which addresses are asked, which documents and keys are taken, and what is cached for how long. */
@VeridgerKind("UNIT")
class RemoteJwksTest {

    private static final Instant START = Instant.parse("2030-01-01T00:00:00Z");
    private static final Duration PATIENCE = Duration.ofSeconds(30);
    private static final RemoteJwks.Limits LIMITS = new RemoteJwks.Limits(Duration.ofSeconds(5), 256 * 1024, Duration.ofHours(1), Duration.ofSeconds(60),
            Duration.ofSeconds(30), 256);
    private static final String RSA_JWK = SignedTokens.rsaJwk("rsa-k1", (RSAPublicKey) SignedTokens.RSA.getPublic());
    private static final String EC_JWK = SignedTokens.ecJwk((ECPublicKey) SignedTokens.EC.getPublic());

    private static PinnedHttpGet.Response answer(int status, String body, @Nullable String cacheControl) {
        Map<String, List<String>> headers = cacheControl == null ? Map.of() : Map.of("Cache-Control", List.of(cacheControl));
        return new PinnedHttpGet.Response(status, body.getBytes(StandardCharsets.UTF_8), headers);
    }

    private static String discovery(String issuer, String jwks) {
        return "{\"issuer\":\"" + issuer + "\",\"jwks_uri\":\"" + jwks + "\"}";
    }

    private static boolean isDiscovery(URI uri) {
        return uri.getPath().endsWith("openid-configuration");
    }

    private static RemoteJwks.Transport documents(String discovery, String jwks) {
        return (uri, _, _, _, _) -> answer(200, isDiscovery(uri) ? discovery : jwks, null);
    }

    /** Every host has a discovery document of its own and the key set of the RSA key. */
    private static RemoteJwks.Transport anyIssuer(AtomicInteger reads, AtomicReference<String> control) {
        return (uri, _, _, _, _) -> {
            if (isDiscovery(uri)) {
                return answer(200, discovery("https://" + uri.getHost(), "https://" + uri.getHost() + "/jwks"), null);
            }
            reads.incrementAndGet();
            return answer(200, "{\"keys\":[" + RSA_JWK + "]}", control.get());
        };
    }

    private static RemoteJwks.HostResolver publicDns() {
        return host -> new InetAddress[] {InetAddress.getByAddress(host, new byte[] {93, (byte) 184, (byte) 216, 34})};
    }

    private static RemoteJwks jwks(Clock clock, RemoteJwks.Transport transport, RemoteJwks.HostResolver resolver) {
        return new RemoteJwks(LIMITS, true, resolver, transport, clock);
    }

    private static RemoteJwks jwks(RemoteJwks.Transport transport) {
        return jwks(Clock.fixed(START, java.time.ZoneOffset.UTC), transport, publicDns());
    }

    private static void assertRefused(RemoteJwks source, @Nullable String issuer) {
        assertThatThrownBy(() -> source.keys(issuer, "k1", false)).as(String.valueOf(issuer)).isInstanceOf(JwksException.class);
    }

    // TODO-CASE An issuer that is not a plain https address is refused before any request, and so is a jwks_uri that is not.
    @Test
    void refusesAddressesThatAreNotPlainHttps() {
        String good = "{\"keys\":[" + RSA_JWK + "]}";
        AtomicInteger requests = new AtomicInteger();
        RemoteJwks.Transport documents = documents(discovery("https://idp.example", "https://idp.example/jwks"), good);
        RemoteJwks source = jwks((uri, addresses, headers, timeout, max) -> {
            requests.incrementAndGet();
            return documents.get(uri, addresses, headers, timeout, max);
        });
        for (String issuer : List.of("http://idp.example", "https://[::bad", "https:///no-host", "https://user:pass@idp.example", "https://idp.example?q=1",
                "https://idp.example#frag", "   ")) {
            assertRefused(source, issuer);
        }
        assertRefused(source, null);
        assertThat(requests).hasValue(0);
        assertThat(source.keys("https://idp.example", "k1", false)).hasSize(1);

        for (String address : List.of("http://idp.example/jwks", "https://user:pass@idp.example/jwks", "https://idp.example/jwks?q=1",
                "https://idp.example/jwks#frag")) {
            assertRefused(jwks(documents(discovery("https://idp.example", address), good)), "https://idp.example");
        }
    }

    // TODO-CASE An unknown host, no address and a private address are refused, unless private addresses are allowed, which is cached apart.
    @Test
    void refusesAddressesThatAreNotPublic() {
        RemoteJwks.Transport good = documents(discovery("https://priv.example", "https://priv.example/jwks"), "{\"keys\":[" + RSA_JWK + "]}");
        Clock clock = Clock.fixed(START, java.time.ZoneOffset.UTC);

        assertThatThrownBy(() -> jwks(clock, good, host -> {
            throw new UnknownHostException(host);
        }).keys("https://priv.example", "rsa-k1", false)).isInstanceOf(JwksException.class).hasCauseInstanceOf(UnknownHostException.class);
        assertRefused(jwks(clock, good, _ -> new InetAddress[0]), "https://priv.example");

        RemoteJwks privately = jwks(clock, good, _ -> new InetAddress[] {InetAddress.getByAddress(new byte[] {10, 1, 2, 3})});
        assertRefused(privately, "https://priv.example");
        assertThat(privately.keys("https://priv.example", "rsa-k1", true)).hasSize(1);
        assertRefused(privately, "https://priv.example");
    }

    // TODO-CASE A status other than 200, a failed request, broken, doubled or non-UTF-8 JSON and a wrong discovery document are refused.
    @Test
    void refusesBadDocuments() {
        String discovery = discovery("https://idp.example", "https://idp.example/jwks");
        String keys = "{\"keys\":[" + RSA_JWK + "]}";
        assertRefused(jwks((uri, _, _, _, _) -> answer(302, isDiscovery(uri) ? discovery : keys, null)), "https://idp.example");
        assertThatThrownBy(() -> jwks((_, _, _, _, _) -> {
            throw new IOException("connection reset");
        }).keys("https://idp.example", "k1", false)).isInstanceOf(JwksException.class).hasCauseInstanceOf(IOException.class);
        // a discovery document that is right in everything but one byte that is not UTF-8
        byte[] latin1 = discovery.replace("{", "{\"name\":\"é\",").getBytes(StandardCharsets.ISO_8859_1);
        assertRefused(jwks((uri, _, _, _, _) -> isDiscovery(uri) ? new PinnedHttpGet.Response(200, latin1, Map.of()) : answer(200, keys, null)),
                "https://idp.example");
        List<String> wrong = List.of("", "   ", "{not-json", "null", "[]", "{\"issuer\":\"https://idp.example\"}",
                discovery("https://idp.example", "   "), discovery("https://other.example", "https://idp.example/jwks"),
                "{\"jwks_uri\":\"https://idp.example/jwks\"}", discovery(" ", "https://idp.example/jwks"),
                discovery("https://idp.example/", "https://idp.example/jwks"), discovery("https://idp.example", "https://evil.example/jwks"),
                discovery("https://idp.example", "https://idp.example:8443/jwks"),
                discovery.replace("{", "{\"issuer\":\"https://idp.example\","));
        for (String document : wrong) {
            assertRefused(jwks(documents(document, keys)), "https://idp.example");
        }
        for (String set : List.of("null", "{}", "{\"keys\":[]}", "{\"keys\":{}}", "{\"keys\":[],\"keys\":[" + RSA_JWK + "]}")) {
            assertRefused(jwks(documents(discovery, set)), "https://idp.example");
        }
    }

    // TODO-CASE A key set on another host is taken only when the same host is not required.
    @Test
    void theSameHostIsTheCallersChoice() {
        RemoteJwks.Transport elsewhere = documents(discovery("https://idp.example", "https://keys.example/jwks"), "{\"keys\":[" + RSA_JWK + "]}");
        RemoteJwks anywhere = new RemoteJwks(LIMITS, false, publicDns(), elsewhere, Clock.fixed(START, java.time.ZoneOffset.UTC));
        assertThat(anywhere.keys("https://idp.example", "rsa-k1", false)).hasSize(1);
        assertRefused(jwks(elsewhere), "https://idp.example");
    }

    // TODO-CASE Weak, unusable and encryption keys are left out, RSA and P-256 signature keys are taken, and none left is a refusal.
    @Test
    void takesOnlyUsableSignatureKeys() {
        var weak = (RSAPublicKey) SignedTokens.rsa(1024).getPublic();
        String unusable = "null,7,{\"kty\":\"RSA\",\"use\":\"enc\"}," + SignedTokens.rsaJwk("weak", weak) + ",{\"kty\":\"RSA\",\"kid\":\"e1\",\"n\":\""
                + SignedTokens.unsigned(BigInteger.ONE.shiftLeft(2048).add(BigInteger.ONE)) + "\",\"e\":\"Ag\"},"
                + "{\"kty\":\"RSA\",\"kid\":\"bad-n\",\"n\":\"***\",\"e\":\"AQAB\"},{\"kty\":\"RSA\",\"kid\":\"no-e\",\"n\":\"abc\"},"
                + "{\"kty\":\"EC\",\"crv\":\"P-384\",\"x\":\"a\",\"y\":\"b\"},{\"kty\":\"EC\",\"crv\":\"P-256\",\"x\":\"a\"},"
                + "{\"kty\":\"EC\",\"crv\":\"P-256\",\"x\":\"AQ\",\"y\":\"AQ\"},{\"kty\":\"oct\",\"kid\":\"sym\"}";
        String discovery = discovery("https://idp.example:443/", "https://IDP.EXAMPLE:443/jwks");
        assertRefused(jwks(documents(discovery, "{\"keys\":[" + unusable + "]}")), "https://idp.example:443/");

        assertThat(jwks(documents(discovery, "{\"keys\":[" + unusable + "," + RSA_JWK + "," + EC_JWK + "]}")).keys("https://idp.example:443/", "rsa-k1", false))
                .extracting(VerificationKey::keyId).containsExactly("rsa-k1", "ec-k1");
    }

    // TODO-CASE A missing kid reads the keys again only after the cooldown, and a long max-age is cut to the longest time.
    @Test
    void cachesWithACooldownAndALongestTime() {
        MutableClock clock = new MutableClock(START);
        AtomicInteger reads = new AtomicInteger();
        AtomicReference<String> control = new AtomicReference<>("public, max-age=86400");
        RemoteJwks source = jwks(clock, anyIssuer(reads, control), publicDns());

        source.keys("https://c1.example", "rsa-k1", false);
        source.keys("https://c1.example", "rsa-k1", false);
        source.keys("https://c1.example", null, false);
        source.keys("https://c1.example", "   ", false);
        assertThat(reads).hasValue(1);

        clock.advance(Duration.ofSeconds(10));
        assertThat(source.keys("https://c1.example", "missing-kid", false)).hasSize(1);
        assertThat(reads).hasValue(1);

        clock.advance(Duration.ofSeconds(25));
        source.keys("https://c1.example", "missing-kid", false);
        assertThat(reads).hasValue(2);

        clock.advance(Duration.ofMinutes(61));
        source.keys("https://c1.example", "rsa-k1", false);
        assertThat(reads).hasValue(3);
    }

    // TODO-CASE no-store, no-cache and max-age zero keep keys for the brief time, every other value for the longest.
    @Test
    void readsCacheControl() {
        for (String value : new @Nullable String[] {null, "  ", "no-store", "no-cache", "max-age=0", "max-age=abc", "must-revalidate", "max-age=120"}) {
            MutableClock clock = new MutableClock(START);
            AtomicInteger reads = new AtomicInteger();
            RemoteJwks source = jwks(clock, anyIssuer(reads, new AtomicReference<>(value)), publicDns());
            source.keys("https://cc.example", "rsa-k1", false);
            clock.advance(Duration.ofSeconds(59));
            source.keys("https://cc.example", "rsa-k1", false);
            assertThat(reads).as("%s", value).hasValue(1);
            clock.advance(Duration.ofSeconds(62));
            source.keys("https://cc.example", "rsa-k1", false);
            boolean brief = "no-store".equals(value) || "no-cache".equals(value) || "max-age=0".equals(value) || "max-age=120".equals(value);
            assertThat(reads).as("%s", value).hasValue(brief ? 2 : 1);
        }
    }

    // TODO-CASE A full cache drops only the issuer read longest ago.
    @Test
    void theCacheIsBounded() {
        MutableClock clock = new MutableClock(START);
        AtomicInteger reads = new AtomicInteger();
        RemoteJwks source = jwks(clock, anyIssuer(reads, new AtomicReference<>("max-age=3600")), publicDns());
        for (int i = 0; i < 257; i++) {
            clock.advance(Duration.ofSeconds(1));
            source.keys("https://iss-" + i + ".example", "rsa-k1", false);
        }
        for (int i = 1; i < 257; i++) {
            source.keys("https://iss-" + i + ".example", "rsa-k1", false);
        }
        assertThat(reads).hasValue(257);
        source.keys("https://iss-0.example", "rsa-k1", false);
        assertThat(reads).hasValue(258);
        clock.advance(Duration.ofSeconds(5));
        source.keys("https://iss-256.example", "rotated-kid", false);
        assertThat(reads).as("iss-256 was read within the cooldown").hasValue(258);
    }

    // TODO-CASE A failed read leaves no lock and no keys.
    @Test
    void aFailedReadLeavesNothing() {
        RemoteJwks source = jwks((_, _, _, _, _) -> {
            throw new IOException("connection reset");
        });
        assertRefused(source, "https://down.example");
        assertThat(source.fetchesInProgress()).isZero();
        assertThat(source.cachedIssuers()).isZero();
    }

    // TODO-CASE Calls that miss one issuer at once read it once.
    @Test
    void concurrentMissesReadOnce() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        RemoteJwks.Transport documents = anyIssuer(reads, new AtomicReference<>("max-age=3600"));
        RemoteJwks source = jwks((uri, addresses, headers, timeout, max) -> {
            if (!isDiscovery(uri)) {
                reading.countDown();
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            return documents.get(uri, addresses, headers, timeout, max);
        });
        List<FutureTask<List<VerificationKey>>> calls = new ArrayList<>();
        List<Thread> waiting = new ArrayList<>();
        try {
            FutureTask<List<VerificationKey>> first = new FutureTask<>(() -> source.keys("https://one.example", "rsa-k1", false));
            calls.add(first);
            Thread.ofPlatform().daemon().start(first);
            assertThat(reading.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 7; i++) {
                FutureTask<List<VerificationKey>> call = new FutureTask<>(() -> source.keys("https://one.example", "rsa-k1", false));
                calls.add(call);
                waiting.add(Thread.ofPlatform().daemon().start(call));
            }
            Awaiting.until(() -> waiting.stream().allMatch(thread -> thread.getState() == Thread.State.BLOCKED), PATIENCE, "all callers wait for the first read");
        } finally {
            release.countDown();
        }
        for (FutureTask<List<VerificationKey>> call : calls) {
            assertThat(call.get(PATIENCE.toSeconds(), TimeUnit.SECONDS)).hasSize(1);
        }
        assertThat(reads).hasValue(1);
    }

    // TODO-CASE Issuers read at once do not share the last free place.
    @Test
    void concurrentReadsKeepTheBound() throws Exception {
        int callers = 32;
        CyclicBarrier together = new CyclicBarrier(callers);
        AtomicBoolean meet = new AtomicBoolean();
        RemoteJwks.Transport documents = anyIssuer(new AtomicInteger(), new AtomicReference<>("max-age=3600"));
        RemoteJwks source = jwks((uri, addresses, headers, timeout, max) -> {
            if (!isDiscovery(uri) && meet.get()) {
                try {
                    together.await(PATIENCE.toSeconds(), TimeUnit.SECONDS);
                } catch (InterruptedException | BrokenBarrierException | TimeoutException alone) {
                    throw new IOException(alone);
                }
            }
            return documents.get(uri, addresses, headers, timeout, max);
        });
        for (int i = 0; i < 255; i++) {
            source.keys("https://kept-" + i + ".example", "rsa-k1", false);
        }
        meet.set(true);
        try (ExecutorService pool = Executors.newFixedThreadPool(callers)) {
            List<Future<List<VerificationKey>>> calls = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                String issuer = "https://new-" + i + ".example";
                calls.add(pool.submit(() -> source.keys(issuer, "rsa-k1", false)));
            }
            for (Future<List<VerificationKey>> call : calls) {
                assertThat(call.get()).hasSize(1);
            }
        }
        assertThat(source.cachedIssuers()).isEqualTo(256);
        assertThat(source.fetchesInProgress()).isZero();
    }

    // TODO-CASE Both requests of one read go to the addresses of one lookup, over TLS that checks the name, and an untrusted certificate is refused.
    @Test
    void asksTheCheckedAddressesOverTls(@TempDir Path folder) throws IOException, GeneralSecurityException, InterruptedException {
        AtomicReference<String> base = new AtomicReference<>("");
        try (TlsStandIn server = new TlsStandIn(folder, List.of("dns:issuer.invalid"), request -> new TlsStandIn.Reply(200,
                request.path().endsWith("openid-configuration") ? discovery(base.get(), base.get() + "/jwks") : "{\"keys\":[" + RSA_JWK + "]}"))) {
            base.set("https://issuer.invalid:" + server.port());
            AtomicInteger lookups = new AtomicInteger();
            RemoteJwks.HostResolver loopback = _ -> {
                lookups.incrementAndGet();
                return new InetAddress[] {InetAddress.getLoopbackAddress()};
            };
            SSLContext trusting = server.trustingClient();
            Clock clock = Clock.fixed(START, java.time.ZoneOffset.UTC);

            assertThat(jwks(clock, new PinnedHttpGet(() -> trusting)::get, loopback).keys(base.get(), "rsa-k1", true)).hasSize(1);
            assertThat(lookups).hasValue(1);
            assertThat(server.received).hasSize(2).allSatisfy(request -> assertThat(request.header("Host")).isEqualTo("issuer.invalid:" + server.port()));

            String otherName = "https://other.invalid:" + server.port();
            assertThatThrownBy(() -> jwks(clock, new PinnedHttpGet(() -> trusting)::get, loopback).keys(otherName, "rsa-k1", true))
                    .isInstanceOf(JwksException.class).cause().isInstanceOf(SSLHandshakeException.class);
            SSLContext byDefault = SSLContext.getDefault();
            assertThatThrownBy(() -> jwks(clock, new PinnedHttpGet(() -> byDefault)::get, loopback).keys(base.get(), "rsa-k1", true))
                    .isInstanceOf(JwksException.class).cause().isInstanceOf(SSLHandshakeException.class);
            assertThat(server.received).hasSize(2);
        }
    }
}
