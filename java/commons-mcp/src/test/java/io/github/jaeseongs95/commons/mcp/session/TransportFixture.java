// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.session;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds {@link StreamableHttpTransport} with stand-ins for what the application gives it: the caller of a request is the one that the test set on the thread
 * ({@link #actAs}), every family is live until a test says otherwise ({@link #liveFamilies}), and the session IDs of callers with a family are tagged with a key
 * of the secret. Registered as an extension of the test, it closes every transport of the test after it.
 */
final class TransportFixture implements AfterEachCallback {

    static final String SECRET = "test-session-recovery-secret-0123456789";

    /** What a test decides about families. */
    private static final class Families implements FamilyLiveness {

        private volatile Function<Set<String>, Set<String>> live = asked -> asked;
        private volatile Function<Set<String>, Set<String>> unended = asked -> asked;
        private volatile Predicate<String> recoverable = _ -> true;

        @Override
        public Set<String> liveOf(Set<String> asked) {
            return live.apply(asked);
        }

        @Override
        public boolean recoverable(String family) {
            return recoverable.test(family);
        }

        @Override
        public Set<String> unendedOf(Set<String> asked) {
            return unended.apply(asked);
        }
    }

    /** Tags a session ID with a MAC of the ID, the principal and the family. */
    private record TaggedIds(SecretKeySpec key) implements SessionIds {

        /** With the key of {@code secret}, or a key of its own when there is none. */
        static TaggedIds of(@Nullable String secret) {
            byte[] bytes;
            if (secret == null || secret.isBlank()) {
                bytes = new byte[32];
                new SecureRandom().nextBytes(bytes);
            } else {
                bytes = secret.getBytes(StandardCharsets.UTF_8);
            }
            return new TaggedIds(new SecretKeySpec(bytes, "HmacSHA256"));
        }

        @Override
        public String issue(String sessionId, Caller caller) {
            return sessionId + "." + tag(sessionId, caller);
        }

        @Override
        public boolean belongsTo(String id, Caller caller) {
            int dot = id.lastIndexOf('.');
            return dot > 0 && id.substring(dot + 1).equals(tag(id.substring(0, dot), caller));
        }

        private String tag(String sessionId, Caller caller) {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(key);
                mac.update((sessionId + '\0' + caller.principalKey() + '\0' + caller.family()).getBytes(StandardCharsets.UTF_8));
                return Base64.getUrlEncoder().withoutPadding().encodeToString(java.util.Arrays.copyOf(mac.doFinal(), 16));
            } catch (java.security.GeneralSecurityException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private final JsonMapper mapper;
    private final ThreadLocal<@Nullable Caller> caller = new ThreadLocal<>();
    private final Map<StreamableHttpTransport, Families> families = new ConcurrentHashMap<>();
    private final Map<StreamableHttpTransport, McpSessions> stores = new ConcurrentHashMap<>();

    TransportFixture(JsonMapper mapper) {
        this.mapper = mapper;
    }

    StreamableHttpTransport create(boolean disallowDelete, @Nullable Duration keepAlive, Duration sessionIdleTimeout, Clock clock) {
        return create(disallowDelete, keepAlive, sessionIdleTimeout, SECRET, clock);
    }

    /** A transport whose session IDs are tagged with the key of {@code secret} ({@code null} or blank: a key of its own); no keep-alive turns the pings off. */
    StreamableHttpTransport create(boolean disallowDelete, @Nullable Duration keepAlive, Duration sessionIdleTimeout, @Nullable String secret, Clock clock) {
        Families check = new Families();
        McpSessions sessions = new McpSessions(sessionIdleTimeout, clock);
        StreamableHttpTransport transport = new StreamableHttpTransport(mapper, new StreamableHttpTransport.Settings("/mcp", disallowDelete, keepAlive),
                sessions, _ -> {
                    Caller current = caller.get();
                    return current == null ? new Caller("static:agent", null, null) : current;
                }, check, TaggedIds.of(secret));
        families.put(transport, check);
        stores.put(transport, sessions);
        transport.start();
        return transport;
    }

    void actAs(Caller current) {
        caller.set(current);
    }

    void clearCaller() {
        caller.remove();
    }

    McpSessions sessions(StreamableHttpTransport transport) {
        return stores.get(transport);
    }

    /** From now on {@code check} says whether a family is live, may be recovered and has not ended. */
    void liveFamilies(StreamableHttpTransport transport, Predicate<String> check) {
        Function<Set<String>, Set<String>> filter = asked -> asked.stream().filter(check).collect(Collectors.toSet());
        families(transport, filter, filter);
        families.get(transport).recoverable = check;
    }

    /** From now on {@code check} answers which of the families of the streams are live. */
    void familyCheck(StreamableHttpTransport transport, Function<Set<String>, Set<String>> check) {
        families.get(transport).live = check;
    }

    /** From now on {@code live} answers which families of streams are live and {@code unended} which have not ended. */
    void families(StreamableHttpTransport transport, Function<Set<String>, Set<String>> live, Function<Set<String>, Set<String>> unended) {
        Families check = families.get(transport);
        check.live = live;
        check.unended = unended;
    }

    @Override
    public void afterEach(ExtensionContext context) {
        families.keySet().forEach(transport -> transport.closeGracefully().block());
    }
}
