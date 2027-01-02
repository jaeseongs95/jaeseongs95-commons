// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import javax.net.ssl.SSLSession;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.StubHttpServer;

/** One question whether a service is up. The bound of {@code HANG} only keeps a defect from hanging the build. */
@VeridgerKind("UNIT")
class HealthProbeTest {

    private static final Duration LIMIT = Duration.ofMillis(300);
    private static final Duration HANG = Duration.ofSeconds(60);
    private static final int MAX_BODY = 64 * 1024;
    private static final String UP = "{\"status\":\"UP\"}";

    private static HttpResponse<InputStream> response(int status, String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        URI uri = URI.create("http://127.0.0.1:8765/healthz");
        return new HttpResponse<>() {
            @Override
            public int statusCode() {
                return status;
            }

            @Override
            public HttpRequest request() {
                return HttpRequest.newBuilder(uri).GET().build();
            }

            @Override
            public Optional<HttpResponse<InputStream>> previousResponse() {
                return Optional.empty();
            }

            @Override
            public HttpHeaders headers() {
                return HttpHeaders.of(Map.of(), (_, _) -> true);
            }

            @Override
            public InputStream body() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public Optional<SSLSession> sslSession() {
                return Optional.empty();
            }

            @Override
            public URI uri() {
                return uri;
            }

            @Override
            public HttpClient.Version version() {
                return HttpClient.Version.HTTP_1_1;
            }
        };
    }

    private static HttpClient client() {
        HttpClient client = mock(HttpClient.class);
        when(client.followRedirects()).thenReturn(HttpClient.Redirect.NEVER);
        return client;
    }

    private static CompletableFuture<HttpResponse<InputStream>> anyExchange(HttpClient client) {
        return client.sendAsync(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any());
    }

    private static CompletableFuture<HttpResponse<InputStream>> answer(int status, String body) {
        return CompletableFuture.completedFuture(response(status, body));
    }

