// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.client;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.client.transport.McpHttpClientTransportAuthorizationException;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.json.JsonMapper;

/** Calls of an MCP client to a Streamable HTTP server. */
public final class McpClients {

    /** Why a call failed, as far as the types of the failure tell. */
    public enum Failure {
        /** The server refused the credential (401 or 403). */
        AUTH,
        /** The server was not reached or the connection broke. */
        UNREACHABLE,
        /** Anything else. */
        OTHER
    }

    private McpClients() {
    }

    /**
     * Connects and initializes a client.
     *
     * @param uri the endpoint; without a path the endpoint is {@code /mcp}. Whether the URL may carry the token is the caller's check
     * @param token the bearer token
     * @param timeout the time limit of the connection, of the initialization and of each request
     * @param customizer settings of the HTTP client, such as a trust store or a proxy
     * @return the initialized client, which the caller closes
     * @throws RuntimeException as the SDK throws it ({@link #classify}); nothing is left open then
     */
    public static McpSyncClient open(URI uri, String token, Duration timeout, Consumer<HttpClient.Builder> customizer) {
        String path = uri.getRawPath();
        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(uri.getScheme() + "://" + uri.getRawAuthority())
                .endpoint(path == null || path.isEmpty() ? "/mcp" : path)
                .jsonMapper(new JacksonMcpJsonMapper(JsonMapper.builder().build()))
                .connectTimeout(timeout)
                .customizeClient(customizer)
                .addHttpRequestCustomizer((request, _, _, _, _) -> request.header("Authorization", "Bearer " + token))
                .build();
        McpSyncClient client = McpClient.sync(transport).requestTimeout(timeout).initializationTimeout(timeout).build();
        try {
            client.initialize();
        } catch (RuntimeException failure) {
            try {
                client.close();
            } catch (RuntimeException closing) {
                failure.addSuppressed(closing);
            }
            throw failure;
        }
        return client;
    }

    /**
     * The names of all tools, read page by page from the first.
     *
     * @param client an initialized client
     * @return the names
     * @throws IllegalStateException when the server answers with a cursor that it gave before, which would never end
     */
    public static List<String> listToolNames(McpSyncClient client) {
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String cursor = McpSchema.FIRST_PAGE;
        while (true) {
            McpSchema.ListToolsResult page = client.listTools(cursor);
            page.tools().forEach(tool -> names.add(tool.name()));
            cursor = page.nextCursor();
            if (cursor == null || cursor.isEmpty()) {
                return List.copyOf(names);
            }
            if (!seen.add(cursor)) {
                throw new IllegalStateException("the server repeated a cursor of the tool list");
            }
        }
    }

    /**
     * Sorts a failure of a client by the types in its cause chain; no text of an exception is read.
     *
     * @param failure the failure
     * @return what it was
     */
    public static Failure classify(Throwable failure) {
        boolean unreachable = false;
        Set<Throwable> seen = new HashSet<>();
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof McpHttpClientTransportAuthorizationException) {
                return Failure.AUTH;
            }
            unreachable |= cause instanceof IOException || cause instanceof UnresolvedAddressException;
        }
        return unreachable ? Failure.UNREACHABLE : Failure.OTHER;
    }
}
