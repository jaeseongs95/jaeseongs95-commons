// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.HeapAdmission;
import io.github.jaeseongs95.commons.base.JsonMember;
import io.github.jaeseongs95.commons.base.ServerSentEvents;

/**
 * An MCP server that an agent starts and speaks with over the standard streams, one JSON message on a line: it hands each message to a server behind a {@link Transport} and
 * each answer back as it is. It needs the JDK alone.
 *
 * <p>What an agent does itself when it reaches a server by HTTP is done here: the session of the server goes with every message, a session that the server does not know any
 * more is begun again, and the messages of the server that answer nothing are listened to.
 *
 * <p>The messages on their way take their share of one budget of memory ({@link HeapAdmission}), so their number has a bound. While the budget is taken no further message is
 * read, and one that waits too long for its share is answered as busy: an answer of the agent that a running call waits for can come after it. The threads that carry them have
 * a bound of their own; a message beyond it waits, with its share, for a thread.
 */
public final class McpStdioBridge {

    private static final String POST = "POST";
    private static final String INITIALIZE = "\"initialize\"";
    private static final String INITIALIZED = "\"notifications/initialized\"";
    private static final byte[] INITIALIZED_MESSAGE = ("{\"jsonrpc\":\"2.0\",\"method\":" + INITIALIZED + "}").getBytes(StandardCharsets.UTF_8);
    private static final String NO_ID = "null";
    private static final int OK = 200;
    private static final int LAST_SUCCESS = 299;
    /** The exit code when the agent does not take the answers. */
    private static final int OUTPUT_FAILED = 2;
    private static final int UNKNOWN_SESSION = 404;
    private static final int FIRST_SERVER_ERROR = 500;
    /** The code of the errors of an implementation in JSON-RPC 2.0. */
    private static final int SERVER_ERROR = -32000;
    /** How long a thread for the calls stays without one. */
    private static final long IDLE_THREAD_SECONDS = 60;

    /** How the messages reach the server. */
    public interface Transport {

        /**
         * Sends a message and gives the answer as soon as its head is here.
         *
         * @param method the method of HTTP: POST sends a message, GET listens to the messages of the server, DELETE ends the session
         * @param session the session of the request
         * @param message the message, empty for a request that has none
         * @return the answer, which the caller closes
         * @throws ResidentException if the server cannot be reached
         * @throws IOException if the connection broke off after the request was taken
         */
        Reply send(String method, McpSession session, byte[] message) throws ResidentException, IOException;

        /**
         * As {@link #send} without a message, but empty when no server runs: none is started for it.
         *
         * @param method the method
         * @param session the session
         * @return the answer, or empty
         * @throws ResidentException if the server cannot be reached
         * @throws IOException if the connection broke off
         */
        Optional<Reply> sendIfRunning(String method, McpSession session) throws ResidentException, IOException;
    }

    /** An answer of the server whose messages come one by one. Closing it ends it, also under a read of another thread. */
    public interface Reply extends Closeable {

        /**
         * The status.
         *
         * @return the status of HTTP
         */
        int status();

        /**
         * The session that the server has given with this answer.
         *
         * @return the session, or {@code null}
         */
        @Nullable String session();

        /**
         * The next message, on one line.
         *
         * @return the message, or {@code null} at the end
         * @throws ServerSentEvents.TooLargeException when a message is larger than the transport accepts
         * @throws IOException when the answer breaks off
         */
        @Nullable String next() throws IOException;
    }

    /** The texts of the product: the messages of the errors that the agent gets, and the lines for the error stream. */
    public interface Messages {

        /**
         * The message was not sent, for the calls before it take the memory.
         *
         * @return the message of the error
         */
        String busy();

        /**
         * The message is larger than the limit.
         *
         * @return the message of the error
         */
        String messageTooLarge();

        /**
         * The server did not take the call.
         *
         * @param reason why
         * @return the message of the error
         */
        String unavailable(String reason);

        /**
         * The answer of the server is larger than the limit.
         *
         * @param detail what is larger than what
         * @return the message of the error
         */
        String answerTooLarge(String detail);

        /**
         * The call was sent and no answer came back.
         *
         * @return the message of the error
         */
        String answerLost();

        /**
         * The server refused with a status and no error of its own.
         *
         * @param status the status
         * @return the message of the error
         */
        String serverStatus(int status);