    // TODO-CASE probe returns healthy on HTTP 200 containing status UP and targets loopback only
    @Test
    void healthyOnLoopbackUp() throws Exception {
        HttpClient client = client();
        when(anyExchange(client)).thenReturn(answer(200, "{\"status\" : \"UP\"}"));

        try (HealthProbe probe = HealthProbe.over(client, "/healthz", Duration.ofSeconds(2), MAX_BODY)) {
            assertThat(probe.probe(8765)).isEqualTo(new ProbeResult(true, "UP"));
        }

        ArgumentCaptor<HttpRequest> sent = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).sendAsync(sent.capture(), ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any());
        assertThat(sent.getValue().uri()).isEqualTo(URI.create("http://127.0.0.1:8765/healthz"));
    }

    // TODO-CASE probe rejects non-200 status, DOWN body, and network errors
    @Test
    void rejectsNonUpResponsesAndErrors() throws Exception {
        HttpClient client = client();
        when(anyExchange(client))
                .thenReturn(answer(503, UP))
                .thenReturn(answer(200, "{\"status\":\"DOWN\"}"))
                .thenReturn(answer(200, "{\"components\":{\"ping\":{\"status\":\"UP\"}},\"status\":\"DOWN\"}"))
                .thenReturn(CompletableFuture.failedFuture(new IOException("refused")))
                .thenReturn(CompletableFuture.failedFuture(new IllegalArgumentException("For input string: \"99999999999999999999\"")));

        try (HealthProbe probe = HealthProbe.over(client, "/healthz", Duration.ofSeconds(2), MAX_BODY)) {
            for (String reason : List.of("HTTP 503", "the answer was not UP", "the answer was not UP", "no answer (IOException)",
                    "invalid answer (IllegalArgumentException)")) {
                assertThat(probe.probe(8765)).isEqualTo(new ProbeResult(false, reason));
            }
        }
    }

    // TODO-CASE probe judges only the first bytes of an oversized body and rejects redirecting clients, invalid ports and values
    @Test
    void enforcesSafetyLimits() throws Exception {
        HttpClient client = client();
        when(anyExchange(client))
                .thenReturn(answer(200, "x".repeat(MAX_BODY + 1024) + UP))
                .thenReturn(answer(200, UP + " ".repeat(MAX_BODY + 1024)));

        try (HealthProbe probe = HealthProbe.over(client, "/healthz", Duration.ofSeconds(2), MAX_BODY)) {
            assertThat(probe.probe(8765).up()).isFalse();
            assertThat(probe.probe(8765).up()).isTrue();
            assertThatThrownBy(() -> probe.probe(0)).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("port must be between ");
            assertThatThrownBy(() -> probe.probe(70_000)).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("port must be between ");
        }

        try (HttpClient redirecting = mock(HttpClient.class)) {
            when(redirecting.followRedirects()).thenReturn(HttpClient.Redirect.ALWAYS);
            assertThatThrownBy(() -> HealthProbe.over(redirecting, "/healthz", Duration.ofSeconds(2), MAX_BODY))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("httpClient must use Redirect.NEVER");
        }
        assertThatThrownBy(() -> HealthProbe.loopback("healthz", LIMIT, MAX_BODY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HealthProbe.loopback("/healthz", Duration.ZERO, MAX_BODY)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HealthProbe.loopback("/healthz", LIMIT, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE an interrupted health question ends as an interruption with the mark cleared
    @Test
    void anInterruptedProbeEndsAsAnInterruption() {
        HttpClient client = client();
        when(anyExchange(client)).thenReturn(new CompletableFuture<>());

        try (HealthProbe probe = HealthProbe.over(client, "/healthz", HANG, MAX_BODY)) {
            Thread.currentThread().interrupt();
            try {
                assertThatThrownBy(() -> probe.probe(8765)).isInstanceOf(InterruptedException.class);
            } finally {
                assertThat(Thread.interrupted()).isFalse();
            }
        }
    }

    // TODO-CASE a redirect of a health question is not followed and is told with its status
    @Test
    void aRedirectIsToldWithItsStatus() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(_ -> StubHttpServer.Reply.redirect("/elsewhere"));
                HealthProbe probe = HealthProbe.loopback("/healthz", HANG, MAX_BODY)) {
            assertThat(probe.probe(URI.create(server.url()).getPort())).isEqualTo(new ProbeResult(false, "HTTP 302"));
            assertThat(server.requests()).hasSize(1);
        }
    }

    // TODO-CASE a health answer whose body stops flowing is not healthy, and the probe returns
    @Test
    void aStalledHealthAnswerIsNotHealthy() throws IOException {
        try (StubHttpServer server = StubHttpServer.start(_ -> StubHttpServer.Reply.stalled("{\"status\":\"UP\"".getBytes(StandardCharsets.UTF_8)));
                HealthProbe probe = HealthProbe.loopback("/healthz", LIMIT, MAX_BODY)) {
            ProbeResult result = assertTimeoutPreemptively(HANG, () -> probe.probe(URI.create(server.url()).getPort()));
            assertThat(result.up()).isFalse();
        }
    }

    // TODO-CASE a health answer whose Content-Length is no length is not healthy, not an unexpected failure
    @Test
    void anInvalidHealthAnswerIsNotHealthy() throws IOException {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                HealthProbe probe = HealthProbe.loopback("/healthz", HANG, MAX_BODY)) {
            CompletableFuture<Void> answered = CompletableFuture.runAsync(() -> answerOnce(server));
            ProbeResult result = assertTimeoutPreemptively(HANG, () -> probe.probe(server.getLocalPort()));
            assertThat(result.up()).isFalse();
            answered.join();
        }
    }

    private static void answerOnce(ServerSocket server) {
        try (Socket socket = server.accept(); OutputStream out = socket.getOutputStream();
                BufferedReader request = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII))) {
            assertThat(request.lines().takeWhile(line -> !line.isEmpty()).toList()).first().asString().startsWith("GET /");
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 99999999999999999999\r\n\r\n{}".getBytes(StandardCharsets.US_ASCII));
        } catch (IOException clientGone) {
            throw new UncheckedIOException(clientGone);
        }
    }
}
