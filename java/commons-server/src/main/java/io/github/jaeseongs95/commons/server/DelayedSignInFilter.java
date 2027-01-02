// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Puts a sign-in that a filter of a framework handles under a {@link DelayBudget}: the attempt is counted and waits before the rest of the chain looks at the credential, and it is never
 * refused for the budget. A response with a status below 400 is a success and gives the count back; a failure, or an exception of the chain, keeps it counted.
 *
 * <p>The filter belongs in the security filter chain, before the filter of the sign-in. Where it is also a bean of a servlet application, its registration with the container must be switched
 * off, or one attempt is counted twice.
 *
 * <p>Needs {@code org.springframework.security:spring-security-web}, which this module does not bring.
 */
@Slf4j
public final class DelayedSignInFilter extends OncePerRequestFilter {
    /** The wait of an attempt, given by the application. */
    @FunctionalInterface
    public interface Pause {
        /**
         * Waits. It is called for every counted attempt, also with a zero delay.
         *
         * @param delay how long; zero while the budget lasts
         * @throws InterruptedException when the waiting thread is interrupted
         */
        void await(Duration delay) throws InterruptedException;
    }

    /** Answers an attempt whose wait was interrupted; the chain is not continued. */
    @FunctionalInterface
    public interface Interrupted {
        /**
         * Writes the refusal. The interrupt status of the thread is set again.
         *
         * @param request the request of the attempt
         * @param response the response
         * @param interrupted what ended the wait
         * @throws IOException when the response cannot be written
         * @throws ServletException when the refusal fails
         */
        void refuse(HttpServletRequest request, HttpServletResponse response, InterruptedException interrupted) throws IOException, ServletException;
    }

    private final RequestMatcher signIn;
    private final DelayBudget budget;
    private final Pause pause;
    private final Interrupted refused;

    /**
     * Creates the filter.
     *
     * @param signIn matches the requests that are sign-in attempts
     * @param budget the budget of the attempts, which other ways of signing in may share
     * @param pause waits the delay of an attempt
     * @param refused answers an attempt whose wait was interrupted
     * @throws NullPointerException when an argument is null
     */
    public DelayedSignInFilter(RequestMatcher signIn, DelayBudget budget, Pause pause, Interrupted refused) {
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.pause = Objects.requireNonNull(pause, "pause");
        this.refused = Objects.requireNonNull(refused, "refused");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !signIn.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        DelayBudget.Admission admission = budget.admit();
        try {
            pause.await(admission.delay());
        } catch (InterruptedException interrupted) {
            LOG.debug("The wait of a sign-in attempt was interrupted", interrupted);
            Thread.currentThread().interrupt();
            refused.refuse(request, response, interrupted);
            return;
        }
        chain.doFilter(request, response);
        if (response.getStatus() < HttpServletResponse.SC_BAD_REQUEST) {
            admission.succeeded();
        }
    }
}