        /**
         * The agent left while a call was running.
         *
         * @return a line for the error stream
         */
        String leftBeforeAnswered();

        /**
         * The session could not be ended.
         *
         * @param reason why
         * @return a line for the error stream
         */
        String sessionNotEnded(String reason);

        /**
         * The stream of the messages of the server could not be closed.
         *
         * @param reason why
         * @return a line for the error stream
         */
        String streamNotClosed(String reason);

        /**
         * The agent takes no answers any more.
         *
         * @return a line for the error stream
         */
        String outputLost();
    }

    /**
     * The limits.
     *
     * @param maxMessageBytes the largest message of the agent
     * @param callThreads how many messages are carried at once
     * @param leaveWait how long the calls that still run get when the agent has left
     * @param listenAgain the pause before the next stream of the messages of the server
     */
    public record Limits(int maxMessageBytes, int callThreads, Duration leaveWait, Duration listenAgain) {
    }

    private final Transport transport;
    private final PrintStream out;
    private final PrintStream err;
    private final HeapAdmission memory;
    private final Messages messages;
    private final Limits limits;
    /** Its queue needs no bound of its own: every message in it holds a share of the memory. */
    private final ThreadPoolExecutor calls;

    /** What the agent has begun its session with, to begin it again. */
    private volatile byte[] beginning = new byte[0];
    private volatile McpSession session = McpSession.NONE;
    private @Nullable Listener listener;
    private @Nullable Thread listening;
    private volatile boolean outputLost;

