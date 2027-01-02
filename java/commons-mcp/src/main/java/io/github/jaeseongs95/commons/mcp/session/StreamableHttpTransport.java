// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import io.github.jaeseongs95.commons.base.Digests;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.HttpHeaders;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSession;
import io.modelcontextprotocol.spec.McpStreamableServerSession;
import io.modelcontextprotocol.spec.McpStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.ProtocolVersions;
import io.modelcontextprotocol.util.KeepAliveScheduler;
import jakarta.servlet.ServletException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Streamable HTTP transport of an MCP server on Spring Web MVC. The standard transports of the SDK bind no session to the caller that opened it, recover none
 * after a restart, drop a {@code list_changed} notification of a session without a listening stream and cannot end the stream of a caller whose grant ended, and
 * the Web MVC provider of Spring AI is final; this one does those things:
 * <ul>
 * <li>Idle session eviction. Requests in flight are protected from eviction.</li>
 * <li>Keep-alive pings of listening streams only, so a client that only posts sees no failure, and a stream whose ping goes unanswered is released.</li>
 * <li>Every session is bound to the {@link Caller#principalKey() principal key} of its caller ({@link Callers}), so one caller can never attach to, post to or delete
 * another caller's session. The author of the caller travels in the {@link McpTransportContext} under {@link #AUTHOR_KEY}.</li>
 * <li>A session whose listening stream is not open yet, or is gone, cannot receive a {@code list_changed} notification. It is kept and sent when the session
 * opens its next listening stream.</li>
 * <li>A session ID of a caller with a family ({@link SessionIds}) is established again after the server lost the session, while the family holds
 * ({@link FamilyLiveness}).</li>
 * <li>A listening stream has no end of its own, so the graceful shutdown of the web server would wait for it until its time limit. The transport therefore stops
 * first and ends the listening streams; calls that run already finish.</li>
 * </ul>
 * The application registers it as a bean and registers {@link #getRouterFunction()} as the router function of the endpoint.
 */
@Slf4j
public final class StreamableHttpTransport implements McpStreamableServerTransportProvider, SmartLifecycle {
    /** The type of the server-sent events that carry the messages. */
    public static final String MESSAGE_EVENT_TYPE = "message";
    /** The key of the {@link McpTransportContext} under which the {@link Caller#authorId() author} of a call travels. */
    public static final String AUTHOR_KEY = "mcp.transport.author";

    // The sweep runs no more often than this, whatever the idle time is set to.
    private static final Duration MIN_SWEEP_INTERVAL = Duration.ofMillis(50);
    private static final Duration MAX_SWEEP_INTERVAL = Duration.ofMinutes(1);
    /**
     * The notifications that say a list of the server changed. Each is a state (the list is no longer what the client
     * listed), not an event, so one that a session missed is kept, at most once per method, and sent on its next
     * listening stream.
     */
    private static final Set<String> LIST_CHANGED_METHODS = Set.of(McpSchema.METHOD_NOTIFICATION_TOOLS_LIST_CHANGED,
            McpSchema.METHOD_NOTIFICATION_RESOURCES_LIST_CHANGED, McpSchema.METHOD_NOTIFICATION_PROMPTS_LIST_CHANGED);

    /**
     * The settings of the transport.
     *
     * @param endpoint the path of the MCP endpoint
     * @param disallowDelete whether a client may not delete its session
     * @param keepAlive the interval of the keep-alive pings ({@link KeepAlive#resolve}), or {@code null} for none
     */
    public record Settings(String endpoint, boolean disallowDelete, @Nullable Duration keepAlive) {

        /**
         * Refuses settings that cannot serve.
         *
         * @throws NullPointerException when {@code endpoint} is {@code null}
         * @throws IllegalArgumentException when {@code keepAlive} is not positive
         */
        public Settings {
            Objects.requireNonNull(endpoint, "endpoint");
            if (keepAlive != null && !keepAlive.isPositive()) {
                throw new IllegalArgumentException("the keep-alive interval must be positive");
            }
        }
    }

    /** A listening stream that a round of the liveness check looks at, as it was when the round began. */
    private record CheckedStream(McpSessionEntry entry, McpSessionEntry.@Nullable ListeningOpening opening, @Nullable String family) {

        static CheckedStream of(McpSessionEntry entry) {
            McpSessionEntry.ListeningOpening opening = entry.listening;
            return new CheckedStream(entry, opening, opening == null ? null : opening.family());
        }
    }

    /**
     * What a keep-alive round pings: the session, with the stream it had when the ping was sent, so that an unanswered ping releases that stream and not one that
     * the client opened while the ping was waiting.
     */
    @RequiredArgsConstructor
    private static final class Pinged implements McpSession {

        private final CheckedStream stream;

        @Override
        public <T> Mono<T> sendRequest(String method, @Nullable Object requestParams, TypeRef<T> typeRef) {
            return stream.entry().session.sendRequest(method, requestParams, typeRef);
        }

        @Override
        public Mono<Void> sendNotification(String method, @Nullable Object params) {
            return stream.entry().session.sendNotification(method, params);
        }

        @Override
        public Mono<Void> closeGracefully() {
            return stream.entry().session.closeGracefully();
        }

        @Override
        public void close() {
            stream.entry().session.close();
        }

        @Override
        public String toString() {
            return redactSessionId(stream.entry().session.getId());
        }
    }

    private final McpJsonMapper jsonMapper;
    private final boolean disallowDelete;
    private final McpSessions sessions;
    private final SessionIds sessionIds;
    private final Callers callers;
    private final FamilyLiveness families;
    private final RouterFunction<ServerResponse> routerFunction;
    private volatile McpStreamableServerSession.@Nullable Factory sessionFactory;
    private volatile boolean running;
    private final @Nullable KeepAliveScheduler keepAliveScheduler;
    private final Disposable idleSweepSubscription;

    /**
     * Starts the keep-alive pings and the sweep of idle sessions.
     *
     * @param jsonMapper writes and reads the messages
     * @param settings the settings
     * @param sessions the store of the sessions
     * @param callers tells who sent a request
     * @param families tells whether the grants of the callers hold
     * @param sessionIds makes and checks the session IDs of callers with a family
     */
    public StreamableHttpTransport(JsonMapper jsonMapper, Settings settings, McpSessions sessions, Callers callers, FamilyLiveness families,
            SessionIds sessionIds) {
        this.jsonMapper = new JacksonMcpJsonMapper(jsonMapper);
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.callers = Objects.requireNonNull(callers, "callers");
        this.families = Objects.requireNonNull(families, "families");
        this.sessionIds = Objects.requireNonNull(sessionIds, "sessionIds");
        String mcpEndpoint = settings.endpoint();
        this.disallowDelete = settings.disallowDelete();
        Duration keepAliveInterval = settings.keepAlive();
        this.routerFunction = RouterFunctions.route()
                .GET(mcpEndpoint, this::handleGet)
                .POST(mcpEndpoint, this::handlePost)
                .DELETE(mcpEndpoint, this::handleDelete)
                .build();
        if (keepAliveInterval != null) {
            this.keepAliveScheduler = KeepAliveScheduler
                    .builder(() -> {
                        if (sessions.isClosing()) {
                            return Flux.empty();
                        }
                        // only the streams that this round checked: one that opens during the check waits for the next round
                        return Flux.fromIterable(releaseRevokedStreams())
                                .<McpSession>map(Pinged::new);
                    })
                    .initialDelay(keepAliveInterval)
                    .interval(keepAliveInterval)
                    .onPingFailure(failed -> {
                        if (failed instanceof Pinged pinged && release(pinged.stream)) {
                            LOG.debug("keep-alive ping failed for SSE stream of session {}; released the stream", pinged);
                        }
                    })
                    .build();
            this.keepAliveScheduler.start();
        } else {
            this.keepAliveScheduler = null;
        }
        Duration sweepInterval = computeSweepInterval(sessions.idleTimeout());
        this.idleSweepSubscription = Flux.interval(sweepInterval, sweepInterval)
                .subscribe(ignored -> runIdleSweep(),
                        err -> LOG.warn("idle MCP session sweep stream terminated unexpectedly: {}",
                                err.getMessage(), err));
    }

    private void runIdleSweep() {
        // The release comes first and each step has its own catch: a failing check of the deleted sessions must not keep a revoked stream open.
        if (keepAliveScheduler == null) {
            // no ping checks the token family of a silent stream, so the sweep does
            sweep(this::releaseRevokedStreams);
        }
        sweep(this::evictIdleSessions);
    }

    private static void sweep(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException failure) {
            LOG.warn("idle MCP session sweep failed: {}", failure.getMessage(), failure);
        }
    }

    static Duration computeSweepInterval(Duration idleTimeout) {
        Duration quarter = idleTimeout.dividedBy(4);
        if (quarter.compareTo(MIN_SWEEP_INTERVAL) < 0) {
            return MIN_SWEEP_INTERVAL;
        }
        if (quarter.compareTo(MAX_SWEEP_INTERVAL) > 0) {
            return MAX_SWEEP_INTERVAL;
        }
        return quarter;
    }

    @Override
    public void setSessionFactory(McpStreamableServerSession.Factory sessionFactory) {
        this.sessionFactory = sessionFactory;
    }

    /**
     * The routes of the endpoint.
     *
     * @return the router function
     */
    public RouterFunction<ServerResponse> getRouterFunction() {
        return routerFunction;
    }

    /**
     * How many sessions the server keeps.
     *
     * @return the number of sessions
     */
    public int activeSessionCount() {
        return sessions.size();
    }

    /**
     * Whether the session has a listening stream ({@code GET /mcp}). A client opens it after its {@code initialize},
     * on its own; until it is open, {@link #notifyClients} sends nothing to the session, and only a {@code list_changed}
     * notification sent then reaches it later, when the stream opens.
     *
     * @param sessionId the ID of a session, or {@code null}
     * @return whether the session has a listening stream; {@code false} for no session
     */
    public boolean hasListeningStream(@Nullable String sessionId) {
        McpSessionEntry entry = sessionId == null ? null : sessions.find(sessionId);
        return entry != null && entry.session.hasListeningStream();
    }

    @Override
    public Mono<Void> notifyClients(String method, @Nullable Object params) {
        if (sessions.isEmpty()) {
            return Mono.empty();
        }
        boolean keep = LIST_CHANGED_METHODS.contains(method);
        return Mono.fromRunnable(() -> {
            // a stream of a family that is no longer live is released here, so it is not sent to below
            releaseRevokedStreams();
            for (McpSessionEntry entry : sessions.all()) {
                // Under the lock no listening stream opens between the check and the sending (or keeping). An opening
                // stream sends what was kept, so every notification is either sent now or kept for that stream.
                entry.streamLock.lock();
                try {
                    if (!entry.session.hasListeningStream() || sendFailed(entry, method, params)) {
                        if (keep) {
                            entry.missedChanges.put(method, params);
                        }
                    }
                } finally {
                    entry.streamLock.unlock();
                }
            }
        });
    }

    /** Sends the notification to the listening stream of the session and answers whether sending failed. */
    private static boolean sendFailed(McpSessionEntry entry, String method, @Nullable Object params) {
        try {
            entry.session.sendNotification(method, params).block();
            return false;
        } catch (IllegalStateException | McpError failure) {
            LOG.debug("failed to notify session {}: {}", redactSessionId(entry.session.getId()), failure.getMessage());
            return true;
        }
    }

    /**
     * Sends the {@code list_changed} notifications that the session missed to the listening stream that was just
     * opened. Called while holding the stream lock of the session, right after the stream became the listening one; a
     * notification that cannot be sent stays kept for the next stream.
     */
    private static void sendMissedChanges(McpSessionEntry entry) {
        if (entry.missedChanges.isEmpty()) {
            return;
        }
        Map<String, @Nullable Object> missed = new LinkedHashMap<>(entry.missedChanges);
        entry.missedChanges.clear();
        for (Map.Entry<String, @Nullable Object> change : missed.entrySet()) {
            if (sendFailed(entry, change.getKey(), change.getValue())) {
                entry.missedChanges.put(change.getKey(), change.getValue());
            }
        }
    }

    @Override
    public void start() {
        sessions.open();
        running = true;
    }

    /** Refuses new requests and ends the listening streams. A call that runs keeps its session and its answer. */
    @Override
    public void stop() {
        sessions.refuseNew();
        for (McpSessionEntry entry : sessions.all()) {
            entry.streamLock.lock();
            try {
                entry.listening = null;
                entry.session.releaseListeningStream();
            } finally {
                entry.streamLock.unlock();
            }
        }
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Stops before the web server begins its graceful shutdown: the highest phase stops first. */
    @Override
    public int getPhase() {
        return WebServerApplicationContext.GRACEFUL_SHUTDOWN_PHASE + 1;
    }

    /** Not paused with a context that is only unused for a while: its clients stay connected, as the web server does. */
    @Override
    public boolean isPauseable() {
        return false;
    }

    @Override
    public Mono<Void> closeGracefully() {
        return Mono.defer(() -> {
            List<McpSessionEntry> snapshot = sessions.closeAll();
            if (keepAliveScheduler != null) {
                keepAliveScheduler.shutdown();
            }
            idleSweepSubscription.dispose();
            return Flux.fromIterable(snapshot)
                    .concatMap(entry -> closeAtShutdown(entry.session))
                    .then();
        });
    }

    /** Closes the session; one that is broken already is logged and does not keep the others from being closed. */
    private static Mono<Void> closeAtShutdown(McpStreamableServerSession session) {
        return Mono.defer(session::closeGracefully)
                .onErrorResume(failure -> failure instanceof IllegalStateException || failure instanceof McpError,
                        failure -> {
                            LOG.debug("failed to close session {} during shutdown: {}", redactSessionId(session.getId()),
                                    failure.getMessage());
                            return Mono.empty();
                        });
    }

    /** Evicts expired sessions after their in-flight requests have finished, and forgets the deleted sessions of families that ended. */
    public void evictIdleSessions() {
        sessions.removeExpired().forEach(entry -> closeEvictedSession(entry.session));
        forgetEndedSessions();
    }

    /**
     * Forgets the deleted sessions whose token family has ended. Whether a family has ended is a fact of the family and not of whether sign-in by a grant is on: a
     * family that ended stays so, and a family that has not keeps its deleted sessions. A failed check forgets nothing.
     */
    private void forgetEndedSessions() {
        Set<String> ended = sessions.endedFamilies();
        if (ended.isEmpty()) {
            return;
        }
        Set<String> dead = new HashSet<>(ended);
        dead.removeAll(families.unendedOf(ended));
        sessions.forgetEnded(dead);
    }

    /**
     * Closes the listening streams whose family no longer holds, and returns those that stay. It runs before every notification and every round of keep-alive
     * pings (with the pings off, at every idle sweep) and asks about the families of all streams at once. A stream of a caller without a family stays. A failure
     * of the check closes the streams that it asked about (a client opens its stream again with a token that is checked then). A stream that opens while the
     * check runs is not among the returned ones.
     */
    private List<CheckedStream> releaseRevokedStreams() {
        List<CheckedStream> staying = new ArrayList<>();
        List<CheckedStream> checked = new ArrayList<>();
        Set<String> asked = new LinkedHashSet<>();
        for (McpSessionEntry entry : sessions.all()) {
            // the stream is looked at before its opening, which is written before the stream is attached
            if (!entry.session.hasListeningStream()) {
                continue;
            }
            CheckedStream stream = CheckedStream.of(entry);
            String family = stream.family();
            if (family == null) {
                staying.add(stream);
            } else {
                checked.add(stream);
                asked.add(family);
            }
        }
        if (checked.isEmpty()) {
            return staying;
        }
        Set<String> live = liveOf(asked);
        for (CheckedStream stream : checked) {
            if (live.contains(stream.family())) {
                staying.add(stream);
            } else if (release(stream)) {
                LOG.debug("token family of the SSE stream of session {} is no longer live; released stream",
                        redactSessionId(stream.entry().session.getId()));
            } else {
                staying.add(CheckedStream.of(stream.entry()));
            }
        }
        return staying;
    }

    /** The families that are live: none when the check fails. */
    private Set<String> liveOf(Set<String> asked) {
        try {
            return families.liveOf(asked);
        } catch (RuntimeException failure) {
            LOG.debug("token family check failed for SSE streams of {} families: {}", asked.size(), failure.getMessage());
            return Set.of();
        }
    }

    /** Releases the stream unless another one was opened since it was looked at, and answers whether it released it. */
    private boolean release(CheckedStream stream) {
        McpSessionEntry entry = stream.entry();
        entry.streamLock.lock();
        try {
            if (!Objects.equals(stream.opening(), entry.listening)) {
                // the client opened another stream meanwhile, authenticated when it opened: that one has its own check
                return false;
            }
            entry.listening = null;
            entry.session.releaseListeningStream();
            return true;
        } finally {
            entry.streamLock.unlock();
        }
    }

    private static McpTransportContext buildTransportContext(Caller caller) {
        String author = caller.authorId();
        return author == null ? McpTransportContext.EMPTY : McpTransportContext.create(Map.of(AUTHOR_KEY, author));
    }

    private void closeEvictedSession(McpStreamableServerSession session) {
        LOG.debug("evicting idle MCP session {}", redactSessionId(session.getId()));
        try {
            session.closeGracefully()
                    .doOnError(err -> LOG.debug("error closing evicted MCP session {}: {}",
                            redactSessionId(session.getId()), err.getMessage()))
                    .onErrorComplete()
                    .subscribe();
        } catch (RuntimeException failure) {
            LOG.debug("error initiating close of evicted MCP session {}: {}", redactSessionId(session.getId()),
                    failure.getMessage());
        }
    }

    private @Nullable McpSessionEntry acquireSession(String sessionId, String expectedPrincipalKey, boolean trackRequest,
            String method) {
        return accepted(sessions.acquire(sessionId, expectedPrincipalKey, trackRequest), expectedPrincipalKey, method);
    }

    /** The session that was asked for, or null with the reason of the refusal in the log. */
    private static @Nullable McpSessionEntry accepted(McpSessions.Acquired acquired, String principalKey, String method) {
        McpSessions.Rejection rejection = acquired.rejection();
        if (rejection != null) {
            LOG.info("mcp transport rejected: method={} status=404 reason={} principal={}",
                    method, rejection.reason(), principalKey);
        }
        return acquired.entry();
    }

    /**
     * Acquires an active session or, for a caller with a family presenting an
     * {@code mcp-session-id} that {@link SessionIds} says is theirs and whose family may be recovered, transparently re-establishes an in-memory session after
     * a server restart or idle eviction. Arbitrary or cross-principal session IDs and the IDs of deleted sessions are rejected,
     * and concurrent requests for the same {@code mcp-session-id} share a single recovery.
     */
    private @Nullable McpSessionEntry acquireOrRecoverSession(String sessionId, Caller principal,
            boolean trackRequest, String method) {
        McpSessions.Acquired known = sessions.acquire(sessionId, principal.principalKey(), trackRequest);
        if (known.rejection() != McpSessions.Rejection.SESSION_NOT_FOUND) {
            return accepted(known, principal.principalKey(), method);
        }
        String family = principal.family();
        if (family == null || !sessionIds.belongsTo(sessionId, principal)) {
            LOG.info("mcp transport rejected: method={} status=404 reason=session_not_found principal={}",
                    method, principal.principalKey());
            return null;
        }
        McpStreamableServerSession.Factory factory = this.sessionFactory;
        if (factory == null || sessions.isClosing()) {
            LOG.info("mcp transport rejected: method={} status=404 reason=session_not_found principal={}",
                    method, principal.principalKey());
            return null;
        }
        boolean familyLive;
        try {
            familyLive = families.recoverable(family);
        } catch (RuntimeException failure) {
            LOG.debug("token family check failed during MCP session recovery: {}", failure.getMessage());
            familyLive = false;
        }
        if (!familyLive) {
            LOG.info("mcp transport rejected: method={} status=404 reason=token_family_not_live principal={}",
                    method, principal.principalKey());
            return null;
        }
        McpSessions.Claim.Own own;
        switch (sessions.claimRecovery(sessionId, principal.principalKey(), trackRequest)) {
            case McpSessions.Claim.Present(var acquired) -> {
                return accepted(acquired, principal.principalKey(), method);
            }
            case McpSessions.Claim.Closing _ -> {
                return null;
            }
            case McpSessions.Claim.Ended _ -> {
                LOG.info("mcp transport rejected: method={} status=404 reason=session_not_found principal={}",
                        method, principal.principalKey());
                return null;
            }
            case McpSessions.Claim.Join(var existingRecovery) -> {
                existingRecovery.join();
                return acquireSession(sessionId, principal.principalKey(), trackRequest, method);
            }
            case McpSessions.Claim.Own claimed -> own = claimed;
        }
        return recover(own, factory, sessionId, principal, family, trackRequest, method);
    }

    /**
     * Re-establishes the session whose recovery this request holds: it completes the recovery for the requests that wait on
     * it, or abandons it when it fails.
     */
    private @Nullable McpSessionEntry recover(McpSessions.Claim.Own own, McpStreamableServerSession.Factory factory,
            String sessionId, Caller principal, String family, boolean trackRequest, String method) {
        CompletableFuture<@Nullable McpSessionEntry> ownRecovery = own.recovery();
        boolean claimHeld = true;
        try {
            McpSchema.InitializeRequest syntheticInit = jsonMapper.convertValue(
                    Map.of("protocolVersion", ProtocolVersions.MCP_2025_03_26,
                            "capabilities", Map.of(),
                            "clientInfo", Map.of("name", "recovered-client", "version", "1.0")),
                    McpSchema.InitializeRequest.class);
            McpStreamableServerSession.McpStreamableServerSessionInit init = factory.startSession(syntheticInit);
            init.initResult().block();
            McpStreamableServerSession recoveredSession = init.session();
            McpSessionEntry result = sessions.completeRecovery(sessionId, ownRecovery, recoveredSession,
                    principal.principalKey(), family, trackRequest);
            claimHeld = false;
            ownRecovery.complete(result);
            if (result == null) {
                closeEvictedSession(recoveredSession);
            } else {
                LOG.info("mcp transport session recovered: method={} principal={}", method, principal.principalKey());
            }
            return result;
        } catch (IllegalArgumentException | McpError failure) {
            LOG.debug("failed to recover MCP session for {}: {}", principal.principalKey(), failure.getMessage());
            return null;
        } finally {
            if (claimHeld) {
                sessions.abandonRecovery(sessionId, ownRecovery);
            }
            if (!ownRecovery.isDone()) {
                ownRecovery.complete(null);
            }
        }
    }

    /** Returns a non-reversible short fingerprint of a session ID for diagnostic logs and exceptions. */
    static String redactSessionId(@Nullable String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return "<empty>";
        }
        return "sid#" + Digests.sha256Hex(sessionId).substring(0, 8);
    }

    /**
     * Answers a request that fails before it is bound to a session with a JSON-RPC 2.0 error body. The {@code id} is
     * always written and is {@code null}, as JSON-RPC requires when the id of the request is unknown. The thrown error
     * object itself must never be the body: it would be written with its stack trace and class names.
     */
    private static ServerResponse jsonRpcError(HttpStatus status, int code, String message) {
        Map<String, @Nullable Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", McpSchema.JSONRPC_VERSION);
        body.put("id", null);
        body.put("error", new JsonRpcErrorDetail(code, message));
        return ServerResponse.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    /** The {@code error} member of the body of {@link #jsonRpcError}. */
    record JsonRpcErrorDetail(int code, String message) {
    }

    /** Whether the {@code Accept} header does not list the type, whatever parameters it carries there, or excludes it by {@code q=0}. */
    private static boolean refuses(ServerRequest request, MediaType type) {
        return request.headers().accept().stream()
                .noneMatch(listed -> listed.equalsTypeAndSubtype(type) && listed.getQualityValue() > 0);
    }

    private ServerResponse handleGet(ServerRequest request) {
        if (sessions.isClosing()) {
            return jsonRpcError(HttpStatus.SERVICE_UNAVAILABLE, McpSchema.ErrorCodes.INTERNAL_ERROR, "Server is shutting down");
        }
        if (refuses(request, MediaType.TEXT_EVENT_STREAM)) {
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_REQUEST, "Invalid Accept header. Expected TEXT_EVENT_STREAM");
        }
        String sessionId = request.headers().firstHeader(HttpHeaders.MCP_SESSION_ID);
        if (sessionId == null || sessionId.isBlank()) {
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_REQUEST, "Session ID required in mcp-session-id header");
        }
        Caller principal = callers.of(request);
        McpSessionEntry entry = acquireOrRecoverSession(sessionId, principal, false, "GET");
        if (entry == null) {
            return jsonRpcError(HttpStatus.NOT_FOUND, McpSchema.ErrorCodes.INVALID_REQUEST, "Session not found");
        }
        McpStreamableServerSession session = entry.session;
        McpTransportContext transportContext = buildTransportContext(principal);
        return ServerResponse.sse(sseBuilder -> {
            SseSessionTransport transport = new SseSessionTransport(jsonMapper, sessionId, sseBuilder);
            McpStreamableServerSession.McpStreamableServerSessionStream stream;
            entry.streamLock.lock();
            try {
                if (sessions.isClosing()) {
                    // the streams were ended while this one was opening
                    transport.close();
                    return;
                }
                // the family of the stream is set with the stream, so every ping or notification checks the family of
                // the stream it is sent to
                entry.listening = new McpSessionEntry.ListeningOpening(++entry.openings, principal.family());
                stream = session.listeningStream(transport);
                if (!sessions.isRegistered(entry)) {
                    // The session was deleted or evicted while this stream opened, and closing the session may have come too
                    // early to end the stream. Asked after the stream is attached: a session that goes later ends it itself.
                    stream.close();
                    return;
                }
                sendMissedChanges(entry);
            } finally {
                entry.streamLock.unlock();
            }
            sseBuilder.onComplete(() -> {
                transport.markClosed();
                stream.close();
            });
            sseBuilder.onTimeout(() -> {
                transport.markClosed();
                stream.close();
            });
            sseBuilder.onError(err -> {
                LOG.debug("SSE listening stream error for session {}: {}", redactSessionId(sessionId), err.getMessage());
                transport.markClosed();
                stream.close();
            });
            String lastEventId = request.headers().firstHeader(HttpHeaders.LAST_EVENT_ID);
            if (lastEventId != null && !lastEventId.isBlank()) {
                session.replay(lastEventId)
                        .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                        .toIterable()
                        .forEach(msg -> transport.sendMessage(msg).block());
            }
        }, Duration.ZERO);
    }

    private ServerResponse handlePost(ServerRequest request) {
        if (sessions.isClosing()) {
            return jsonRpcError(HttpStatus.SERVICE_UNAVAILABLE, McpSchema.ErrorCodes.INTERNAL_ERROR, "Server is shutting down");
        }
        if (refuses(request, MediaType.TEXT_EVENT_STREAM) || refuses(request, MediaType.APPLICATION_JSON)) {
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_REQUEST, "Invalid Accept header. Expected both application/json and text/event-stream");
        }
        McpSchema.JSONRPCMessage message;
        try {
            String body = request.body(String.class);
            message = McpSchema.deserializeJsonRpcMessage(jsonMapper, body);
        } catch (ServletException | IOException | IllegalArgumentException invalid) {
            LOG.debug("failed to deserialize MCP JSON-RPC request: {}", invalid.getMessage());
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.PARSE_ERROR, "Invalid message format");
        }
        Caller principal = callers.of(request);
        if (message instanceof McpSchema.JSONRPCRequest req
                && McpSchema.METHOD_INITIALIZE.equals(req.method())) {
            return handleInitRequest(req, principal);
        }
        String sessionId = request.headers().firstHeader(HttpHeaders.MCP_SESSION_ID);
        if (sessionId == null || sessionId.isBlank()) {
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_REQUEST, "Session ID required in mcp-session-id header");
        }
        if (message instanceof McpSchema.JSONRPCRequest req) {
            // A session that is not there is answered with 404 before the stream begins. The call takes its hold on the session
            // when the stream begins, so a stream that never begins holds nothing.
            if (acquireOrRecoverSession(sessionId, principal, false, "POST") == null) {
                return jsonRpcError(HttpStatus.NOT_FOUND, McpSchema.ErrorCodes.INVALID_REQUEST, "Session not found");
            }
            McpTransportContext transportContext = buildTransportContext(principal);
            return ServerResponse.sse(sseBuilder -> {
                SseSessionTransport transport = new SseSessionTransport(jsonMapper, sessionId, sseBuilder);
                McpSessionEntry active = acquireOrRecoverSession(sessionId, principal, true, "POST");
                if (active == null) {
                    // the session went between the two: the request still gets its answer, on the stream that has begun
                    transport.sendError(req.id(), McpError.builder(McpSchema.ErrorCodes.INVALID_REQUEST)
                            .message("Session not found").build());
                    transport.close();
                    return;
                }
                sseBuilder.onComplete(transport::markClosed);
                sseBuilder.onTimeout(transport::markClosed);
                sseBuilder.onError(err -> {
                    LOG.debug("SSE response stream error for session {}: {}", redactSessionId(sessionId), err.getMessage());
                    transport.markClosed();
                });
                try {
                    active.session.responseStream(transport).handle(req)
                            .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                            .block();
                } catch (McpError error) {
                    transport.sendError(req.id(), error);
                } finally {
                    try {
                        transport.close();
                    } finally {
                        sessions.finishRequest(active);
                    }
                }
            }, Duration.ZERO);
        }
        McpSessionEntry entry = acquireOrRecoverSession(sessionId, principal, true, "POST");
        if (entry == null) {
            return jsonRpcError(HttpStatus.NOT_FOUND, McpSchema.ErrorCodes.INVALID_REQUEST, "Session not found");
        }
        McpStreamableServerSession session = entry.session;
        McpTransportContext transportContext = buildTransportContext(principal);
        try {
            if (message instanceof McpSchema.JSONRPCResponse response) {
                session.accept(response)
                        .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                        .block();
                return ServerResponse.accepted().build();
            }
            if (message instanceof McpSchema.JSONRPCNotification notification) {
                session.accept(notification)
                        .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                        .block();
                return ServerResponse.accepted().build();
            }
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_REQUEST, "Unknown message type");
        } finally {
            sessions.finishRequest(entry);
        }
    }

    private ServerResponse handleInitRequest(McpSchema.JSONRPCRequest req, Caller principal) {
        McpStreamableServerSession.Factory factory = this.sessionFactory;
        if (factory == null) {
            return jsonRpcError(HttpStatus.SERVICE_UNAVAILABLE, McpSchema.ErrorCodes.INTERNAL_ERROR, "Session factory not initialized");
        }
        try {
            McpSchema.InitializeRequest initRequest = jsonMapper.convertValue(req.params(),
                    McpSchema.InitializeRequest.class);
            String family = principal.family();
            McpStreamableServerSession.McpStreamableServerSessionInit init = factory.startSession(initRequest);
            McpSchema.InitializeResult result = init.initResult().block();
            McpStreamableServerSession session = init.session();
            String issuedSessionId = family == null
                    ? session.getId()
                    : sessionIds.issue(session.getId(), principal);
            if (!sessions.register(issuedSessionId, session, principal.principalKey(), family)) {
                session.closeGracefully().block();
                return jsonRpcError(HttpStatus.SERVICE_UNAVAILABLE, McpSchema.ErrorCodes.INTERNAL_ERROR, "Server is shutting down");
            }
            McpSchema.JSONRPCResponse response = new McpSchema.JSONRPCResponse(McpSchema.JSONRPC_VERSION, req.id(),
                    result, null);
            return ServerResponse.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.MCP_SESSION_ID, issuedSessionId)
                    .body(response);
        } catch (IllegalArgumentException | McpError failure) {
            LOG.debug("failed to initialize MCP session: {}", failure.getMessage());
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_PARAMS, "Failed to initialize session");
        }
    }

    private ServerResponse handleDelete(ServerRequest request) {
        if (sessions.isClosing()) {
            return jsonRpcError(HttpStatus.SERVICE_UNAVAILABLE, McpSchema.ErrorCodes.INTERNAL_ERROR, "Server is shutting down");
        }
        if (disallowDelete) {
            return ServerResponse.status(HttpStatus.METHOD_NOT_ALLOWED).build();
        }
        String sessionId = request.headers().firstHeader(HttpHeaders.MCP_SESSION_ID);
        if (sessionId == null || sessionId.isBlank()) {
            return jsonRpcError(HttpStatus.BAD_REQUEST, McpSchema.ErrorCodes.INVALID_REQUEST, "Session ID required in mcp-session-id header");
        }
        Caller principal = callers.of(request);
        McpSessions.Acquired removed = sessions.remove(sessionId, principal.principalKey());
        McpSessionEntry entry = removed.entry();
        if (entry == null) {
            McpSessions.Rejection rejection = Objects.requireNonNull(removed.rejection());
            LOG.info("mcp transport rejected: method=DELETE status=404 reason={} principal={}",
                    rejection.reason(), principal.principalKey());
            return jsonRpcError(HttpStatus.NOT_FOUND, McpSchema.ErrorCodes.INVALID_REQUEST, "Session not found");
        }
        McpTransportContext transportContext = buildTransportContext(principal);
        entry.session.delete()
                .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                .block();
        return ServerResponse.ok().build();
    }
}
