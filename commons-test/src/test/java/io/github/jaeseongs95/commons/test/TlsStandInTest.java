// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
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

/** To its client the stand-in is another computer: trusted only through its own authority file, recording what it was asked and answering what the test says. */
@Timeout(180)
class TlsStandInTest {
    @TempDir
    Path work;

    @Test
    void aClientThatTrustsTheWrittenAuthorityIsAnsweredAndItsRequestIsRecorded() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, "Max-Forwards", request -> new TlsStandIn.Reply(201, "{\"path\":\"" + request.path() + "\"}"))) {
            Path authority = server.writeAuthority(work.resolve("authority.pem"));
            try (HttpClient client = HttpClient.newBuilder().sslContext(trusting(authority)).connectTimeout(Duration.ofSeconds(30)).build()) {
                HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create(server.base() + "/enroll")).header("Authorization", "Bearer t")
                        .header("Max-Forwards", "7").POST(HttpRequest.BodyPublishers.ofString("{\"n\":1}")).build(), HttpResponse.BodyHandlers.ofString());

                assertEquals(201, answer.statusCode());
                assertEquals("{\"path\":\"/enroll\"}", answer.body());
                assertEquals("application/json", answer.headers().firstValue("Content-Type").orElseThrow());
            }
            assertEquals(List.of(new TlsStandIn.Received("/enroll", "Bearer t", "7", "{\"n\":1}")), server.received);
        }
    }

    @Test
    void anEmptyReplyHasNoBodyAndAHeaderThatWasNotSentIsRecordedAsAbsent() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, "Max-Forwards", _ -> new TlsStandIn.Reply(204, ""));
                HttpClient client = HttpClient.newBuilder().sslContext(trusting(server.writeAuthority(work.resolve("authority.pem")))).build()) {
            HttpResponse<String> answer = client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(204, answer.statusCode());
            assertEquals("", answer.body());
            assertEquals(List.of(new TlsStandIn.Received("/a", null, null, "")), server.received);
        }
    }

    @Test
    void aClientThatDoesNotTrustTheAuthorityRefusesTheServer() throws Exception {
        try (TlsStandIn server = new TlsStandIn(work, "X-Protocol", _ -> new TlsStandIn.Reply(200, "{}"));
                HttpClient client = HttpClient.newHttpClient()) {
            assertThrows(SSLHandshakeException.class,
                    () -> client.send(HttpRequest.newBuilder(URI.create(server.base() + "/a")).build(), HttpResponse.BodyHandlers.ofString()));
            assertEquals(List.of(), server.received);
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
