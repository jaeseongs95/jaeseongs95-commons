// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** To its client the stand-in is another computer: trusted only through its own authority file, recording what it was asked and answering what the test says. */
@Timeout(180)
@VeridgerKind("UNIT")
class TlsStandInTest {
    @TempDir
    Path work;

    @Test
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
    void aClientThatDoesNotTrustTheAuthorityRefusesTheServer() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, _ -> new TlsStandIn.Reply(200, "{}"));
                HttpClient client = HttpClient.newHttpClient()) {
            assertThrows(SSLHandshakeException.class,
                    () -> client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString()));
            assertEquals(List.of(), server.received);
        }
    }

    @Test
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

    // TODO-CASE An answer that throws is a server error for the client and fails the test when the server closes.
    @Test
    void anAnswerThatFailsIsAServerErrorAndFailsTheTestOnClose() throws Exception {
        AssertionError told = new AssertionError("unexpected request");
        TlsStandIn server = new TlsStandIn(work, _ -> {
            throw told;
        });
        AssertionError failure;
        try (HttpClient client = HttpClient.newBuilder().sslContext(server.trustingClient()).build()) {
            HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(500, answer.statusCode());
        } finally {
            failure = assertThrows(AssertionError.class, server::close);
        }
        assertSame(told, failure.getCause());
    }

    // TODO-CASE The certificate carries the names asked for, so a client can reach the server by the name localhost.
    @Test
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

    // TODO-CASE A refusing proxy records the first request line and fails the caller that waits for a request that never comes.
    @Test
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
