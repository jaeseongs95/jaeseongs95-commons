// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Objects;
import java.util.function.Predicate;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;

/**
 * Lets a request through only if it knows a secret (HTTP Basic authentication with the secret as the password), for a program that listens on the loopback address, which is open to
 * every account of the machine. The comparison takes the same time whatever the first differing byte is ({@link MessageDigest#isEqual}); a refused request says nothing about the
 * secret and is not logged with it.
 *
 * <p>A page in a browser of the machine can send requests to the loopback address too, and the browser names the page in the header {@code Origin}. The clients of such a program are
 * no browsers, so a request with that header gets 403. A request that the caller exempts passes untouched, for an address that is meant for a browser.
 */
public final class LoopbackSecretFilter extends HttpFilter {

    @Serial
    private static final long serialVersionUID = 1L;

    private final byte[] expected;
    private final String challenge;
    private final transient Predicate<HttpServletRequest> exempt;

    /**
     * A filter for one secret.
     *
     * @param user the user name of the clients, without a colon
     * @param secret the password, not empty
     * @param realm the realm of the challenge, printable ASCII without a quotation mark or a backslash
     * @param exempt the requests that need no secret; {@code request -> false} when there is none
     * @throws IllegalArgumentException when {@code user}, {@code secret} or {@code realm} is not of that form
     */
    public LoopbackSecretFilter(String user, String secret, String realm, Predicate<HttpServletRequest> exempt) {
        if (user.indexOf(':') >= 0) {
            throw new IllegalArgumentException("The user name holds no colon");
        }
        if (secret.isEmpty()) {
            throw new IllegalArgumentException("The secret is not empty");
        }
        if (realm.chars().anyMatch(next -> next < ' ' || next > '~' || next == '"' || next == '\\')) {
            throw new IllegalArgumentException("The realm is printable ASCII without a quotation mark or a backslash");
        }
        this.exempt = Objects.requireNonNull(exempt, "exempt");
        this.challenge = "Basic realm=\"" + realm + "\"";
        this.expected = ("Basic " + Base64.getEncoder().encodeToString((user + ":" + secret).getBytes(StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Whether a value of the header {@code Authorization} is the user with the secret.
     *
     * @param authorization the value, or {@code null} when the request has none
     * @return whether it is
     */
    public boolean admits(@Nullable String authorization) {
        return authorization != null && MessageDigest.isEqual(expected, authorization.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws IOException, ServletException {
        if (exempt.test(request)) {
            chain.doFilter(request, response);
        } else if (request.getHeader("Origin") != null) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        } else if (admits(request.getHeader("Authorization"))) {
            chain.doFilter(request, response);
        } else {
            response.setHeader("WWW-Authenticate", challenge);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        }
    }
}
