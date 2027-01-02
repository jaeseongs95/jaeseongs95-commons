// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.spec.HttpHeaders;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpStreamableServerSession;
import io.modelcontextprotocol.spec.ProtocolVersions;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentMatchers;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import org.veridger.adapter.junit5.VeridgerKind;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Before a notification or a keep-alive ping, the transport checks the token family of a listening
 * stream opened with an OAuth access token and releases the stream when the family is no longer live, or when the
 * check fails; a stream of a live family, and a stream opened with the static token, are sent to as before.
 */
@VeridgerKind("UNIT")
class StreamableHttpTransportFamilyStreamTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private static final String NOTIFICATION = "notifications/tools/list_changed";

    private final JsonMapper rawMapper = JsonMapper.builder().build();
    @RegisterExtension
    private final TransportFixture fixture = new TransportFixture(rawMapper);
    private final ServerResponse.Context sseContext = () -> List.of(new JacksonJsonHttpMessageConverter(rawMapper));

    @AfterEach
    void clearCaller() {
        fixture.clearCaller();
    }

    private void actAs(@Nullable String family) {
        if (family == null) {
            fixture.clearCaller();
            return;
        }
        fixture.actAs(new Caller("oauth:oc_client:oauth:" + family, "oauth:" + family, family));
    }

    /**
     * Opens the next session of the transport as the caller of {@code family} (null: the static token), and its
     * listening stream.
     */
    private void openListening(StreamableHttpTransport transport, @Nullable String family, int id)
            throws Exception {
        actAs(family);
        getListening(transport, initialize(transport, id));
        fixture.clearCaller();
    }

    /** Opens the next session of the transport as the current caller and answers its session ID. */
    private static String initialize(StreamableHttpTransport transport, int id) throws Exception {
        ServerResponse initResponse = dispatch(transport, initRequest(id));
        assertThat(initResponse.statusCode()).isEqualTo(HttpStatus.OK);
        return Objects.requireNonNull(initResponse.headers().getFirst(HttpHeaders.MCP_SESSION_ID));
    }

    // TODO-CASE a notification is not sent to the stream of a revoked family, which is released; streams of a live family and of a caller without a family receive it
    @Test
    @DisplayName("a notification is not sent to the stream of a revoked family, which is released; streams of a live family and "
            + "of a caller without a family receive it")
    void notificationReleasesTheStreamOfARevokedFamily() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofSeconds(30), CLOCK);
        fixture.liveFamilies(transport, family -> !"fam-revoked".equals(family));
        McpStreamableServerSession revoked = listeningSession("s-revoked");
        McpStreamableServerSession live = listeningSession("s-live");
        McpStreamableServerSession hook = listeningSession("s-hook");
        installSequence(transport, revoked, live, hook);
        openListening(transport, "fam-revoked", 1);
        openListening(transport, "fam-live", 2);
        openListening(transport, null, 3);

        transport.notifyClients(NOTIFICATION, Map.of()).block();

        verify(revoked, never()).sendNotification(anyString(), any());
        verify(revoked).releaseListeningStream();
        verify(live).sendNotification(NOTIFICATION, Map.of());
        verify(hook).sendNotification(NOTIFICATION, Map.of());
        verify(live, never()).releaseListeningStream();
        verify(hook, never()).releaseListeningStream();
    }

    // TODO-CASE a failing family check releases the stream instead of sending to it
    @Test
    @DisplayName("a failing family check releases the stream instead of sending to it")
    void failingCheckReleasesTheStream() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofSeconds(30), CLOCK);
        fixture.liveFamilies(transport, _ -> {
            throw new IllegalStateException("database unavailable");
        });
        McpStreamableServerSession session = listeningSession("s-unknown");
        installSequence(transport, session);
        openListening(transport, "fam-unknown", 1);

        transport.notifyClients(NOTIFICATION, Map.of()).block();

        verify(session, never()).sendNotification(anyString(), any());
        verify(session).releaseListeningStream();
    }

    // TODO-CASE the keep-alive ping releases the stream of a revoked family without pinging it
    @Test
    @DisplayName("the keep-alive ping releases the stream of a revoked family without pinging it")
    void keepAliveReleasesTheStreamOfARevokedFamily() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, Duration.ofMillis(25),
                Duration.ofSeconds(30), CLOCK);
        fixture.liveFamilies(transport, _ -> false);
        McpStreamableServerSession session = listeningSession("s-keepalive");
        assertThat(session.hasListeningStream()).as("no stream before the GET").isFalse();
        installSequence(transport, session);
        openListening(transport, "fam-gone", 1);

        verify(session, timeout(Waits.STUCK.toMillis())).releaseListeningStream();
        verify(session, never()).sendRequest(eq("ping"), isNull(), ArgumentMatchers.any());
    }

    // TODO-CASE a stream that opens while a keep-alive round checks the families is not pinged before its own family is checked
    @Test
    @DisplayName("a stream that opens while a keep-alive round checks the families is not pinged before its own family is checked")
    void aStreamOpenedDuringAKeepAliveRoundIsNotPingedUnchecked() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, Duration.ofMillis(25),
                Duration.ofSeconds(30), CLOCK);
        McpStreamableServerSession live = listeningSession("s-round-live");
        McpStreamableServerSession late = listeningSession("s-round-late");
        installSequence(transport, live, late);
        actAs("fam-live");
        String liveId = initialize(transport, 1);
        actAs("fam-gone");
        String lateId = initialize(transport, 2);
        fixture.clearCaller();
        FutureTask<@Nullable Void> open = new FutureTask<>(() -> {
            try {
                actAs("fam-gone");
                getListening(transport, lateId);
                return null;
            } finally {
                fixture.clearCaller();
            }
        });
        AtomicBoolean opened = new AtomicBoolean();
        fixture.liveFamilies(transport, family -> {
            if ("fam-live".equals(family) && opened.compareAndSet(false, true)) {
                // the second stream opens after the round has looked at the streams and before it pings them
                awaitEnded(Thread.ofPlatform().start(open));
            }
            return "fam-live".equals(family);
        });

        actAs("fam-live");
        getListening(transport, liveId);
        fixture.clearCaller();

        verify(late, timeout(Waits.STUCK.toMillis())).releaseListeningStream();
        open.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS);
        verify(late, never()).sendRequest(eq("ping"), isNull(), ArgumentMatchers.any());
        verify(live, timeout(Waits.STUCK.toMillis()).atLeastOnce()).sendRequest(eq("ping"), isNull(), ArgumentMatchers.any());
    }

    // TODO-CASE with the keep-alive pings off, the idle sweep releases the stream of a revoked family although nothing is sent to it
    @Test
    @DisplayName("with the keep-alive pings off, the idle sweep releases the stream of a revoked family although nothing is sent to it")
    void withoutPingsTheSweepReleasesTheStreamOfARevokedFamily() throws Exception {
        // the sweep runs at a quarter of the idle timeout; the clock stands still, so no session is idle
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofMillis(200), CLOCK);
        fixture.liveFamilies(transport, family -> !"fam-gone".equals(family));
        McpStreamableServerSession revoked = listeningSession("s-silent");
        McpStreamableServerSession live = listeningSession("s-silent-live");
        installSequence(transport, live, revoked);
        openListening(transport, "fam-live", 1);
        openListening(transport, "fam-gone", 2);

        verify(revoked, timeout(Waits.STUCK.toMillis())).releaseListeningStream();
        verify(live, never()).releaseListeningStream();
    }

    // TODO-CASE with no family live, as when sign-in by a grant is off, the stream of a family is released and the stream of a caller without a family still receives
    @Test
    @DisplayName("with no family live the stream of a family is released, the stream of a caller without a family still receives")
    void noLiveFamilyReleasesEveryFamilyStream() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofSeconds(30), CLOCK);
        fixture.liveFamilies(transport, _ -> false);
        McpStreamableServerSession grantStream = listeningSession("s-grant");
        McpStreamableServerSession plain = listeningSession("s-plain");
        installSequence(transport, grantStream, plain);
        openListening(transport, "fam-live", 1);
        openListening(transport, null, 2);

        transport.notifyClients(NOTIFICATION, Map.of()).block();

        verify(grantStream, never()).sendNotification(anyString(), any());
        verify(grantStream).releaseListeningStream();
        verify(plain).sendNotification(NOTIFICATION, Map.of());
    }

    // TODO-CASE one notification asks about the families of all listening streams once, each family once, and releases exactly the streams of the families that are not live
    @Test
    @DisplayName("one notification asks about the families of all listening streams once, each family once")
    void oneRoundAsksOnceForAllStreams() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofSeconds(30), CLOCK);
        List<Set<String>> asked = new CopyOnWriteArrayList<>();
        fixture.familyCheck(transport, families -> {
            asked.add(Set.copyOf(families));
            return Set.of("fam-a", "fam-c");
        });
        McpStreamableServerSession first = listeningSession("s-a");
        McpStreamableServerSession ended = listeningSession("s-b");
        McpStreamableServerSession third = listeningSession("s-c");
        McpStreamableServerSession sameFamily = listeningSession("s-a-again");
        installSequence(transport, first, ended, third, sameFamily);
        openListening(transport, "fam-a", 1);
        openListening(transport, "fam-b", 2);
        openListening(transport, "fam-c", 3);
        openListening(transport, "fam-a", 4);

        transport.notifyClients(NOTIFICATION, Map.of()).block();

        assertThat(asked).containsExactly(Set.of("fam-a", "fam-b", "fam-c"));
        verify(ended).releaseListeningStream();
        verify(ended, never()).sendNotification(anyString(), any());
        for (McpStreamableServerSession live : List.of(first, third, sameFamily)) {
            verify(live).sendNotification(NOTIFICATION, Map.of());
            verify(live, never()).releaseListeningStream();
        }
    }

    // TODO-CASE a stream that the same caller opens with a new token family while the family of its earlier stream is checked is not released for the earlier family, and a later revocation of its own family still ends it
    @Test
    @DisplayName("a stream that the same caller opens with a new token family while the family of its earlier stream is checked "
            + "is not released for the earlier family, and a later revocation of its own family still ends it")
    void aStreamOpenedDuringTheCheckOfTheEarlierOneKeepsItsOwnCheck() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofSeconds(30), CLOCK);
        Set<String> ended = ConcurrentHashMap.newKeySet();
        ended.add("fam-old");
        AtomicBoolean reopened = new AtomicBoolean();
        McpStreamableServerSession session = listeningSession("s-swap");
        installSequence(transport, session);
        actAsCaller("fam-old");
        ServerResponse initResponse = dispatch(transport, initRequest(1));
        assertThat(initResponse.statusCode()).isEqualTo(HttpStatus.OK);
        String issuedId = Objects.requireNonNull(initResponse.headers().getFirst(HttpHeaders.MCP_SESSION_ID));
        getListening(transport, issuedId);
        fixture.clearCaller();
        FutureTask<@Nullable Void> reopen = new FutureTask<>(() -> {
            try {
                actAsCaller("fam-new");
                getListening(transport, issuedId);
                return null;
            } finally {
                fixture.clearCaller();
            }
        });
        fixture.liveFamilies(transport, family -> {
            if ("fam-old".equals(family) && reopened.compareAndSet(false, true)) {
                // the client opens its stream again, with the token of its new family, while the old one is checked
                awaitEnded(Thread.ofPlatform().start(reopen));
            }
            return !ended.contains(family);
        });

        transport.notifyClients(NOTIFICATION, Map.of()).block();

        assertThat(reopened).isTrue();
        reopen.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS);
        verify(session, never()).releaseListeningStream();
        verify(session).sendNotification(NOTIFICATION, Map.of());

        ended.add("fam-new");
        transport.notifyClients(NOTIFICATION, Map.of("after", "revocation")).block();

        verify(session).releaseListeningStream();
        verify(session, never()).sendNotification(NOTIFICATION, Map.of("after", "revocation"));
    }

    /** Waits, without sleeping, until the thread has ended (the family check of the transport cannot throw). */
    private static void awaitEnded(Thread thread) {
        long end = System.nanoTime() + Waits.STUCK.toNanos();
        while (thread.getState() != Thread.State.TERMINATED) {
            assertThat(System.nanoTime()).as("the other thread ends before the deadline").isLessThan(end);
            Thread.onSpinWait();
        }
    }

    /** One caller (one author) with an access token of {@code family}. */
    private void actAsCaller(String family) {
        fixture.actAs(new Caller("oauth:oc_client:oauth:swap", "oauth:swap", family));
    }

    private void getListening(StreamableHttpTransport transport, String sessionId) throws Exception {
        MockHttpServletRequest get = new MockHttpServletRequest(HttpMethod.GET.name(), "/mcp");
        get.addHeader("Accept", MediaType.TEXT_EVENT_STREAM_VALUE);
        get.addHeader(HttpHeaders.MCP_SESSION_ID, sessionId);
        get.setAsyncSupported(true);
        dispatch(transport, get).writeTo(get, new MockHttpServletResponse(), sseContext);
    }

    private static McpStreamableServerSession listeningSession(String id) {
        McpStreamableServerSession session = mock(McpStreamableServerSession.class);
        when(session.getId()).thenReturn(id);
        when(session.closeGracefully()).thenReturn(Mono.empty());
        when(session.delete()).thenReturn(Mono.empty());
        when(session.accept(any(McpSchema.JSONRPCNotification.class))).thenReturn(Mono.empty());
        AtomicBoolean listening = new AtomicBoolean();
        when(session.hasListeningStream()).thenAnswer(_ -> listening.get());
        when(session.listeningStream(any())).thenAnswer(_ -> {
            listening.set(true);
            return null;
        });
        doAnswer(_ -> {
            listening.set(false);
            return null;
        }).when(session).releaseListeningStream();
        when(session.sendNotification(anyString(), any())).thenReturn(Mono.empty());
        when(session.sendRequest(eq("ping"), isNull(), ArgumentMatchers.any()))
                .thenReturn(Mono.empty());
        return session;
    }

    private static void installSequence(StreamableHttpTransport transport,
            McpStreamableServerSession... sessions) {
        Queue<McpStreamableServerSession> queue = new ArrayDeque<>(List.of(sessions));
        transport.setSessionFactory(_ -> new McpStreamableServerSession.McpStreamableServerSessionInit(
                queue.remove(), Mono.just(McpSchema.InitializeResult.builder(ProtocolVersions.MCP_2025_03_26,
                        McpSchema.ServerCapabilities.builder().tools(true).build(),
                        McpSchema.Implementation.builder("unit-test", "1.0.0").build()).build())));
    }

    private static ServerResponse dispatch(StreamableHttpTransport transport,
            MockHttpServletRequest servletRequest) throws Exception {
        ServerRequest request = ServerRequest.create(servletRequest, List.of(new StringHttpMessageConverter()));
        HandlerFunction<ServerResponse> handler = transport.getRouterFunction().route(request).orElseThrow();
        return handler.handle(request);
    }

    private static MockHttpServletRequest initRequest(int id) {
        String body = "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + McpSchema.METHOD_INITIALIZE
                + "\",\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"stream-client\",\"version\":\"1.0\"}}}";
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST.name(), "/mcp");
        request.addHeader("Accept", MediaType.APPLICATION_JSON_VALUE + ", " + MediaType.TEXT_EVENT_STREAM_VALUE);
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    // TODO-CASE a keep-alive ping that fails does not release the stream that the client opened after the ping was sent
    @Test
    void aFailedPingDoesNotReleaseTheStreamOpenedWhileItWaited() throws Exception {
        // each ping has one interval to be answered: an interval that a pause of the JVM can outlast would release the stream
        // for an unanswered ping that the test did not fail
        StreamableHttpTransport transport = fixture.create(false, Duration.ofMillis(250), Duration.ofSeconds(30), CLOCK);
        McpStreamableServerSession session = listeningSession("s-ping");
        AtomicInteger pings = new AtomicInteger();
        when(session.sendRequest(eq("ping"), isNull(), ArgumentMatchers.any())).thenAnswer(_ -> {
            if (pings.incrementAndGet() > 1) {
                return Mono.empty();
            }
            // the client opens its stream again between the sending of the ping and its failure
            getListening(transport, "s-ping");
            return Mono.error(new IllegalStateException("no answer"));
        });
        installSequence(transport, session);
        openListening(transport, null, 1);

        // the failure of the first ping has been handled when a later ping is sent
        verify(session, timeout(Waits.STUCK.toMillis()).atLeast(3)).sendRequest(eq("ping"), isNull(), ArgumentMatchers.any());
        verify(session, never()).releaseListeningStream();
    }
}
