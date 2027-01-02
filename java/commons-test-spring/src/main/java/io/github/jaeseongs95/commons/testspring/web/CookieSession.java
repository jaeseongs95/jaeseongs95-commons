// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

import io.github.jaeseongs95.commons.test.TestHttp;

/**
 * Plain HTTP to a running application with a session cookie that the test keeps itself, for the cases that are about HTTP: the attributes of the cookie, the Host header, forwarding headers,
 * the path of a request. Redirects are not followed.
 */
public final class CookieSession {

    private final TestHttp client;
    private final URI server;
    private final String cookieName;
    private final LoginPaths paths;
    private final DataPage.Fields fields;

    /**
     * Requests to one application.
     *
     * @param client sends the requests; its local address is what the server sees as the peer. The caller closes it
     * @param server scheme, host and port of the application, without a path
     * @param cookieName name of the session cookie
     * @param paths where the sign-ins are
     * @param fields the names of its pages
     */
    public CookieSession(TestHttp client, URI server, String cookieName, LoginPaths paths, DataPage.Fields fields) {
        this.client = Objects.requireNonNull(client, "client");
        this.server = Objects.requireNonNull(server, "server");
        this.cookieName = Objects.requireNonNull(cookieName, "cookieName");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.fields = Objects.requireNonNull(fields, "fields");
    }

    /**
     * What the server answered.
     *
     * @param status HTTP status
     * @param headers response headers
     * @param body the body
     * @param cookieName name of the session cookie
     * @param fields the names of the pages
     */
    public record Reply(int status, TestHttp.Headers headers, String body, String cookieName, DataPage.Fields fields) {

        /**
         * The first value of a header.
         *
         * @param name header name
         * @return the value, or empty
         */
        public Optional<String> header(String name) {
            return headers.firstValue(name);
        }

        /**
         * The {@code Set-Cookie} line of the session cookie.
         *
         * @return the line, or empty if the answer does not set the cookie
         */
        public Optional<String> sessionCookieLine() {
            return headers.allValues("Set-Cookie").stream().filter(line -> line.startsWith(cookieName + "=")).findFirst();
        }

        /**
         * The value of the session cookie that this answer sets.
         *
         * @return the id, or empty
         */
        public Optional<String> sessionId() {
            return sessionCookieLine().map(line -> {
                int end = line.indexOf(';');
                return line.substring(cookieName.length() + 1, end < 0 ? line.length() : end);
            });
        }

        /**
         * The CSRF token of the page that the body starts.
         *
         * @return the token
         */
        public String csrf() {
            return DataPage.ofDocument(body, fields).csrf();
        }
    }

    /**
     * A GET.
     *
     * @param target path and query as sent
     * @param headers alternating names and values
     * @return the answer
     */
    public Reply get(String target, String... headers) {
        return send(request("GET", target, headers));
    }

    /**
     * A form post.
     *
     * @param target path and query as sent
     * @param body the encoded fields
     * @param headers alternating names and values
     * @return the answer
     */
    public Reply postForm(String target, String body, String... headers) {
        return send(form("POST", target, headers).body(body));
    }

    /**
     * A form put.
     *
     * @param target path and query as sent
     * @param body the encoded fields
     * @param headers alternating names and values
     * @return the answer
     */
    public Reply putForm(String target, String body, String... headers) {
        return send(form("PUT", target, headers).body(body));
    }

    /**
     * A form post whose length is not declared: the body goes in chunks, as from a proxy that streams it.
     *
     * @param target path and query as sent
     * @param body the encoded fields
     * @param headers alternating names and values
     * @return the answer
     */
    public Reply postFormChunked(String target, String body, String... headers) {
        return send(form("POST", target, headers).chunkedBody(body));
    }

    /**
     * The value of a {@code Cookie} header for a session.
     *
     * @param sessionId the id
     * @return name and id
     */
    public String cookie(String sessionId) {
        return cookieName + "=" + sessionId;
    }

    /**
     * Asserts that a sign-in sent with the session {@code before} gave a new session id (against fixation): it redirects, its cookie has the asked attributes, the new id is a signed-in
     * session and the old one is no longer one.
     *
     * @param login the answer to the sign-in
     * @param before the session id the sign-in was sent with
     * @param cookieAttributes what the cookie line must hold, such as {@code HttpOnly}
     */
    public void assertSessionRenewed(Reply login, String before, String... cookieAttributes) {
        String line = login.sessionCookieLine().orElseThrow(() -> new AssertionError("the sign-in set no session cookie"));
        String after = login.sessionId().orElseThrow();
        assertEquals(302, login.status(), "the answer to the sign-in");
        assertNotEquals(before, after, "the session id after the sign-in");
        for (String attribute : cookieAttributes) {
            assertTrue(line.contains(attribute), () -> "the cookie has no " + attribute + ": " + line);
        }
        assertEquals(200, get(paths.signedInProbe(), "Cookie", cookie(after), "Accept", "application/json").status(), "the new session is signed in");
        assertEquals(401, get(paths.signedInProbe(), "Cookie", cookie(before), "Accept", "application/json").status(),
                "the session id from before the sign-in is no longer a session");
    }

    /**
     * Signs in with a one-time token over the form of the login page, the way a browser does.
     *
     * @param code the token
     * @return the session id after the sign-in
     * @throws AssertionError if the sign-in does not redirect
     */
    public String signIn(String code) {
        Reply page = get(paths.page());
        String before = page.sessionId().orElseThrow(() -> new AssertionError("the login page set no session cookie"));
        Reply login = postForm(paths.oneTimeToken(), "token=" + encoded(code) + "&_csrf=" + encoded(page.csrf()), "Cookie", cookie(before));
        if (login.status() != 302) {
            throw new AssertionError("the sign-in answered " + login.status());
        }
        return login.sessionId().orElseThrow(() -> new AssertionError("the sign-in set no session cookie"));
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private TestHttp.Request form(String method, String target, String... headers) {
        return request(method, target, headers).header("Content-Type", "application/x-www-form-urlencoded");
    }

    private TestHttp.Request request(String method, String target, String... headers) {
        if (headers.length % 2 != 0) {
            throw new IllegalArgumentException("a header name has no value");
        }
        TestHttp.Request request = TestHttp.Request.of(method, URI.create(server + target));
        for (int i = 0; i < headers.length; i += 2) {
            request = request.header(headers[i], headers[i + 1]);
        }
        return request;
    }

    private Reply send(TestHttp.Request request) {
        try {
            TestHttp.Reply response = client.send(request);
            return new Reply(response.status(), response.headers(), response.text(), cookieName, fields);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the application", interrupted);
        }
    }
}