    /**
     * A bridge for one run.
     *
     * @param transport how the messages reach the server
     * @param out where the agent reads the answers
     * @param err the error stream
     * @param memory the budget of the messages on their way
     * @param messages the texts
     * @param limits the limits
     */
    public McpStdioBridge(Transport transport, PrintStream out, PrintStream err, HeapAdmission memory, Messages messages, Limits limits) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.out = Objects.requireNonNull(out, "out");
        this.err = Objects.requireNonNull(err, "err");
        this.memory = Objects.requireNonNull(memory, "memory");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.calls = new ThreadPoolExecutor(limits.callThreads(), limits.callThreads(), IDLE_THREAD_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                Thread.ofPlatform().daemon().name("calls-to-the-server-", 1).factory());
        calls.allowCoreThreadTimeOut(true);
    }

    /**
     * Carries the messages until the agent closes the input. An input that fails, or is interrupted, is left as a closed one is: the stream of the server ends and so does the
     * session.
     *
     * @param in the messages of the agent
     * @return the exit code of the process: 0, or 2 when the answers could not be written
     * @throws IOException when the input fails
     */
    public int run(InputStream in) throws IOException {
        InputStream input = new BufferedInputStream(in);
        try {
            for (byte[] line = nextLine(input); line != null && !outputLost; line = nextLine(input)) {
                if (line.length > 0) {
                    take(new Message(line));
                }
            }
        } finally {
            leave();
        }
        return outputLost ? OUTPUT_FAILED : 0;
    }

    private void take(Message message) {
        int share = memory.shareOf(message.bytes.length);
        if (!memory.enter(share)) {
            refuse(message, error(messages.busy()));
            return;
        }
        if (INITIALIZE.equals(message.method)) {
            // the messages after it need the session that its answer gives
            carry(message, share);
        } else if (INITIALIZED.equals(message.method)) {
            // the server has to know it before the next message, which the agent sends at once
            carry(message, share);
            startListening();
        } else {
            carryBeside(message, share);
        }
    }

    /** Carries the message beside the others; when no thread can be started for it, the share of the message goes back. */
    private void carryBeside(Message message, int share) {
        boolean begun = false;
        try {
            calls.execute(() -> carry(message, share));
            begun = true;
        } finally {
            if (!begun) {
                memory.leave(share);
            }
        }
    }

    /** One line without its end, or null at the end of the input. What exceeds the limit is cut, and the message is then refused. */
    private byte @Nullable [] nextLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int next = in.read();
        if (next < 0) {
            return null;
        }
        while (next >= 0 && next != '\n') {
            if (next != '\r' && line.size() <= limits.maxMessageBytes()) {
                line.write(next);
            }
            next = in.read();
        }
        return line.toByteArray();
    }

    /** A message of the agent: a request if it has a method and an id. */
    private static final class Message {

        private final byte[] bytes;
        private final @Nullable String method;
        private final @Nullable String id;

        Message(byte[] bytes) {
            this.bytes = bytes;
            String text = new String(bytes, StandardCharsets.UTF_8);
            method = JsonMember.plain(JsonMember.of(text, "method"));
            String given = JsonMember.of(text, "id");
            // null is the id of an answer to nobody, not one that an answer could name
            id = NO_ID.equals(given) ? null : given;
        }

        boolean isRequest() {
            return method != null && id != null;
        }
    }

    // ---- a message of the agent ----

    private void carry(Message message, int share) {
        try {
            carry(message);
        } finally {
            memory.leave(share);
        }
    }

    private void carry(Message message) {
        String failure;
        try {
            failure = message.bytes.length > limits.maxMessageBytes() ? error(messages.messageTooLarge()) : answered(message);
        } catch (ResidentException notCarried) {
            failure = error(messages.unavailable(String.valueOf(notCarried.getMessage())));
        } catch (ServerSentEvents.TooLargeException tooLarge) {
            failure = error(messages.answerTooLarge(String.valueOf(tooLarge.getMessage())));
        } catch (IOException brokenOff) {
            failure = error(messages.answerLost());
        }
        if (failure != null) {
            refuse(message, failure);
        }
    }

    /** Answers the message with this error, if it is one that is answered. */
    private void refuse(Message message, String failure) {
        if (message.isRequest()) {
            print("{\"jsonrpc\":\"2.0\",\"id\":" + message.id + ",\"error\":" + failure + "}");
        }
    }

    /** Prints what answers the message, and gives the error to answer with if nothing did. */
    private @Nullable String answered(Message message) throws ResidentException, IOException {
        boolean begins = INITIALIZE.equals(message.method);
        if (begins) {
            stopListening();
            beginning = message.bytes;
            session = McpSession.NONE;
        }
        McpSession used = session;
        try (Reply first = transport.send(POST, used, message.bytes)) {
            if (first.status() != UNKNOWN_SESSION || used.id() == null) {
                return handedOn(message, begins, first);
            }
        }
        try (Reply second = transport.send(POST, renewed(used), message.bytes)) {
            return handedOn(message, false, second);
        }
    }

    private @Nullable String handedOn(Message message, boolean begins, Reply answer) throws IOException {
        if (answer.status() < OK || answer.status() > LAST_SUCCESS) {
            String refusal = answer.next();
            String reason = refusal == null ? null : JsonMember.of(refusal, "error");
            return reason != null ? reason : error(messages.serverStatus(answer.status()));
        }
        boolean answered = false;
        for (String line = answer.next(); line != null; line = answer.next()) {
            boolean isTheAnswer = JsonMember.same(message.id, JsonMember.of(line, "id")) && JsonMember.of(line, "method") == null;
            if (begins && isTheAnswer) {
                // before the agent sees the answer and sends the next message
                session = begun(answer, line);
            }
            answered |= isTheAnswer;
            print(line);
        }
        if (message.isRequest() && !answered) {
            throw new IOException("the answer has no result");
        }
        return null;
    }

    // ---- the session with the server ----

    private static McpSession begun(Reply answer, String line) {
        String result = JsonMember.of(line, "result");
        String protocol = result == null ? null : JsonMember.of(result, "protocolVersion");
        return new McpSession(answer.session(), protocol == null ? null : protocol.replace("\"", ""));
    }

    /** A new session in the place of one that the server does not know any more; the agent notices nothing of it. */
    private synchronized McpSession renewed(McpSession unknown) throws ResidentException, IOException {
        if (!Objects.equals(session, unknown)) {
            // another message has begun it already
            return session;
        }
        McpSession begun;
        try (Reply answer = transport.send(POST, McpSession.NONE, beginning)) {
            String line = answer.next();
            if (answer.status() != OK || line == null || JsonMember.of(line, "result") == null) {
                throw new IOException("the server has begun no session");
            }
            begun = begun(answer, line);
        }
        transport.send(POST, begun, INITIALIZED_MESSAGE).close();
        session = begun;
        startListening();
        return begun;
    }

    /** Listens to the session of now, and to no other one any more. */
    private synchronized void startListening() {
        stopListening();
        Listener next = new Listener(session);
        listener = next;
        listening = Thread.ofPlatform().daemon().name("messages-of-the-server").start(next);
    }

    /** Ends the stream of the messages of the server and answers its thread, which ends soon. */
    private synchronized @Nullable Thread stopListening() {
        if (listener != null) {
            listener.stop();
            listener = null;
        }
        return listening;
    }

    /** Prints the messages that the server sends of its own accord in one session, until it is stopped. */
    private final class Listener implements Runnable {

        private final McpSession own;
        private final CountDownLatch stopped = new CountDownLatch(1);
        private @Nullable Reply stream;

        Listener(McpSession own) {
            this.own = own;
        }

        @Override
        public void run() {
            try {
                boolean again = stopped.getCount() > 0 && mayListenAgain();
                while (again) {
                    // the pause between two streams
                    again = !stopped.await(limits.listenAgain().toMillis(), TimeUnit.MILLISECONDS) && mayListenAgain();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        /** Listens until the stream ends, and says whether the server can have another one for this session. */
        private boolean mayListenAgain() {
            try {
                Optional<Reply> answer = transport.sendIfRunning("GET", own);
                if (answer.isEmpty()) {
                    return true;
                }
                try (Reply incoming = answer.orElseThrow()) {
                    if (!hold(incoming)) {
                        return false;
                    }
                    if (incoming.status() == OK) {
                        for (String line = incoming.next(); line != null; line = incoming.next()) {
                            print(line);
                        }
                    }
                    // a status of the 400s: the server has no such stream, or does not know the session any more
                    return incoming.status() == OK || incoming.status() >= FIRST_SERVER_ERROR;
                }
            } catch (ResidentException | IOException ended) {
                // the server has gone and can come back; the next call of the agent says what is wrong
                return true;
            }
        }

        /** Keeps the stream, for {@link #stop} to end it; false when that has been called already. */
        private synchronized boolean hold(Reply incoming) {
            stream = incoming;
            return stopped.getCount() > 0;
        }

        /** Ends the stream, also while the thread waits for its next message, and the thread with it. */
        synchronized void stop() {
            stopped.countDown();
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException failure) {
                    err.println(messages.streamNotClosed(String.valueOf(failure.getMessage())));
                }
            }
        }
    }

    /** The agent has closed the input: the calls that still run get a short time, and the server may forget the session. */
    private void leave() {
        calls.shutdown();
        try {
            if (!calls.awaitTermination(limits.leaveWait().toMillis(), TimeUnit.MILLISECONDS)) {
                err.println(messages.leftBeforeAnswered());
                calls.shutdownNow();
            }
            // the last call can have begun a new session; a request to listen that is on its way must not reach the server after the end
            Thread last = stopListening();
            if (last != null) {
                last.join(limits.leaveWait());
            }
        } catch (InterruptedException interrupted) {
            calls.shutdownNow();
            // an interruption before the stream was stopped must not leave it listening after the end
            stopListening();
            Thread.currentThread().interrupt();
        }
        McpSession last = session;
        try {
            if (last.id() != null) {
                Optional<Reply> ended = transport.sendIfRunning("DELETE", last);
                if (ended.isPresent()) {
                    ended.orElseThrow().close();
                }
            }
        } catch (ResidentException | IOException failure) {
            err.println(messages.sessionNotEnded(String.valueOf(failure.getMessage())));
        }
    }

    // ---- the output ----

    /** An error of JSON-RPC with this message, as a text of JSON: the signs that end it and the control characters are escaped. */
    static String error(String message) {
        StringBuilder text = new StringBuilder("{\"code\":").append(SERVER_ERROR).append(",\"message\":\"");
        for (int at = 0; at < message.length(); at++) {
            char next = message.charAt(at);
            if (next < ' ') {
                text.append(String.format("\\u%04x", (int) next));
            } else {
                if (next == '"' || next == '\\') {
                    text.append('\\');
                }
                text.append(next);
            }
        }
        return text.append("\"}").toString();
    }

    /** One message on one line; the threads of two calls never mix theirs. An agent that takes no answers any more is told of once. */
    private void print(String line) {
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (out) {
            out.write(bytes, 0, bytes.length);
            if (out.checkError() && !outputLost) {
                outputLost = true;
                err.println(messages.outputLost());
            }
        }
    }
}
