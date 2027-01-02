// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.reauth;

import java.io.Serial;
import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.web.util.WebUtils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * The step-up re-authentication state of an HTTP session. A completed re-authentication leaves one proof in the session ({@link #mark}), a sensitive action spends it ({@link #spend}), so one
 * re-authentication authorizes one action. A proof names the sign-in method it was made with and is fresh from that time until before that time plus the lifetime. Every change of the session is
 * made while its mutex ({@link WebUtils#getSessionMutex}) is held.
 *
 * <p>The session attributes are named {@code <prefix>.proof} and {@code <prefix>.pending}; {@code <prefix>.spent} is an attribute of the request.
 */
public final class StepUpProofs {
    private record Proof(String method, Instant verifiedAt) implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    private final String proofAttribute;
    private final String pendingAttribute;
    private final String spentAttribute;
    private final Duration ttl;
    private final Clock clock;

    /**
     * Creates the proofs.
     *
     * @param attributePrefix the start of the names of the attributes; not blank
     * @param ttl how long a proof is fresh; positive
     * @param clock stamps and judges the proofs
     * @throws IllegalArgumentException when the prefix is blank or {@code ttl} is not positive
     * @throws NullPointerException when an argument is null
     */
    public StepUpProofs(String attributePrefix, Duration ttl, Clock clock) {
        if (attributePrefix.isBlank()) {
            throw new IllegalArgumentException("attributePrefix must not be blank.");
        }
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive: " + ttl);
        }
        this.proofAttribute = attributePrefix + ".proof";
        this.pendingAttribute = attributePrefix + ".pending";
        this.spentAttribute = attributePrefix + ".spent";
        this.ttl = ttl;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Stores a completed re-authentication, now, in place of an earlier one.
     *
     * @param session the session
     * @param method the sign-in method it used
     * @throws NullPointerException when an argument is null
     */
    public void mark(HttpSession session, String method) {
        Proof proof = new Proof(Objects.requireNonNull(method, "method"), clock.instant());
        synchronized (WebUtils.getSessionMutex(session)) {
            session.setAttribute(proofAttribute, proof);
        }
    }

    /**
     * When the fresh proof of the session was made with {@code method}. It is not spent.
     *
     * @param session the session, or null when there is none
     * @param method the sign-in method the user has now
     * @return the time of the proof, or empty without a fresh proof of that method
     */
    public Optional<Instant> fresh(@Nullable HttpSession session, String method) {
        Objects.requireNonNull(method, "method");
        if (session == null || !(session.getAttribute(proofAttribute) instanceof Proof proof)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return method.equals(proof.method()) && !proof.verifiedAt().isAfter(now) && now.isBefore(proof.verifiedAt().plus(ttl))
                ? Optional.of(proof.verifiedAt()) : Optional.empty();
    }

    /**
     * Spends the fresh proof of the request's session: of two requests of one session only one gets it.
     *
     * @param request the request of the sensitive action
     * @param method the sign-in method the user has now
     * @return {@code true} if a fresh proof of that method was removed
     */
    public boolean spend(HttpServletRequest request, String method) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return false;
        }
        synchronized (WebUtils.getSessionMutex(session)) {
            if (fresh(session, method).isEmpty()) {
                return false;
            }
            session.removeAttribute(proofAttribute);
        }
        request.setAttribute(spentAttribute, true);
        return true;
    }

    /**
     * Whether this request spent the proof of its session, also when the action it was spent for was refused later.
     *
     * @param request the request
     * @return {@code true} after a successful {@link #spend} of it
     */
    public boolean spentIn(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(spentAttribute));
    }

    /**
     * Keeps what a re-authentication that was asked for and not started yet needs, in place of an earlier one.
     *
     * @param session the session
     * @param pending what to keep; one value, so no request reads a part of one re-authentication with a part of another
     * @throws NullPointerException when an argument is null
     */
    public void pend(HttpSession session, Serializable pending) {
        Objects.requireNonNull(pending, "pending");
        synchronized (WebUtils.getSessionMutex(session)) {
            session.setAttribute(pendingAttribute, pending);
        }
    }

    /**
     * Takes the kept value out of the session, so exactly one caller gets it. A value of another type stays.
     *
     * @param <T> the type of the value
     * @param session the session
     * @param type the type of the value
     * @return the value, or empty when none of that type is kept
     */
    public <T> Optional<T> take(HttpSession session, Class<T> type) {
        synchronized (WebUtils.getSessionMutex(session)) {
            Object kept = session.getAttribute(pendingAttribute);
            if (!type.isInstance(kept)) {
                return Optional.empty();
            }
            session.removeAttribute(pendingAttribute);
            return Optional.of(type.cast(kept));
        }
    }
}
