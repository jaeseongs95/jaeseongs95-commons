// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class DelayedSignInFilterTest {
    private static final Duration DELAY = Duration.ofSeconds(2);
    private static final RequestMatcher SIGN_IN = request -> "/login".equals(request.getRequestURI());

    private final List<Duration> waited = new ArrayList<>();
    private final AtomicReference<InterruptedException> refused = new AtomicReference<>();
    /** One check without a delay within a window that never ends in a test. */
    private final DelayBudget budget = new DelayBudget(() -> 0L, 1, Duration.ofMinutes(1), DELAY);
    private final DelayedSignInFilter filter = new DelayedSignInFilter(SIGN_IN, budget, waited::add, (_, _, interrupted) -> refused.set(interrupted));

    // TODO-CASE A sign-in attempt waits before the credential is looked at, and every failed one uses the budget.
    @Test
    void aFailedAttemptStaysCounted() throws Exception {
        List<Integer> waitsBeforeTheChain = new ArrayList<>();
        FilterChain refusing = (_, response) -> {
            waitsBeforeTheChain.add(waited.size());
            ((HttpServletResponse) response).setStatus(400);
        };

        attempt(refusing);
        attempt(refusing);

        assertThat(waited).containsExactly(Duration.ZERO, DELAY);
        assertThat(waitsBeforeTheChain).containsExactly(1, 2);
    }

    // TODO-CASE A sign-in answered below 400 gives its count back.
    @Test
    void aSuccessGivesTheCountBack() throws Exception {
        attempt((_, response) -> ((HttpServletResponse) response).setStatus(399));
        attempt((_, response) -> ((HttpServletResponse) response).setStatus(302));
        attempt((_, _) -> {
        });

        assertThat(waited).containsExactly(Duration.ZERO, Duration.ZERO, Duration.ZERO);
    }

    // TODO-CASE A sign-in whose chain fails stays counted.
    @Test
    void aFailingChainStaysCounted() throws Exception {
        assertThatThrownBy(() -> attempt((_, _) -> {
            throw new IOException("lost");
        })).isInstanceOf(IOException.class);

        attempt((_, _) -> {
        });

        assertThat(waited).containsExactly(Duration.ZERO, DELAY);
    }

    // TODO-CASE An interrupted wait refuses the attempt, keeps the interrupt status and does not reach the credential check.
    @Test
    void anInterruptedWaitRefuses() throws Exception {
        InterruptedException stop = new InterruptedException("stopping");
        DelayedSignInFilter stopping = new DelayedSignInFilter(SIGN_IN, budget, _ -> {
            throw stop;
        }, (_, _, interrupted) -> refused.set(interrupted));
        List<String> reached = new ArrayList<>();

        stopping.doFilter(new MockHttpServletRequest("POST", "/login"), new MockHttpServletResponse(), (_, _) -> reached.add("chain"));

        // Read and cleared here, so the thread of the test goes on without it.
        assertThat(Thread.interrupted()).isTrue();
        assertThat(refused.get()).isSameAs(stop);
        assertThat(reached).isEmpty();
        assertThat(budget.admit().delay()).as("the attempt stays counted").isEqualTo(DELAY);
    }

    // TODO-CASE A request that is no sign-in is neither counted nor delayed.
    @Test
    void anotherRequestIsNotCounted() throws Exception {
        List<String> reached = new ArrayList<>();

        filter.doFilter(new MockHttpServletRequest("GET", "/page"), new MockHttpServletResponse(), (_, _) -> reached.add("chain"));

        assertThat(reached).containsExactly("chain");
        assertThat(waited).isEmpty();
        assertThat(budget.admit().delay()).isEqualTo(Duration.ZERO);
    }

    private void attempt(FilterChain chain) throws Exception {
        filter.doFilter(new MockHttpServletRequest("POST", "/login"), new MockHttpServletResponse(), chain);
    }
}
