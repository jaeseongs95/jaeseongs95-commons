// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.reauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Awaiting;

@VeridgerKind("SEC")
class StepUpProofsTest {
    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final Duration TTL = Duration.ofMinutes(5);
    private static final String PREFIX = "org.example.app.Reauth";
    private static final Duration LIMIT = Duration.ofSeconds(30);

    private static StepUpProofs at(Instant time) {
        return new StepUpProofs(PREFIX, TTL, Clock.fixed(time, ZoneOffset.UTC));
    }

    private final StepUpProofs proofs = at(NOW);

    private static MockHttpServletRequest requestOf(MockHttpSession session) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        return request;
    }

    // TODO-CASE The state is kept in session and request attributes whose names start with the given prefix.
    @Test
    void theAttributeNamesStartWithThePrefix() {
        MockHttpSession session = new MockHttpSession();
        MockHttpServletRequest request = requestOf(session);

        proofs.mark(session, "token");
        assertThat(Collections.list(session.getAttributeNames())).containsExactly(PREFIX + ".proof");
        assertThat(proofs.spend(request, "token")).isTrue();
        assertThat(request.getAttribute(PREFIX + ".spent")).isEqualTo(true);
        proofs.pend(session, "later");
        assertThat(Collections.list(session.getAttributeNames())).containsExactly(PREFIX + ".pending");
    }

    // TODO-CASE A proof is fresh from its time until before its time plus the lifetime, for its own method only.
    @Test
    void aProofIsFreshForItsMethodWithinItsLifetime() {
        MockHttpSession session = new MockHttpSession();
        assertThat(proofs.fresh(null, "token")).isEmpty();
        assertThat(proofs.fresh(session, "token")).isEmpty();
        session.setAttribute(PREFIX + ".proof", NOW);
        assertThat(proofs.fresh(session, "token")).isEmpty();

        proofs.mark(session, "token");
        assertThat(proofs.fresh(session, "passkey")).isEmpty();
        assertThat(proofs.fresh(session, "token")).contains(NOW);
        assertThat(at(NOW.minusSeconds(1)).fresh(session, "token")).as("a proof of the future").isEmpty();
        assertThat(at(NOW.plus(TTL).minusSeconds(1)).fresh(session, "token")).contains(NOW);
        assertThat(at(NOW.plus(TTL)).fresh(session, "token")).isEmpty();
        assertThat(at(NOW.plus(TTL)).spend(requestOf(session), "token")).isFalse();
    }

    // TODO-CASE One proof is spent once: of two requests of one session only the first spends it and only that one says so.
    @Test
    void oneProofIsSpentOnce() {
        MockHttpSession session = new MockHttpSession();
        MockHttpServletRequest first = requestOf(session);
        MockHttpServletRequest second = requestOf(session);
        proofs.mark(session, "oidc");

        assertThat(proofs.spend(first, "token")).as("another method").isFalse();
        assertThat(proofs.spend(first, "oidc")).isTrue();
        assertThat(proofs.spend(first, "oidc")).isFalse();
        assertThat(proofs.spend(second, "oidc")).isFalse();
        assertThat(proofs.spend(new MockHttpServletRequest(), "oidc")).as("no session").isFalse();
        assertThat(session.getAttribute(PREFIX + ".proof")).isNull();
        assertThat(proofs.spentIn(first)).isTrue();
        assertThat(proofs.spentIn(second)).isFalse();
    }

    // TODO-CASE Every state is stored in the session while its mutex is held.
    @Test
    void stateIsStoredUnderTheMutexOfTheSession() {
        List<String> unguarded = new ArrayList<>();
        MockHttpSession session = new MockHttpSession() {
            @Override
            public void setAttribute(String name, @Nullable Object value) {
                if (!Thread.holdsLock(this)) {
                    unguarded.add(name);
                }
                super.setAttribute(name, value);
            }
        };

        proofs.pend(session, "pending");
        proofs.mark(session, "oidc");

        assertThat(unguarded).isEmpty();
        assertThat(proofs.take(session, Integer.class)).as("a value of another type stays").isEmpty();
        assertThat(proofs.take(session, String.class)).contains("pending");
        assertThat(proofs.take(session, String.class)).isEmpty();
    }

    // TODO-CASE A pending value is taken under the session lock: a second caller waits for the first and finds nothing.
    @Test
    void aPendingValueIsTakenOnceConcurrently() throws Exception {
        AtomicBoolean stopped = new AtomicBoolean();
        CountDownLatch read = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        MockHttpSession session = new MockHttpSession() {
            @Override
            public @Nullable Object getAttribute(String name) {
                Object value = super.getAttribute(name);
                if ((PREFIX + ".pending").equals(name) && stopped.compareAndSet(false, true)) {
                    read.countDown();
                    try {
                        if (!release.await(LIMIT.toSeconds(), TimeUnit.SECONDS)) {
                            throw new IllegalStateException("the first caller was not released");
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                }
                return value;
            }
        };
        proofs.pend(session, "pending");
        Callable<Boolean> takes = () -> proofs.take(session, String.class).isPresent();
        FutureTask<Boolean> first = new FutureTask<>(takes);
        FutureTask<Boolean> second = new FutureTask<>(takes);
        Thread.ofPlatform().daemon().start(first);
        try {
            assertThat(read.await(LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
            Thread waiting = Thread.ofPlatform().daemon().start(second);
            Awaiting.until(() -> waiting.getState() == Thread.State.BLOCKED, LIMIT, "the second caller waits for the first");
        } finally {
            release.countDown();
        }

        assertThat(first.get(LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
        assertThat(second.get(LIMIT.toSeconds(), TimeUnit.SECONDS)).isFalse();
    }
}
