// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.StubHttpServer;
import io.github.jaeseongs95.commons.test.TestHttp;

/** A session kept by the test itself over plain HTTP. */
@Timeout(120)
@VeridgerKind("UNIT")
class CookieSessionTest {

    /** A sign-in that renews the session, or, when {@code fixed}, one that leaves the old session signed in. */
    private static StubHttpServer.Reply answer(StubHttpServer.Request request, boolean fixed) {
        String cookie = request.headers().getOrDefault("cookie", "");
        return switch (request.path()) {
            case "/login" -> new StubHttpServer.Reply(200, Documents.withCsrf("login", "t&k").getBytes(StandardCharsets.UTF_8),
                    Map.of("Set-Cookie", "SID=before; Path=/; HttpOnly"));
            case "/login/ott" -> "token=a%26b&_csrf=t%26k".equals(new String(request.body(), StandardCharsets.UTF_8)) && "SID=before".equals(cookie)
                    ? new StubHttpServer.Reply(302, new byte[0], Map.of("Set-Cookie", "SID=after; Path=/; HttpOnly; SameSite=Strict"))
                    : StubHttpServer.Reply.of(403, new byte[0]);
            case "/probe" -> StubHttpServer.Reply.of("SID=after".equals(cookie) || fixed && "SID=before".equals(cookie) ? 200 : 401, new byte[0]);
            case "/bare" -> new StubHttpServer.Reply(200, new byte[0], Map.of("Set-Cookie", "SID=bare"));
            default -> StubHttpServer.Reply.of(200, request.method().getBytes(StandardCharsets.UTF_8));
        };
    }

    private static CookieSession session(StubHttpServer server, TestHttp http) {
        return new CookieSession(http, URI.create(server.url()), "SID", LoginPaths.springDefaults("/probe"), Documents.FIELDS);
    }

    // TODO-CASE A sign-in over the login form gives a renewed session whose cookie and old id are checked.
    @Test
    void aSignInRenewsTheSession() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(request -> answer(request, false)); TestHttp http = new TestHttp(Duration.ofSeconds(30))) {
            CookieSession session = session(server, http);

            assertEquals("after", session.signIn("a&b"));
            CookieSession.Reply login = session.postForm("/login/ott", "token=a%26b&_csrf=t%26k", "Cookie", session.cookie("before"));

            session.assertSessionRenewed(login, "before", "HttpOnly", "SameSite=Strict");
            assertThrows(AssertionError.class, () -> session.assertSessionRenewed(login, "before", "Secure"));
            assertThrows(AssertionError.class, () -> session.assertSessionRenewed(login, "after"));
            assertThrows(AssertionError.class, () -> session.signIn("wrong"));
        }
    }

    // TODO-CASE A sign-in that leaves the old session signed in fails the renewal check.
    @Test
    void aSessionThatStaysSignedInFails() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(request -> answer(request, true)); TestHttp http = new TestHttp(Duration.ofSeconds(30))) {
            CookieSession session = session(server, http);
            CookieSession.Reply login = session.postForm("/login/ott", "token=a%26b&_csrf=t%26k", "Cookie", session.cookie("before"));

            assertThrows(AssertionError.class, () -> session.assertSessionRenewed(login, "before"));
        }
    }

    // TODO-CASE Each kind of request is sent as named, and a cookie without attributes still gives its id.
    @Test
    void requestsAndCookiesAreReadAsSent() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(request -> answer(request, false)); TestHttp http = new TestHttp(Duration.ofSeconds(30))) {
            CookieSession session = session(server, http);

            assertEquals("GET", session.get("/other", "X-Test", "1").body());
            assertEquals("POST", session.postForm("/other", "a=1").body());
            assertEquals("PUT", session.putForm("/other", "a=1").body());
            assertEquals("POST", session.postFormChunked("/other", "a=1").body());
            assertEquals("1", server.requests().getFirst().headers().get("x-test"));
            assertEquals("chunked", server.requests().getLast().headers().get("transfer-encoding"));
            assertEquals(Optional.of("bare"), session.get("/bare").sessionId());
            assertEquals(Optional.empty(), session.get("/other").sessionId());
            assertThrows(IllegalArgumentException.class, () -> session.get("/other", "X-Test"));
        }
    }
}
