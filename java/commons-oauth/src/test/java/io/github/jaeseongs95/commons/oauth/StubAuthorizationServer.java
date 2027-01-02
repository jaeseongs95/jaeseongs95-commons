// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.http.LoopbackCallbacks;
import io.github.jaeseongs95.commons.test.StubHttpServer;
import io.github.jaeseongs95.commons.test.StubHttpServer.Reply;
import io.github.jaeseongs95.commons.test.StubHttpServer.Request;

/** A resource and its authorization server on one loopback port; a route of a test replaces the usual answer of a path. */
final class StubAuthorizationServer implements AutoCloseable {

    static final String RESOURCE_METADATA = "/.well-known/oauth-protected-resource";
    static final String SERVER_METADATA = "/.well-known/oauth-authorization-server";

    final Map<String, Function<Request, Reply>> routes = new ConcurrentHashMap<>();
    private final AtomicInteger registrations = new AtomicInteger();
    private final AtomicInteger tokens = new AtomicInteger();
    private final StubHttpServer server;

    StubAuthorizationServer() throws IOException {
        server = StubHttpServer.start(this::answer);
    }

    private Reply answer(Request request) {
        Function<Request, Reply> route = routes.get(request.path());
        if (route != null) {
            return route.apply(request);
        }
        if (request.path().startsWith(RESOURCE_METADATA)) {
            return Reply.json(200, resourceDocument(origin() + request.path().substring(RESOURCE_METADATA.length())));
        }
        return switch (request.path()) {
            case SERVER_METADATA -> Reply.json(200, serverDocument("\"offline_access\""));
            case "/register" -> Reply.json(201, "{\"client_id\":\"client-" + registrations.incrementAndGet() + "\"}");
            case "/token" -> {
                int number = tokens.incrementAndGet();
                yield Reply.json(200, token("access-" + number, "refresh-" + number, 3600));
            }
            default -> Reply.json(404, "{}");
        };
    }

    String origin() {
        return server.url();
    }

    URI endpoint(String path) {
        return URI.create(origin() + path);
    }

    String resourceDocument(String resource) {
        return "{\"resource\":\"" + resource + "\",\"authorization_servers\":[\"" + origin() + "\"]}";
    }

    /** The metadata of the server; {@code scopes} is the text inside the list, or null for no list. */
    String serverDocument(@Nullable String scopes) {
        return serverDocument(origin(), origin() + "/authorize", origin() + "/token", origin() + "/register", scopes);
    }

    static String serverDocument(String issuer, String authorize, String token, String register, @Nullable String scopes) {
        return "{\"issuer\":\"" + issuer + "\",\"authorization_endpoint\":\"" + authorize + "\",\"token_endpoint\":\"" + token
                + "\",\"registration_endpoint\":\"" + register + "\"" + (scopes == null ? "" : ",\"scopes_supported\":[" + scopes + "]") + "}";
    }

    static String token(String access, @Nullable String refresh, int seconds) {
        return "{\"access_token\":\"" + access + "\",\"token_type\":\"Bearer\",\"expires_in\":" + seconds
                + (refresh == null ? "" : ",\"refresh_token\":\"" + refresh + "\"") + "}";
    }

    List<Request> requests(String path) {
        return server.requests().stream().filter(request -> request.path().equals(path)).toList();
    }

    List<String> paths() {
        List<String> paths = new ArrayList<>();
        server.requests().forEach(request -> paths.add(request.path()));
        return paths;
    }

    /** The form fields of the token requests, in order. */
    List<Map<String, String>> tokenRequests() {
        return requests("/token").stream().map(request -> LoopbackCallbacks.parameters(new String(request.body(), StandardCharsets.UTF_8))).toList();
    }

    @Override
    public void close() {
        server.close();
    }
}
