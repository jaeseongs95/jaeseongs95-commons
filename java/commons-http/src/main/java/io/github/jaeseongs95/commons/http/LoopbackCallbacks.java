// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * The sign-ins that wait for the redirect of an authorization server to a loopback address (RFC 8252, 7.3). The caller serves the address and hands every request to {@link #receive};
 * this class says which sign-in it decides and what kind of answer the browser gets. It serves nothing, opens no socket and holds no text for a person: each sign-in brings a context
 * of the caller's, from which the caller words the answer.
 *
 * @param <C> what a sign-in brings for the wording of its answers
 */
public final class LoopbackCallbacks<C> {
    /** What a request to the redirect address was, and the status of HTTP to answer it with. */
    public enum Kind {
        /** A method other than {@code GET}; ignored. */
        WRONG_METHOD(405),
        /** A query that cannot be read, or with no {@code state} of a sign-in that waits; ignored. */
        UNKNOWN(400),
        /** The sign-in that the request belongs to succeeded. */
        DONE(200),
        /** The sign-in that the request belongs to failed. */
        FAILED(400);

        private final int status;

        Kind(int status) {
            this.status = status;
        }

        /**
         * The status to answer with.
         *
         * @return the status code of HTTP
         */
        public int status() {
            return status;
        }
    }

    /**
     * What to answer.
     *
     * @param <C> the type of the context
     * @param kind what the request was
     * @param context the context of the sign-in the request decided; for an ignored request, that of a sign-in that waits
     */
    public record Reply<C>(Kind kind, C context) {
    }

    /**
     * What the redirect carried.
     *
     * @param code the authorization code, or null
     * @param state the state, or null
     * @param error the error, or null
     */
    public record Callback(@Nullable String code, @Nullable String state, @Nullable String error) {
        /**
         * Whether the redirect brings a code that can be exchanged for a token, and no error.
         *
         * @return {@code true} for a success
         */
        public boolean succeeded() {
            return error == null && code != null && !code.isBlank();
        }
    }

    /**
     * One sign-in from the moment it waits until it is closed.
     *
     * @param <C> the type of the context
     */
    public static final class SignIn<C> implements AutoCloseable {
        private final List<SignIn<C>> waiting;
        private final String state;
        private final C context;
        private final CompletableFuture<Callback> redirected = new CompletableFuture<>();

        private SignIn(List<SignIn<C>> waiting, String state, C context) {
            this.waiting = waiting;
            this.state = state;
            this.context = context;
        }

        /**
         * The redirect that decided this sign-in.
         *
         * @param time how long to wait at most
         * @return what the redirect carried
         * @throws InterruptedException when the waiting thread is interrupted
         * @throws ExecutionException never in practice: a sign-in is only completed with a redirect
         * @throws TimeoutException when no redirect came in time
         */
        public Callback await(Duration time) throws InterruptedException, ExecutionException, TimeoutException {
            return redirected.get(time.toNanos(), TimeUnit.NANOSECONDS);
        }

        @Override
        public void close() {
            waiting.remove(this);
        }
    }

    private final List<SignIn<C>> waiting = new CopyOnWriteArrayList<>();

    /** Creates a holder with no sign-in that waits. */
    public LoopbackCallbacks() {
    }

    /**
     * Waits from now on for the redirect with this {@code state}.
     *
     * @param state the {@code state} of the authorization request, which nobody can guess
     * @param context what the answers of this sign-in are worded from
     * @return the sign-in, which the caller closes
     * @throws NullPointerException when an argument is null
     */
    public SignIn<C> open(String state, C context) {
        SignIn<C> opened = new SignIn<>(waiting, Objects.requireNonNull(state, "state"), Objects.requireNonNull(context, "context"));
        waiting.add(opened);
        return opened;
    }

    /**
     * Whether a sign-in waits; at any other time the address has nobody to answer.
     *
     * @return {@code true} while a sign-in is open
     */
    public boolean expected() {
        return !waiting.isEmpty();
    }

    /**
     * Takes one request to the redirect address. Only the redirect of the authorization server counts: a {@code GET} that carries the {@code state} of a sign-in. Any other request
     * (another method, no {@code state} or another one) is answered and ignored, so that a page, a program of this machine or a guess cannot end the sign-in that the user is in. The first
     * request with the right {@code state} decides the sign-in (an {@code error}, or no {@code code} or a blank one, is a failure; a {@code code} is the success); later requests are
     * answered with that result and change nothing.
     *
     * @param method the method of the request
     * @param query the raw query of the address as it came, or null
     * @return what to answer, or nothing when no sign-in waits
     * @throws NullPointerException when {@code method} is null
     */
    public Optional<Reply<C>> receive(String method, @Nullable String query) {
        Objects.requireNonNull(method, "method");
        return waiting.stream().findFirst().<Reply<C>>map(any -> {
            if (!"GET".equals(method)) {
                return new Reply<>(Kind.WRONG_METHOD, any.context);
            }
            Callback callback;
            try {
                Map<String, String> values = parameters(query);
                callback = new Callback(values.get("code"), values.get("state"), values.get("error"));
            } catch (IllegalArgumentException malformed) {
                return new Reply<>(Kind.UNKNOWN, any.context);
            }
            return waiting.stream().filter(signIn -> isSame(signIn.state, callback.state())).findFirst()
                    .map(signIn -> decide(signIn, callback)).orElseGet(() -> new Reply<>(Kind.UNKNOWN, any.context));
        });
    }

    /**
     * The decoded {@code name=value} pairs of a raw query or form body, in their order; a later pair of the same name wins, and a pair without a name or without {@code =} is left out.
     *
     * @param rawQuery the query as it came, or null
     * @return the parameters, which cannot be changed; none for no query
     * @throws IllegalArgumentException when a percent escape is not complete or not hexadecimal
     */
    public static Map<String, String> parameters(@Nullable String rawQuery) {
        Map<String, String> values = new LinkedHashMap<>();
        if (rawQuery != null) {
            for (String pair : rawQuery.split("&")) {
                int split = pair.indexOf('=');
                if (split > 0) {
                    values.put(decode(pair.substring(0, split)), decode(pair.substring(split + 1)));
                }
            }
        }
        return Collections.unmodifiableMap(values);
    }

    private static <C> Reply<C> decide(SignIn<C> signIn, Callback callback) {
        signIn.redirected.complete(callback);
        return new Reply<>(signIn.redirected.getNow(callback).succeeded() ? Kind.DONE : Kind.FAILED, signIn.context);
    }

    /** Compares in a time that does not tell how much of the state was right. */
    private static boolean isSame(String expected, @Nullable String given) {
        return given != null && MessageDigest.isEqual(Digests.textBytes(expected), Digests.textBytes(given));
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
