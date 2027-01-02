// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.TimeBudget;

/**
 * Talks to a running resident program over the loopback, one HTTP request on a connection of its own. The secret of the address is the password of HTTP Basic authentication,
 * sent with the first request (there is no challenge round).
 *
 * <p>The port of a program that has ended is free for every account of the computer, so the connection is made first and the program looked for again ({@link Listener}) before
 * a byte goes over it. The program names its port in the address only while it listens there: if it is still there after the connection was made, the connection was made to it,
 * and it stays with it whoever has the port later.
 *
 * <p>There is no retry here. A connection that cannot be made or is not one to the program, or an answer 401, means the request was not taken
 * ({@link ResidentUnreachableException}); the caller finds the program anew and asks once more. What any other status means is the caller's to say.
 *
 * @param <A> the address
 */
public final class LoopbackProgramClient<A extends ProgramAddress> {

    private static final String AUTHORIZATION = "Authorization";
    private static final String POST = "POST";
    private static final int UNAUTHORIZED = 401;
    /** The read timeout of a socket that never ends a read. */
    private static final int NO_TIMEOUT = 0;

    /**
     * Tells whether the program of an address still listens there.
     *
     * @param <A> the address
     */
    @FunctionalInterface
    public interface Listener<A extends ProgramAddress> {

        /**
         * Whether this address is the one that the program publishes now, and its process lives.
         *
         * @param address the address
         * @return whether the program is there
         * @throws IOException when the published address cannot be read
         */
        boolean isAt(A address) throws IOException;
    }

    /**
     * What a request makes of the response. It sees the bytes only, never the connection: the socket stays with this class.
     *
     * @param <T> what it makes
     */
    @FunctionalInterface
    public interface ResponseReader<T> {

        /**
         * Reads a response.
         *
         * @param status its status, not 401
         * @param body its body, which ends with the call
         * @param declaredLength the length its sender declared, or -1
         * @return the result
         * @throws IOException when the body cannot be read
         * @throws ResidentException when the response says that the request failed
         */
        T read(int status, InputStream body, long declaredLength) throws IOException, ResidentException;
    }

    private final String program;
    private final String user;
    private final Listener<A> listener;
    private final int connectTimeoutMillis;
    private final long answerTimeoutMillis;
    private final int maxHeadBytes;

    /**
     * A client.
     *
     * @param program how the messages call the program, such as {@code "the background program"}
     * @param user the user name of the Basic authentication
     * @param listener tells whether the program is still at an address
     * @param connectTimeout how long a connection may take; a connection over the loopback is made, or refused, at once
     * @param answerTimeout how long a request waits for its answer at most
     * @param maxHeadBytes the most that the head of an answer may take
     */
    public LoopbackProgramClient(String program, String user, Listener<A> listener, Duration connectTimeout, Duration answerTimeout, int maxHeadBytes) {
        this.program = Objects.requireNonNull(program, "program");
        this.user = Objects.requireNonNull(user, "user");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.connectTimeoutMillis = Math.toIntExact(connectTimeout.toMillis());
        this.answerTimeoutMillis = Math.toIntExact(answerTimeout.toMillis());
        this.maxHeadBytes = maxHeadBytes;
    }

    /**
     * One POST within a budget. The timeouts are what is left of the budget, at most their own bounds; the read timeout bounds each read.
     *
     * @param <T> what the reader makes
     * @param address the program
     * @param path the path
     * @param headers the headers besides the authorization
     * @param body the body
     * @param budget the time of the whole call
     * @param reader makes the result of the response
     * @return the result
     * @throws ResidentUnreachableException when the program has not taken the request
     * @throws ResidentException when the budget is spent, the program does not answer in time, the connection fails or the reader says so
     */
    public <T> T post(A address, String path, Map<String, String> headers, byte[] body, TimeBudget budget, ResponseReader<T> reader) throws ResidentException {
        long left = budget.remainingMillis(answerTimeoutMillis);
        if (left <= 0) {
            throw new ResidentException("the call ran out of its time before " + program + " was asked");
        }
        return post(address, path, headers, body, (int) Math.min(connectTimeoutMillis, left), (int) left, reader);
    }

