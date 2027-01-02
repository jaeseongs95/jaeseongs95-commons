// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.ServerSentEvents;
import io.github.jaeseongs95.commons.base.TimeBudget;

/**
 * The transport of a {@link McpStdioBridge} to the MCP address of a resident program over the loopback. The bridge reaches the program that the address of the account names, if
 * that one still runs, over a connection that was made while it did ({@link LoopbackProgramClient}), so the agent needs no port and no secret in its settings.
 *
 * <p>A program that has not taken a message is waited for until it is gone, and the message goes to the next one; a message that a program has taken is never sent again.
 *
 * @param <A> the address
 */
public final class LoopbackMcpTransport<A extends ProgramAddress> implements McpStdioBridge.Transport {

    private static final String SESSION = "Mcp-Session-Id";
    private static final String VERSION = "MCP-Protocol-Version";
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String DELETE = "DELETE";

    private final ResidentSupervisor<A> supervisor;
    private final ResidentFinder<A> finder;
    private final LoopbackProgramClient<A> client;
    private final String path;
    private final int maxMessageBytes;

    /**
     * A transport.
     *
     * @param supervisor starts the program when none runs
     * @param finder finds the program that runs, whatever its build
     * @param client connects to it
     * @param path the MCP path of the program
     * @param maxMessageBytes the largest message of an answer
     */
    public LoopbackMcpTransport(ResidentSupervisor<A> supervisor, ResidentFinder<A> finder, LoopbackProgramClient<A> client, String path, int maxMessageBytes) {
        this.supervisor = Objects.requireNonNull(supervisor, "supervisor");
        this.finder = Objects.requireNonNull(finder, "finder");
        this.client = Objects.requireNonNull(client, "client");
        this.path = Objects.requireNonNull(path, "path");
        this.maxMessageBytes = maxMessageBytes;
    }

    @Override
    public McpStdioBridge.Reply send(String method, McpSession session, byte[] message) throws ResidentException, IOException {
        return supervisor.call((address, _) -> exchange(address, method, session, message), TimeBudget.none());
    }

    @Override
    public Optional<McpStdioBridge.Reply> sendIfRunning(String method, McpSession session) throws ResidentException, IOException {
        Optional<A> live = finder.live();
        return live.isPresent() ? Optional.of(exchange(live.orElseThrow(), method, session, new byte[0])) : Optional.empty();
    }

    /** A call and a stream take the time that they take, so no wait for them ends; only the end of a session is not waited for so long. */
    private McpStdioBridge.Reply exchange(A address, String method, McpSession session, byte[] message) throws ResidentException, IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/json, text/event-stream");
        String id = session.id();
        if (id != null) {
            headers.put(SESSION, id);
        }
        String protocol = session.protocol();
        if (protocol != null) {
            headers.put(VERSION, protocol);
        }
        if (message.length > 0) {
            headers.put(CONTENT_TYPE, "application/json");
        }
        LoopbackHttpConnection connection = client.open(address, method, path, headers, message, DELETE.equals(method) ? client.answerTimeout() : Duration.ZERO);
        try {
            String type = connection.header(CONTENT_TYPE);
            boolean events = type != null && type.toLowerCase(Locale.ROOT).startsWith("text/event-stream");
            return new Answer(connection, new ServerSentEvents(connection.body(), events, maxMessageBytes));
        } catch (IOException | RuntimeException failure) {
            try {
                connection.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** An answer on its connection. */
    private static final class Answer implements McpStdioBridge.Reply {

        private final LoopbackHttpConnection connection;
        private final ServerSentEvents events;

        Answer(LoopbackHttpConnection connection, ServerSentEvents events) {
            this.connection = connection;
            this.events = events;
        }

        @Override
        public int status() {
            return connection.status();
        }

        @Override
        public @Nullable String session() {
            return connection.header(SESSION);
        }

        /** A line end in a JSON text stands between two of its words only, so a message is put on one line. */
        @Override
        public @Nullable String next() throws IOException {
            for (ServerSentEvents.Event event = events.next(); event != null; event = events.next()) {
                String message = event.data().replace('\r', ' ').replace('\n', ' ').strip();
                if (!message.isEmpty()) {
                    return message;
                }
            }
            return null;
        }

        @Override
        public void close() throws IOException {
            connection.close();
        }
    }
}
