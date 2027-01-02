// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.List;

import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** To its client the stand-in is another computer: trusted only through its own authority file, recording what it was asked and answering what the test says. */
@Timeout(180)
@VeridgerKind("UNIT")
class TlsStandInTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0799")
    void aClientThatTrustsTheWrittenAuthorityIsAnsweredAndItsRequestIsRecorded() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, request -> new TlsStandIn.Reply(201, "{\"path\":\"" + request.path() + "\"}"))) {
            Path authority = server.writeAuthority(work.resolve("authority.pem"));
            try (HttpClient client = HttpClient.newBuilder().sslContext(trusting(authority)).connectTimeout(Duration.ofSeconds(30)).build()) {
                HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create(server.base() + "/enroll")).header("Authorization", "Bearer t")
                        .header("Max-Forwards", "7").POST(HttpRequest.BodyPublishers.ofString("{\"n\":1}")).build(), HttpResponse.BodyHandlers.ofString());

                assertEquals(201, answer.statusCode());
                assertEquals("{\"path\":\"/enroll\"}", answer.body());
                assertEquals("application/json", answer.headers().firstValue("Content-Type").orElseThrow());
            }
            assertEquals(1, server.received.size());
            TlsStandIn.Received recorded = server.received.getFirst();
            assertEquals("/enroll", recorded.path());
            assertEquals("Bearer t", recorded.header("Authorization"));
            assertEquals("7", recorded.header("max-forwards"));
            assertEquals("{\"n\":1}", recorded.body());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0800")
    void anEmptyReplyHasNoBodyAndAHeaderThatWasNotSentIsRecordedAsAbsent() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, _ -> new TlsStandIn.Reply(204, ""));
                HttpClient client = HttpClient.newBuilder().sslContext(trusting(server.writeAuthority(work.resolve("authority.pem")))).build()) {
            HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(204, answer.statusCode());
            assertEquals("", answer.body());
            assertEquals(1, server.received.size());
            TlsStandIn.Received recorded = server.received.getFirst();
            assertEquals("/a", recorded.path());
            assertNull(recorded.header("Authorization"));
            assertNull(recorded.header("Max-Forwards"));
            assertEquals("", recorded.body());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0801")
    void aClientThatDoesNotTrustTheAuthorityRefusesTheServer() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, _ -> new TlsStandIn.Reply(200, "{}"));
                HttpClient client = HttpClient.newHttpClient()) {
            assertThrows(SSLHandshakeException.class,
                    () -> client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString()));
            assertEquals(List.of(), server.received);
        }
    }

    // TODO-CASE The key store opens with the password that the test gave and no other, and a password that keytool does not take is refused before anything is made.
    @Test
    void theStoreHasThePasswordThatWasGiven() throws Exception {
        String password = "stand-in password of one test";

        try (TlsStandIn server = new TlsStandIn(work, List.of("ip:127.0.0.1"), password, _ -> new TlsStandIn.Reply(200, "{}"))) {
            assertArrayEquals(password.toCharArray(), server.trustStorePassword());
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(server.trustStore())) {
                store.load(in, password.toCharArray());
            }
            assertTrue(store.containsAlias("server"));
            try (InputStream in = Files.newInputStream(server.trustStore())) {
                KeyStore other = KeyStore.getInstance("PKCS12");
                assertThrows(IOException.class, () -> other.load(in, "changeit".toCharArray()));
            }
        }

        Path untouched = Files.createDirectory(work.resolve("refused"));
        for (String refused : List.of("short", "비밀번호비밀번호", "line\nbreak", "a\"quoted", "back\\slash")) {
            assertThrows(IllegalArgumentException.class, () -> {
                try (TlsStandIn made = new TlsStandIn(untouched, List.of("ip:127.0.0.1"), refused, _ -> new TlsStandIn.Reply(200, "{}"))) {
                    fail("a server was made at " + made.base());
                }
            });
        }
        try (var files = Files.list(untouched)) {
            assertEquals(List.of(), files.toList());
        }
    }

    // TODO-CASE The key is made in a folder whose name the code page of the machine cannot spell.
    @Test
    void theKeyIsMadeInAFolderWithLettersOutsideTheCodePage() throws Exception {
        String name = "🔑-☃";
        MakeableNames.assumeMakeable(name);
        Path folder = Files.createDirectory(work.resolve(name));

        try (TlsStandIn server = new TlsStandIn(folder, _ -> new TlsStandIn.Reply(200, "{}"))) {
            assertTrue(Files.isRegularFile(server.trustStore()));
            assertEquals(folder, server.trustStore().getParent());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0802")
    void keytoolExecutableDetectsPlainOrExeAndRejectsMissing() throws IOException {
        Path plainDir = Files.createDirectory(work.resolve("bin-plain"));
        Path plain = Files.createFile(plainDir.resolve("keytool"));
        assertEquals(plain, TlsStandIn.keytoolExecutable(plainDir));

        Path exeDir = Files.createDirectory(work.resolve("bin-exe"));
        Path exe = Files.createFile(exeDir.resolve("keytool.exe"));
        assertEquals(exe, TlsStandIn.keytoolExecutable(exeDir));

        Path emptyDir = Files.createDirectory(work.resolve("bin-empty"));
        assertThrows(IllegalStateException.class, () -> TlsStandIn.keytoolExecutable(emptyDir));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0257")
    void anAnswerThatFailsIsAServerErrorAndFailsTheTestOnClose() {
        AssertionError told = new AssertionError("unexpected request");
        AtomicInteger status = new AtomicInteger();

        AssertionError failure = assertThrows(AssertionError.class, () -> {
            try (TlsStandIn server = new TlsStandIn(work, _ -> {
                throw told;
            }); HttpClient client = HttpClient.newBuilder().sslContext(server.trustingClient()).build()) {
                HttpRequest request = HttpRequest.newBuilder(URI.create(server.base() + "/a")).build();
                status.set(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
            }
        });

        assertEquals(500, status.get());
        assertSame(told, failure.getCause());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0258")
    void aClientReachesTheServerByTheNameInItsCertificate() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, List.of("dns:localhost"), _ -> new TlsStandIn.Reply(200, "{}"));
                HttpClient client = HttpClient.newBuilder().sslContext(server.trustingClient()).build()) {
            HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create("https://localhost:" + server.port() + "/a")).build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(200, answer.statusCode());
            assertTrue(Files.isRegularFile(server.trustStore()));
            assertThrows(IOException.class, () -> client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString()),
                    "an address the certificate does not name is refused");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0259")
    void aRefusingProxyTellsWhatItWasAskedAndFailsWhenNothingCame() throws Exception {
        try (RefusingProxy proxy = new RefusingProxy();
                HttpClient client = HttpClient.newBuilder().proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", proxy.port()))).build()) {
            assertThrows(IOException.class, () -> client.send(HttpRequest.newBuilder(URI.create("https://localhost:1/a")).build(), HttpResponse.BodyHandlers.ofString()));
            assertTrue(proxy.asked(Duration.ofSeconds(30)).startsWith("CONNECT localhost:1 "));
        }
        try (RefusingProxy idle = new RefusingProxy()) {
            assertThrows(AssertionError.class, () -> idle.asked(Duration.ofMillis(100)));
        }
    }

    private static SSLContext trusting(Path pem) throws IOException, GeneralSecurityException {
        KeyStore trusted = KeyStore.getInstance("PKCS12");
        trusted.load(null, null);
        try (InputStream in = Files.newInputStream(pem)) {
            trusted.setCertificateEntry("authority", CertificateFactory.getInstance("X.509").generateCertificate(in));
        }
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trusted);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return context;
    }
}