    /**
     * As {@link #post}, for a request that takes the time that it takes: no wait for the answer ends.
     *
     * @param <T> what the reader makes
     * @param address the program
     * @param path the path
     * @param headers the headers besides the authorization
     * @param body the body
     * @param reader makes the result of the response
     * @return the result
     * @throws ResidentUnreachableException when the program has not taken the request
     * @throws ResidentException when the connection fails or the reader says so
     */
    public <T> T postUnbounded(A address, String path, Map<String, String> headers, byte[] body, ResponseReader<T> reader) throws ResidentException {
        return post(address, path, headers, body, connectTimeoutMillis, NO_TIMEOUT, reader);
    }

    private <T> T post(A address, String path, Map<String, String> headers, byte[] body, int connectMillis, int answerMillis, ResponseReader<T> reader)
            throws ResidentException {
        try (LoopbackHttpConnection connection = connected(address, connectMillis, answerMillis)) {
            connection.send(POST, path, authorized(address, headers), body);
            if (connection.status() == UNAUTHORIZED) {
                throw unknownClient();
            }
            return reader.read(connection.status(), connection.body(), connection.declaredLength());
        } catch (ConnectException unreachable) {
            // a refused connection: the request was not taken
            throw new ResidentUnreachableException(program + " cannot be reached", unreachable);
        } catch (SocketTimeoutException slow) {
            throw new ResidentException(program + " did not answer in time", slow);
        } catch (IOException failure) {
            throw new ResidentException("the call to " + program + " failed: " + failure.getClass().getSimpleName(), failure);
        }
    }

    /**
     * A request whose answer is read as it comes: its head is here, and the caller reads the rest and closes the connection.
     *
     * @param address the program
     * @param method the method of HTTP
     * @param path the path
     * @param headers the headers besides the authorization
     * @param body the body
     * @param readTimeout how long each wait for the answer lasts; zero: as long as it takes
     * @return the connection
     * @throws ResidentUnreachableException when the program has not taken the request
     * @throws IOException when the connection broke off after that
     */
    public LoopbackHttpConnection open(A address, String method, String path, Map<String, String> headers, byte[] body, Duration readTimeout)
            throws ResidentUnreachableException, IOException {
        LoopbackHttpConnection connection;
        try {
            connection = connected(address, connectTimeoutMillis, Math.toIntExact(readTimeout.toMillis()));
        } catch (IOException notAsked) {
            throw new ResidentUnreachableException(program + " cannot be reached", notAsked);
        }
        try {
            connection.send(method, path, authorized(address, headers), body);
            if (connection.status() == UNAUTHORIZED) {
                throw unknownClient();
            }
            return connection;
        } catch (ResidentUnreachableException | IOException | RuntimeException failure) {
            close(connection, failure);
            throw failure;
        }
    }

    /**
     * The read timeout of the answers that {@link #post} bounds.
     *
     * @return the timeout
     */
    public Duration answerTimeout() {
        return Duration.ofMillis(answerTimeoutMillis);
    }

    /** A connection to the program of this address, on which nothing has been sent; one to anybody else is ended. */
    private LoopbackHttpConnection connected(A address, int connectMillis, int answerMillis) throws IOException, ResidentUnreachableException {
        LoopbackHttpConnection connection = LoopbackHttpConnection.to(address.port(), connectMillis, answerMillis, maxHeadBytes);
        try {
            if (!listener.isAt(address)) {
                throw new ResidentUnreachableException(program + " has left its address");
            }
            return connection;
        } catch (ResidentUnreachableException | IOException | RuntimeException failure) {
            close(connection, failure);
            throw failure;
        }
    }

    private static void close(LoopbackHttpConnection connection, Exception failure) {
        try {
            connection.close();
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    private Map<String, String> authorized(A address, Map<String, String> headers) {
        Map<String, String> all = new LinkedHashMap<>();
        all.put(AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString((user + ":" + address.secret()).getBytes(StandardCharsets.UTF_8)));
        all.putAll(headers);
        return all;
    }

    private ResidentUnreachableException unknownClient() {
        return new ResidentUnreachableException(program + " at the address does not know this client");
    }
}
