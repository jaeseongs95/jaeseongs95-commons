// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.modelcontextprotocol.spec.HttpHeaders;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpStreamableServerSession;
import io.modelcontextprotocol.spec.McpStreamableServerTransport;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import org.veridger.adapter.junit5.VeridgerKind;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies MCP session recovery after restart or idle eviction while rejecting arbitrary or forged
 * session IDs, isolating distinct OAuth clients sharing an author, and deduplicating
 * concurrent recovery of the same session ID.
 */
@VeridgerKind("UNIT")
@Isolated("captures the shared log of the bounded transport, which the other transport tests write to")
class StreamableHttpTransportSessionRecoveryTest {

    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
            + "\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},"
            + "\"clientInfo\":{\"name\":\"oauth-client\",\"version\":\"1.0\"}}}";
    private static final String NOTIFICATION = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}";
    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}";
    private static final String SHARED_SECRET = "restart-persistent-test-secret-value";

    private final JsonMapper rawMapper = JsonMapper.builder().build();
    @RegisterExtension
    private final TransportFixture fixture = new TransportFixture(rawMapper);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC);

    @AfterEach
    void clearCaller() {
        fixture.clearCaller();
    }

    // TODO-CASE Server-issued OAuth session ID transparently recovers across server restart and is reused on subsequent calls
    @Test
    @DisplayName("Server-issued OAuth session ID transparently recovers across server restart and is reused on subsequent calls")
    void serverIssuedSessionIdRecoversAcrossRestartAndReusesSession() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");

        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(beforeRestart, "fam-live"::equals);

        String issuedSessionId = initializeSession(beforeRestart, caller);
        assertThat(issuedSessionId).contains(".");

        // Simulate server restart: brand-new transport instance with the same restart-persistent secret
        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory restartFactory = mockFactory();
        afterRestart.setSessionFactory(restartFactory);
        fixture.liveFamilies(afterRestart, "fam-live"::equals);

        assertThat(sendPost(afterRestart, issuedSessionId, NOTIFICATION, caller).statusCode().value()).isEqualTo(202);
        assertThat(afterRestart.activeSessionCount()).isEqualTo(1);

        // Subsequent POST request and GET listening stream reuse the recovered session without invoking startSession again
        assertThat(sendPost(afterRestart, issuedSessionId, TOOLS_LIST, caller).statusCode().value()).isEqualTo(200);
        assertThat(sendGet(afterRestart, issuedSessionId, caller).statusCode().value()).isEqualTo(200);
        verify(restartFactory, times(1)).startSession(any());
    }

    // TODO-CASE Arbitrary, forged, malformed, or wrong-secret session IDs are never recovered and always return 404
    @Test
    @DisplayName("Arbitrary, forged, malformed, or wrong-secret session IDs are never recovered and always return 404")
    void arbitraryAndForgedSessionIdsAreRejected() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");

        StreamableHttpTransport transport = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory factory = mockFactory();
        transport.setSessionFactory(factory);
        fixture.liveFamilies(transport, "fam-live"::equals);

        // Client-invented and structurally invalid IDs (missing/edge dot, non-printable ASCII, >128 chars)
        assertThat(sendPost(transport, "arbitrary-session-id", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendPost(transport, ".leading-dot-tag", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendPost(transport, "trailing-dot.", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendPost(transport, "raw with space.tag", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendPost(transport, "raw\u007f.tag", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendPost(transport, "a".repeat(120) + ".0123456789", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendPost(transport, "raw.not-a-valid-mac-tag", NOTIFICATION, caller).statusCode().value())
                .isEqualTo(404);
        assertThat(sendGet(transport, "arbitrary-session-id", caller).statusCode().value()).isEqualTo(404);

        // Session ID issued under a different server secret
        StreamableHttpTransport otherServer = newTransport("different-server-secret-value");
        otherServer.setSessionFactory(mockFactory());
        fixture.liveFamilies(otherServer, "fam-live"::equals);
        String foreignId = initializeSession(otherServer, caller);

        assertThat(sendPost(transport, foreignId, NOTIFICATION, caller).statusCode().value()).isEqualTo(404);
        assertThat(transport.activeSessionCount()).isZero();
        verify(factory, times(0)).startSession(any());
    }

    // TODO-CASE Distinct clients sharing the same author cannot access or recover each other's sessions
    @Test
    @DisplayName("Distinct clients sharing the same author cannot access or recover each other's sessions")
    void crossClientSameAuthorRemainsIsolated() throws Exception {
        Caller clientA = oauthAuth("oauth:shared-author", "client-a", "fam-a");
        Caller clientB = oauthAuth("oauth:shared-author", "client-b", "fam-b");

        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(beforeRestart, ignored -> true);

        String sessionA = initializeSession(beforeRestart, clientA);

        // Live cross-client access -> 404
        assertThat(sendPost(beforeRestart, sessionA, NOTIFICATION, clientB).statusCode().value()).isEqualTo(404);

        // Post-restart recovery attempt by clientB using clientA's session ID -> 404
        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        afterRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(afterRestart, ignored -> true);
        assertThat(sendPost(afterRestart, sessionA, NOTIFICATION, clientB).statusCode().value()).isEqualTo(404);
        assertThat(afterRestart.activeSessionCount()).isZero();
    }

    // TODO-CASE Revoked OAuth token family is never recovered
    @Test
    @DisplayName("Revoked OAuth token family is never recovered")
    void revokedFamilyIsNotRecovered() throws Exception {
        Caller caller = oauthAuth("oauth:eeee3333ffff", "client-r", "fam-revoked");

        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(beforeRestart, ignored -> true);
        String issuedId = initializeSession(beforeRestart, caller);

        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        afterRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(afterRestart, "fam-live"::equals);

        assertThat(sendPost(afterRestart, issuedId, NOTIFICATION, caller).statusCode().value()).isEqualTo(404);
        assertThat(afterRestart.activeSessionCount()).isZero();
    }

    // TODO-CASE One OAuth client holds 17 sessions at once and none is reclaimed: the sessions of one principal have no limit of their own
    @Test
    @DisplayName("One OAuth client holds 17 sessions at once and none is reclaimed: the sessions of one principal have no limit of their "
            + "own")
    void oneClientHoldsMoreThanSixteenSessions() throws Exception {
        Caller client = oauthAuth("oauth:greedy", "client-greedy", "fam-greedy");

        StreamableHttpTransport transport = newTransport(SHARED_SECRET);
        transport.setSessionFactory(mockFactory());

        List<String> issued = new ArrayList<>();
        for (int number = 0; number < 17; number++) {
            issued.add(initializeSession(transport, client));
        }

        assertThat(issued).doesNotHaveDuplicates();
        assertThat(transport.activeSessionCount()).isEqualTo(17);
    }

    // TODO-CASE Concurrent recovery of the same session ID deduplicates into a single startSession call for both POST and GET followers
    @Test
    @DisplayName("Concurrent recovery of the same session ID deduplicates into a single startSession call for both POST and GET followers")
    void concurrentRecoveryOfSameSessionIdIsDeduplicated() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");

        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(beforeRestart, "fam-live"::equals);
        String issuedSessionId = initializeSession(beforeRestart, caller);

        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        CountDownLatch enteredStartSession = new CountDownLatch(1);
        CountDownLatch releaseStartSession = new CountDownLatch(1);
        AtomicInteger startCalls = new AtomicInteger();
        McpStreamableServerSession.Factory slowFactory = mock(McpStreamableServerSession.Factory.class);
        when(slowFactory.startSession(any())).thenAnswer(_ -> {
            int n = startCalls.incrementAndGet();
            enteredStartSession.countDown();
            assertThat(releaseStartSession.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
            McpStreamableServerSession s = mockSession("recovered-" + n);
            return new McpStreamableServerSession.McpStreamableServerSessionInit(s, Mono.just(initResult()));
        });
        CountDownLatch allCheckedFamily = new CountDownLatch(3);
        afterRestart.setSessionFactory(slowFactory);
        fixture.liveFamilies(afterRestart, fam -> {
            allCheckedFamily.countDown();
            return "fam-live".equals(fam);
        });

        List<Thread> followerThreads = new CopyOnWriteArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            try {
                Future<Integer> first = pool.submit(
                        () -> sendPost(afterRestart, issuedSessionId, NOTIFICATION, caller).statusCode().value());
                assertThat(enteredStartSession.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();

                Future<Integer> postFollower = pool.submit(() -> {
                    followerThreads.add(Thread.currentThread());
                    return sendPost(afterRestart, issuedSessionId, NOTIFICATION, caller).statusCode().value();
                });
                Future<Integer> getFollower = pool.submit(() -> {
                    followerThreads.add(Thread.currentThread());
                    return sendGet(afterRestart, issuedSessionId, caller).statusCode().value();
                });

                assertThat(allCheckedFamily.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
                awaitThreadsParked(followerThreads);
                releaseStartSession.countDown();

                assertThat(first.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(202);
                assertThat(postFollower.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(202);
                assertThat(getFollower.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(200);
                assertThat(startCalls.get()).isEqualTo(1);
                assertThat(afterRestart.activeSessionCount()).isEqualTo(1);
            } finally {
                releaseStartSession.countDown();
                pool.shutdownNow();
            }
        }
    }

    // TODO-CASE Concurrent recovery leader failure releases its claim and wakes followers cleanly with 404
    @Test
    @DisplayName("Concurrent recovery leader failure releases its claim and wakes followers cleanly with 404")
    void concurrentRecoveryLeaderFailureReleasesItsClaimAndWakesFollowers() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");

        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(beforeRestart, "fam-live"::equals);
        String issuedSessionId = initializeSession(beforeRestart, caller);

        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        CountDownLatch enteredStartSession = new CountDownLatch(1);
        CountDownLatch releaseFailure = new CountDownLatch(1);
        AtomicBoolean shouldFail = new AtomicBoolean(true);
        McpStreamableServerSession.Factory flakyFactory = mock(McpStreamableServerSession.Factory.class);
        when(flakyFactory.startSession(any())).thenAnswer(_ -> {
            if (shouldFail.get()) {
                enteredStartSession.countDown();
                assertThat(releaseFailure.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
                throw McpError.builder(McpSchema.ErrorCodes.INTERNAL_ERROR).message("backend down").build();
            }
            McpStreamableServerSession s = mockSession("recovered-after-retry");
            return new McpStreamableServerSession.McpStreamableServerSessionInit(s, Mono.just(initResult()));
        });
        CountDownLatch bothCheckedFamily = new CountDownLatch(2);
        afterRestart.setSessionFactory(flakyFactory);
        fixture.liveFamilies(afterRestart, fam -> {
            bothCheckedFamily.countDown();
            return "fam-live".equals(fam);
        });

        List<Thread> followerThreads = new CopyOnWriteArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            try {
                Future<Integer> leader = pool.submit(
                        () -> sendPost(afterRestart, issuedSessionId, NOTIFICATION, caller).statusCode().value());
                assertThat(enteredStartSession.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();

                Future<Integer> follower = pool.submit(() -> {
                    followerThreads.add(Thread.currentThread());
                    return sendPost(afterRestart, issuedSessionId, NOTIFICATION, caller).statusCode().value();
                });
                assertThat(bothCheckedFamily.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
                awaitThreadsParked(followerThreads);
                releaseFailure.countDown();

                assertThat(leader.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(404);
                assertThat(follower.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(404);
                assertThat(afterRestart.activeSessionCount()).isZero();
            } finally {
                releaseFailure.countDown();
                pool.shutdownNow();
            }
        }

        // The claim of the failed recovery was given up, so a retry recovers the session
        shouldFail.set(false);
        assertThat(sendPost(afterRestart, issuedSessionId, NOTIFICATION, caller).statusCode().value()).isEqualTo(202);
        assertThat(afterRestart.activeSessionCount()).isEqualTo(1);
    }

    // TODO-CASE Recovery fails closed on missing factory, shutdown, or liveFamilies exception, and closes sessions created mid-shutdown
    @Test
    @DisplayName("Recovery fails closed on missing factory, shutdown, or liveFamilies exception, and closes sessions created mid-shutdown")
    void recoveryFailsClosedOnMissingFactoryLiveCheckExceptionOrShutdownRace() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");

        StreamableHttpTransport issuer = newTransport(SHARED_SECRET);
        issuer.setSessionFactory(mockFactory());
        fixture.liveFamilies(issuer, "fam-live"::equals);
        String issuedId = initializeSession(issuer, caller);

        // 1. Missing sessionFactory -> 404
        StreamableHttpTransport noFactory = newTransport(SHARED_SECRET);
        fixture.liveFamilies(noFactory, "fam-live"::equals);
        assertThat(sendPost(noFactory, issuedId, NOTIFICATION, caller).statusCode().value()).isEqualTo(404);

        // 2. liveFamilies predicate throws RuntimeException -> fails closed with 404
        StreamableHttpTransport failingFamilyCheck = newTransport(SHARED_SECRET);
        failingFamilyCheck.setSessionFactory(mockFactory());
        fixture.liveFamilies(failingFamilyCheck, _ -> {
            throw new IllegalStateException("database unavailable");
        });
        assertThat(sendPost(failingFamilyCheck, issuedId, NOTIFICATION, caller).statusCode().value()).isEqualTo(404);

        // 2. Shutdown occurring while recovery startSession is in flight closes the duplicate recovered session
        StreamableHttpTransport shuttingDownMidRecovery = newTransport(SHARED_SECRET);
        CountDownLatch inStart = new CountDownLatch(1);
        CountDownLatch allowFinish = new CountDownLatch(1);
        McpStreamableServerSession orphanSession = mockSession("orphan-on-shutdown");
        McpStreamableServerSession.Factory midShutdownFactory = mock(McpStreamableServerSession.Factory.class);
        when(midShutdownFactory.startSession(any())).thenAnswer(_ -> {
            inStart.countDown();
            assertThat(allowFinish.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
            return new McpStreamableServerSession.McpStreamableServerSessionInit(orphanSession, Mono.just(initResult()));
        });
        shuttingDownMidRecovery.setSessionFactory(midShutdownFactory);
        fixture.liveFamilies(shuttingDownMidRecovery, "fam-live"::equals);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> recovering = pool.submit(
                    () -> sendPost(shuttingDownMidRecovery, issuedId, NOTIFICATION, caller).statusCode().value());
            assertThat(inStart.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
            shuttingDownMidRecovery.closeGracefully().block();
            allowFinish.countDown();

            assertThat(recovering.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(404);
            assertThat(shuttingDownMidRecovery.activeSessionCount()).isZero();
            verify(orphanSession).closeGracefully();
        } finally {
            pool.shutdownNow();
        }

        // Subsequent initialize after shutdown returns 503
        assertThat(sendPost(shuttingDownMidRecovery, null, INITIALIZE, caller).statusCode().value()).isEqualTo(503);
    }

    // TODO-CASE a session ID is redacted in logs, and a failed initialize of a caller with a family leaves no session behind
    @Test
    @DisplayName("session IDs are redacted, and a failed initialize leaves no session behind")
    void redactsSessionIdsAndCleansUpAfterAFailedInitialize() throws Exception {
        assertThat(StreamableHttpTransport.redactSessionId(null)).isEqualTo("<empty>");
        assertThat(StreamableHttpTransport.redactSessionId("   ")).isEqualTo("<empty>");

        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");
        StreamableHttpTransport failingInit = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory brokenFactory = mock(McpStreamableServerSession.Factory.class);
        when(brokenFactory.startSession(any()))
                .thenThrow(McpError.builder(McpSchema.ErrorCodes.INVALID_PARAMS).message("bad init").build())
                .thenAnswer(_ -> new McpStreamableServerSession.McpStreamableServerSessionInit(
                        mockSession("ok-after-fail"), Mono.just(initResult())));
        failingInit.setSessionFactory(brokenFactory);
        assertThat(sendPost(failingInit, null, INITIALIZE, caller).statusCode().value()).isEqualTo(400);
        assertThat(failingInit.activeSessionCount()).isZero();
        // and a second attempt succeeds
        assertThat(initializeSession(failingInit, caller)).isNotBlank();
    }

    // TODO-CASE Idle-evicted OAuth session transparently recovers on the next POST request
    @Test
    @DisplayName("Idle-evicted OAuth session transparently recovers on the next POST request")
    void idleEvictedOAuthSessionRecoversOnNextPost() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-09T10:00:00Z"));
        Clock mutableClock = mutableClock(now);

        StreamableHttpTransport transport = fixture.create(false, null,
                Duration.ofMinutes(5), SHARED_SECRET, mutableClock);
        McpStreamableServerSession.Factory factory = mockFactory();
        transport.setSessionFactory(factory);
        fixture.liveFamilies(transport, "fam-live"::equals);

        String issued = initializeSession(transport, caller);
        verify(factory, times(1)).startSession(any());

        now.set(now.get().plus(Duration.ofMinutes(6)));
        transport.evictIdleSessions();

        ServerResponse recovered = sendPost(transport, issued, NOTIFICATION, caller);
        assertThat(recovered.statusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(factory, times(2)).startSession(any());
    }

    // TODO-CASE DELETE /mcp never recovers a missing or post-restart session and returns 404
    @Test
    @DisplayName("DELETE /mcp never recovers a missing or post-restart session and returns 404")
    void deleteDoesNotRecoverRestartedSession() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");

        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        fixture.liveFamilies(beforeRestart, "fam-live"::equals);
        String issued = initializeSession(beforeRestart, caller);

        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory restartFactory = mockFactory();
        afterRestart.setSessionFactory(restartFactory);
        fixture.liveFamilies(afterRestart, "fam-live"::equals);

        ServerResponse response = sendDelete(afterRestart, issued, caller);
        assertThat(response.statusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(restartFactory, never()).startSession(any());
    }

    // TODO-CASE DEBUG logs and SseSessionTransport exceptions redact raw session IDs
    @Test
    @DisplayName("DEBUG logs and SseSessionTransport exceptions redact raw session IDs")
    void debugLogsAndSseTransportExceptionsRedactRawSessionId() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-09T10:00:00Z"));
        Clock mutableClock = mutableClock(now);

        StreamableHttpTransport transport = fixture.create(false, null,
                Duration.ofMinutes(5), SHARED_SECRET, mutableClock);

        String rawInternalId = "secret-session-token-1234567890abcdef";
        AtomicReference<@Nullable McpStreamableServerTransport> capturedSseTransport = new AtomicReference<>();
        McpStreamableServerSession session = mockSession(rawInternalId);
        when(session.listeningStream(any())).thenAnswer(inv -> {
            capturedSseTransport.set(inv.getArgument(0));
            return mock(McpStreamableServerSession.McpStreamableServerSessionStream.class);
        });
        McpStreamableServerSession.Factory factory = mock(McpStreamableServerSession.Factory.class);
        when(factory.startSession(any())).thenReturn(
                new McpStreamableServerSession.McpStreamableServerSessionInit(session, Mono.just(initResult())));
        transport.setSessionFactory(factory);
        fixture.liveFamilies(transport, "fam-live"::equals);

        Logger transportLogger = (Logger) LoggerFactory.getLogger(StreamableHttpTransport.class);
        Level previousLevel = transportLogger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        transportLogger.addAppender(appender);
        transportLogger.setLevel(Level.DEBUG);
        try {
            String issued = initializeSession(transport, caller);

            ServerResponse getResponse = sendGet(transport, issued, caller);
            assertThat(getResponse.statusCode()).isEqualTo(HttpStatus.OK);
            MockHttpServletRequest mockReq = new MockHttpServletRequest(HttpMethod.GET.name(), "/mcp");
            mockReq.setAsyncSupported(true);
            getResponse.writeTo(mockReq, new MockHttpServletResponse(),
                    () -> List.of(new StringHttpMessageConverter()));

            McpStreamableServerTransport sseTransport = capturedSseTransport.get();
            assertThat(sseTransport).isNotNull();
            sseTransport.close();

            McpSchema.JSONRPCNotification notification = new McpSchema.JSONRPCNotification(
                    McpSchema.JSONRPC_VERSION, "notifications/test", null);
            assertThatThrownBy(() -> sseTransport.sendMessage(notification).block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(StreamableHttpTransport.redactSessionId(issued))
                    .hasMessageNotContaining(issued);

            now.set(now.get().plus(Duration.ofMinutes(6)));
            transport.evictIdleSessions();

            List<String> messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertThat(messages).anySatisfy(msg -> assertThat(msg)
                    .contains("evicting idle MCP session")
                    .contains(StreamableHttpTransport.redactSessionId(rawInternalId)));
            assertThat(messages).noneSatisfy(msg -> assertThat(msg).contains(rawInternalId));
            assertThat(messages).noneSatisfy(msg -> assertThat(msg).contains(issued));
        } finally {
            transportLogger.detachAppender(appender);
            transportLogger.setLevel(previousLevel);
        }
    }

    // TODO-CASE Concurrent OAuth initializations and recovery races with completion or shutdown stay consistent
    @Test
    @DisplayName("Concurrent OAuth initializations and recovery races with completion or shutdown stay consistent")
    void concurrentOAuthInitAndPostLiveCheckRaces() throws Exception {
        Caller callerA = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-a");
        Caller callerB = oauthAuth("oauth:bbbb2222cccc", "client-b", "fam-b");

        // 1. Two concurrent OAuth initialize calls for the same principal each get a session
        StreamableHttpTransport concurrentInit = newTransport(SHARED_SECRET);
        CountDownLatch bothEntered = new CountDownLatch(2);
        CountDownLatch releaseInits = new CountDownLatch(1);
        AtomicInteger initSeq = new AtomicInteger();
        McpStreamableServerSession.Factory barrierFactory = mock(McpStreamableServerSession.Factory.class);
        when(barrierFactory.startSession(any())).thenAnswer(_ -> {
            int n = initSeq.incrementAndGet();
            bothEntered.countDown();
            assertThat(releaseInits.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
            return new McpStreamableServerSession.McpStreamableServerSessionInit(
                    mockSession("init-" + n), Mono.just(initResult()));
        });
        concurrentInit.setSessionFactory(barrierFactory);
        fixture.liveFamilies(concurrentInit, ignored -> true);

        String issuedA1;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            try {
                Future<String> f1 = pool.submit(() -> initializeSession(concurrentInit, callerA));
                Future<String> f2 = pool.submit(() -> initializeSession(concurrentInit, callerA));
                assertThat(bothEntered.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
                releaseInits.countDown();
                issuedA1 = f1.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS);
                assertThat(f2.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isNotEqualTo(issuedA1);
            } finally {
                releaseInits.countDown();
                pool.shutdownNow();
            }
        }
        assertThat(concurrentInit.activeSessionCount()).isEqualTo(2);
        // another principal does not get the session, live as it is
        assertThat(sendPost(concurrentInit, issuedA1, NOTIFICATION, callerB).statusCode().value()).isEqualTo(404);

        // A server that has no session factory yet recovers nothing
        StreamableHttpTransport withoutFactory = newTransport(SHARED_SECRET);
        fixture.liveFamilies(withoutFactory, _ -> true);
        assertThat(sendPost(withoutFactory, issuedA1, NOTIFICATION, callerA).statusCode().value()).isEqualTo(404);

        // 2. Shutdown occurring inside liveFamilies check before recovery acquires admissionLock returns 404
        StreamableHttpTransport closeBeforeLock = newTransport(SHARED_SECRET);
        closeBeforeLock.setSessionFactory(mockFactory());
        fixture.liveFamilies(closeBeforeLock, _ -> {
            closeBeforeLock.closeGracefully().block();
            return true;
        });
        assertThat(sendPost(closeBeforeLock, issuedA1, NOTIFICATION, callerA).statusCode().value()).isEqualTo(404);

        // 3. Second request paused inside liveFamilies while first request finishes recovery reuses existing session
        StreamableHttpTransport existingAfterLiveCheck = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory singleFactory = mockFactory();
        existingAfterLiveCheck.setSessionFactory(singleFactory);
        CountDownLatch secondInLiveCheck = new CountDownLatch(1);
        CompletableFuture<@Nullable Void> allowSecondToLock = new CompletableFuture<>();
        AtomicInteger liveChecks = new AtomicInteger();
        fixture.liveFamilies(existingAfterLiveCheck, _ -> {
            if (liveChecks.incrementAndGet() == 1) {
                secondInLiveCheck.countDown();
                allowSecondToLock.join();
            }
            return true;
        });
        try (ExecutorService racePool = Executors.newSingleThreadExecutor()) {
            try {
                Future<Integer> delayed = racePool.submit(
                        () -> sendPost(existingAfterLiveCheck, issuedA1, NOTIFICATION, callerA).statusCode().value());
                assertThat(secondInLiveCheck.await(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isTrue();
                // First recovery completes while delayed thread is paused right after liveFamilies started
                assertThat(sendPost(existingAfterLiveCheck, issuedA1, NOTIFICATION, callerA).statusCode().value())
                        .isEqualTo(202);
                allowSecondToLock.complete(null);
                assertThat(delayed.get(Waits.STUCK.toSeconds(), TimeUnit.SECONDS)).isEqualTo(202);
                verify(singleFactory, times(1)).startSession(any());
            } finally {
                allowSecondToLock.complete(null);
                racePool.shutdownNow();
            }
        }
    }

    // TODO-CASE A session that DELETE ended is not recovered and stays 404 for as long as its token family is live
    @Test
    @DisplayName("A session that DELETE ended is not recovered and stays 404 for as long as its token family is live")
    void deletedSessionIsNotRecovered() throws Exception {
        Caller caller = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-live");
        StreamableHttpTransport transport = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory factory = mockFactory();
        transport.setSessionFactory(factory);
        AtomicInteger familyChecks = new AtomicInteger();
        AtomicBoolean familyLive = new AtomicBoolean(true);
        fixture.liveFamilies(transport, _ -> {
            familyChecks.incrementAndGet();
            return familyLive.get();
        });
        String issued = initializeSession(transport, caller);

        assertThat(sendDelete(transport, issued, caller).statusCode()).isEqualTo(HttpStatus.OK);
        transport.evictIdleSessions();

        assertThat(sendPost(transport, issued, NOTIFICATION, caller).statusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(sendPost(transport, issued, TOOLS_LIST, caller).statusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(sendGet(transport, issued, caller).statusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(transport.activeSessionCount()).isZero();
        verify(factory, times(1)).startSession(any());

        // Once the family is dead the ID is forgotten: the next sweep has no family left to ask about
        familyLive.set(false);
        transport.evictIdleSessions();
        int checksAfterForgetting = familyChecks.get();
        transport.evictIdleSessions();
        assertThat(familyChecks).hasValue(checksAfterForgetting);
    }

    // TODO-CASE A session ID is recovered only by the token family it was issued to, not by a later family of the same client
    @Test
    @DisplayName("A session ID is recovered only by the token family it was issued to, not by a later family of the same client")
    void sessionIdIsRecoveredOnlyByItsTokenFamily() throws Exception {
        StreamableHttpTransport beforeRestart = newTransport(SHARED_SECRET);
        beforeRestart.setSessionFactory(mockFactory());
        String issued = initializeSession(beforeRestart, oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-first"));

        StreamableHttpTransport afterRestart = newTransport(SHARED_SECRET);
        McpStreamableServerSession.Factory restartFactory = mockFactory();
        afterRestart.setSessionFactory(restartFactory);

        Caller authorizedAgain = oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-second");
        assertThat(sendPost(afterRestart, issued, NOTIFICATION, authorizedAgain).statusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        verify(restartFactory, never()).startSession(any());
    }

    private static void awaitThreadsParked(List<Thread> threads) {
        long deadline = System.nanoTime() + Waits.STUCK.toNanos();
        while (System.nanoTime() < deadline) {
            boolean allParked = !threads.isEmpty() && threads.stream().allMatch(t -> {
                Thread.State state = t.getState();
                return state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING;
            });
            if (allParked) {
                return;
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("Follower threads did not park on inFlightRecoveries before the deadline");
    }

    private static Clock mutableClock(AtomicReference<Instant> now) {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
    }

    // TODO-CASE the idle sweep forgets the deleted sessions of ended families even when no family is live for streams, and keeps those of unended ones
    @Test
    @DisplayName("the idle sweep forgets the deleted sessions of ended families and keeps those whose family has not ended")
    void theSweepForgetsTheDeletedSessionsOfEndedFamiliesWithNoFamilyLive() {
        StreamableHttpTransport transport = newTransport(SHARED_SECRET);
        fixture.families(transport, _ -> Set.of(), asked -> Set.of("fam-live"));
        McpSessions sessions = fixture.sessions(transport);
        for (String family : List.of("fam-dead", "fam-live")) {
            assertThat(sessions.register("session-" + family, mock(McpStreamableServerSession.class), "caller", family)).isTrue();
            assertThat(sessions.remove("session-" + family, "caller").entry()).isNotNull();
        }

        transport.evictIdleSessions();

        assertThat(sessions.endedFamilies()).containsExactly("fam-live");
    }

    // TODO-CASE a failing check of the deleted sessions does not keep the revoked stream open
    @Test
    @DisplayName("without pings, a failing check of the deleted sessions does not skip the release of a revoked stream")
    void aFailingForgettingCheckDoesNotKeepARevokedStream() throws Exception {
        StreamableHttpTransport transport = fixture.create(false, null, Duration.ofMillis(200), clock);
        fixture.families(transport, _ -> Set.of(), _ -> {
            throw new IllegalStateException("database unavailable");
        });
        McpSessions sessions = fixture.sessions(transport);
        assertThat(sessions.register("session-ended", mock(McpStreamableServerSession.class), "caller", "fam-ended")).isTrue();
        assertThat(sessions.remove("session-ended", "caller").entry()).isNotNull();
        McpStreamableServerSession silent = mockSession("s-silent");
        when(silent.hasListeningStream()).thenReturn(true);
        McpStreamableServerSession.Factory factory = mock(McpStreamableServerSession.Factory.class);
        when(factory.startSession(any())).thenReturn(
                new McpStreamableServerSession.McpStreamableServerSessionInit(silent, Mono.just(initResult())));
        transport.setSessionFactory(factory);
        String issued = initializeSession(transport, oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-gone"));
        // the stream is opened with the family of its session entry
        ServerResponse response = sendGet(transport, issued, oauthAuth("oauth:aaaa1111bbbb", "client-a", "fam-gone"));
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.GET.name(), "/mcp");
        request.setAsyncSupported(true);
        response.writeTo(request, new MockHttpServletResponse(), () -> List.of(new StringHttpMessageConverter()));

        verify(silent, timeout(Waits.STUCK.toMillis()).atLeastOnce()).releaseListeningStream();
    }

    private StreamableHttpTransport newTransport(@Nullable String secret) {
        return fixture.create(false, null, Duration.ofMinutes(5), secret, clock);
    }

    private String initializeSession(StreamableHttpTransport target, Caller auth)
            throws Exception {
        ServerResponse response = sendPost(target, null, INITIALIZE, auth);
        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK);
        String sessionId = response.headers().getFirst(HttpHeaders.MCP_SESSION_ID);
        assertThat(sessionId).isNotBlank();
        return sessionId;
    }

    private ServerResponse sendPost(StreamableHttpTransport target, @Nullable String sessionId, String body,
            Caller auth) throws Exception {
        fixture.actAs(auth);
        try {
            ServerRequest serverRequest = ServerRequest.create(postRequest(sessionId, body, auth),
                    List.of(new StringHttpMessageConverter()));
            HandlerFunction<ServerResponse> handler = target.getRouterFunction().route(serverRequest).orElseThrow();
            return handler.handle(serverRequest);
        } finally {
            fixture.clearCaller();
        }
    }

    private static MockHttpServletRequest postRequest(@Nullable String sessionId, String body,
            Caller auth) {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST.name(), "/mcp");
        request.addHeader("Accept", MediaType.APPLICATION_JSON_VALUE + ", " + MediaType.TEXT_EVENT_STREAM_VALUE);
        if (sessionId != null) {
            request.addHeader(HttpHeaders.MCP_SESSION_ID, sessionId);
        }
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private ServerResponse sendGet(StreamableHttpTransport target, String sessionId,
            Caller auth) throws Exception {
        fixture.actAs(auth);
        try {
            MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.GET.name(), "/mcp");
                request.addHeader("Accept", MediaType.TEXT_EVENT_STREAM_VALUE);
            request.addHeader(HttpHeaders.MCP_SESSION_ID, sessionId);
            ServerRequest serverRequest = ServerRequest.create(request, List.of(new StringHttpMessageConverter()));
            HandlerFunction<ServerResponse> handler = target.getRouterFunction().route(serverRequest).orElseThrow();
            return handler.handle(serverRequest);
        } finally {
            fixture.clearCaller();
        }
    }

    private ServerResponse sendDelete(StreamableHttpTransport target, String sessionId,
            Caller auth) throws Exception {
        fixture.actAs(auth);
        try {
            MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.DELETE.name(), "/mcp");
                request.addHeader(HttpHeaders.MCP_SESSION_ID, sessionId);
            ServerRequest serverRequest = ServerRequest.create(request, List.of(new StringHttpMessageConverter()));
            HandlerFunction<ServerResponse> handler = target.getRouterFunction().route(serverRequest).orElseThrow();
            return handler.handle(serverRequest);
        } finally {
            fixture.clearCaller();
        }
    }

    private static Caller oauthAuth(String author, String clientId, String familyId) {
        return new Caller("oauth:" + clientId + ":" + author, author, familyId);
    }

    private static McpStreamableServerSession.Factory mockFactory() {
        AtomicInteger counter = new AtomicInteger();
        McpStreamableServerSession.Factory factory = mock(McpStreamableServerSession.Factory.class);
        when(factory.startSession(any())).thenAnswer(_ -> {
            McpStreamableServerSession s = mockSession("internal-" + counter.incrementAndGet());
            return new McpStreamableServerSession.McpStreamableServerSessionInit(s, Mono.just(initResult()));
        });
        return factory;
    }

    private static McpStreamableServerSession mockSession(String id) {
        McpStreamableServerSession session = mock(McpStreamableServerSession.class);
        when(session.getId()).thenReturn(id);
        when(session.accept(any(McpSchema.JSONRPCNotification.class))).thenReturn(Mono.empty());
        when(session.closeGracefully()).thenReturn(Mono.empty());
        when(session.delete()).thenReturn(Mono.empty());
        return session;
    }

    private static McpSchema.InitializeResult initResult() {
        return mock(McpSchema.InitializeResult.class);
    }
}
