// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.HeapAdmission;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.test.Awaiting;

/** What an agent that has started the bridge reads and what the resident program gets, with a loopback server as the program. */
@VeridgerKind("INT")
class McpStdioBridgeTest {

    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{}}";
    private static final String INITIALIZED = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}";
    private static final String BEGUN = "{\"jsonrpc\":\"2.0\",\"id\":0,\"result\":{\"protocolVersion\":\"2025-11-25\"}}";
    private static final String CALL = "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"id\":1,\"text\":\"한글\"}}";
    private static final String RESULT = "{\"jsonrpc\":\"2.0\",\"id\":7,\"result\":{}}";
    /** Only bounds a test that hangs. */
    private static final long HANGS_SECONDS = 30;
    private static final String PATH = "/mcp";
    private static final int MAX_REQUEST = 1024 * 1024;
    private static final int MAX_ANSWER = 4 * 1024 * 1024;
    private static final int CALL_THREADS = 8;
    private static final Duration MEMORY_WAIT = Duration.ofSeconds(30);

    /** The texts of the test: each names its error. */
    private static final McpStdioBridge.Messages TEXTS = new McpStdioBridge.Messages() {
        @Override
        public String busy() {
            return "CLIENT_BUSY: busy";
        }

        @Override
        public String messageTooLarge() {
            return "MESSAGE_TOO_LARGE: too large";
        }

        @Override
        public String unavailable(String reason) {
            return "UNAVAILABLE: " + reason;
        }

        @Override
        public String answerTooLarge(String detail) {
            return "SERVER_ANSWER_TOO_LARGE: " + detail;
        }

        @Override
        public String answerLost() {
            return "SERVER_ANSWER_LOST: lost";
        }

        @Override
        public String serverStatus(int status) {
            return "answered with the status " + status;
        }

        @Override
        public String leftBeforeAnswered() {
            return "left before answered";
        }

        @Override
        public String sessionNotEnded(String reason) {
            return "session not ended: " + reason;
        }

        @Override
        public String streamNotClosed(String reason) {
            return "stream not closed: " + reason;
        }

        @Override
        public String outputLost() {
            return "the answers cannot be written to the standard output";
        }
    };

    /** One request as the program got it. */
    private record Received(String method, @Nullable String session, @Nullable String protocol, @Nullable String authorization, String body) {
    }

    /** What the program does with a message that is no beginning of a session. */
    @FunctionalInterface
    private interface Behaviour {
        void answer(HttpExchange exchange, Received request) throws IOException;
    }

    private final Path home;
    private final MemoryBook book = new MemoryBook();
    private final FakeProcesses processes = new FakeProcesses();
    private final HttpServer program = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    private final ExecutorService handlers = Executors.newVirtualThreadPerTaskExecutor();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private Behaviour calls = (exchange, _) -> send(exchange, 200, "application/json", RESULT);
    private Behaviour streams = (exchange, _) -> exchange.sendResponseHeaders(405, -1);
    private final CountDownLatch sessionEnd = new CountDownLatch(1);
    private int sessions;

    McpStdioBridgeTest(@TempDir Path dir) throws IOException {
        home = dir;
        program.setExecutor(handlers);
        program.createContext(PATH, this::handle);
        program.start();
        processes.add(1);
        book.address.set(new TestAddress(program.getAddress().getPort(), 1, 1, "b", TestAddress.SECRET));
    }

    @AfterEach
    void end() {
        program.stop(0);
        handlers.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Received request = new Received(exchange.getRequestMethod(), exchange.getRequestHeaders().getFirst("Mcp-Session-Id"),
                    exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"), exchange.getRequestHeaders().getFirst("Authorization"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            received.add(request);
            if (Objects.equals(INITIALIZE, request.body())) {
                exchange.getResponseHeaders().set("Mcp-Session-Id", "session-" + ++sessions);
                send(exchange, 200, "application/json", BEGUN);
            } else if (Objects.equals("GET", request.method())) {
                streams.answer(exchange, request);
            } else if (Objects.equals("DELETE", request.method())) {
                sessionEnd.countDown();
                exchange.sendResponseHeaders(202, -1);
            } else if (!request.body().contains("\"id\"")) {
                exchange.sendResponseHeaders(202, -1);
            } else {
                calls.answer(exchange, request);
            }
        }
    }

    private static void send(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    /** What the agent reads when it sends these lines and closes the input. */
    private List<String> answersTo(String... lines) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int exit = pipe(out).run(input(lines));
        assertThat(exit).isZero();
        return out.toString(StandardCharsets.UTF_8).lines().toList();
    }

    private McpStdioBridge pipe(OutputStream out) throws IOException {
        return pipe(out, System.err, HeapAdmission.ofHeap(256L * 1024 * 1024, 1, MEMORY_WAIT));
    }

    private McpStdioBridge pipe(OutputStream out, PrintStream err, HeapAdmission memory) throws IOException {
        return pipe(out, err, memory, CALL_THREADS);
    }

    private McpStdioBridge pipe(OutputStream out, PrintStream err, HeapAdmission memory, int callThreads) throws IOException {
        return new McpStdioBridge(transport(), new PrintStream(out, true, StandardCharsets.UTF_8), err, memory, TEXTS,
                new McpStdioBridge.Limits(MAX_REQUEST, callThreads, Duration.ofSeconds(5), Duration.ofSeconds(30)));
    }

    private McpStdioBridge.Transport transport() throws IOException {
        ResidentFinder<TestAddress> finder = new ResidentFinder<>(book, processes, true);
        ResidentSupervisor.Launch launch = new ResidentSupervisor.Launch(home.resolve("none.jar"), home, home.resolve("runtime"), "program.jar", "b",
                (copy, _) -> List.of(copy.toString()), Map.of(), Set.of(), home, home.resolve("state").resolve("program.log"));
        ResidentSupervisor<TestAddress> supervisor = new ResidentSupervisor<>(new ResidentSupervisor.Wording("the program", "out of time"),
                home.resolve("state").resolve("startup.lock"), new FileProtection.Unprotected(), launch,
                new ResidentSupervisor.Timing(Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofMillis(20)), finder, processes, book,
                (_, _) -> { }, Ticker.SYSTEM, DetachedProcess.system());
        LoopbackProgramClient<TestAddress> client = new LoopbackProgramClient<>("the program", "caller", finder, Duration.ofSeconds(2), Duration.ofSeconds(30),
                64 * 1024);
        return new LoopbackMcpTransport<>(supervisor, finder, client, PATH, MAX_ANSWER);
    }

    private static InputStream input(String... lines) {
        return new ByteArrayInputStream((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    /** The input of an agent that sends these lines and waits for {@code seen} before it closes it. */
    private static InputStream inputUntil(CountDownLatch seen, String... lines) {
        return new SequenceInputStream(input(lines), new InputStream() {
            @Override
            public int read() throws IOException {
                await(seen);
                return -1;
            }
        });
    }

    /** What the agent reads; {@code seen} is counted down when it has read a line with this text. */
    private static ByteArrayOutputStream reading(String text, CountDownLatch seen) {
        return new ByteArrayOutputStream() {
            @Override
            public synchronized void write(byte[] bytes, int from, int length) {
                super.write(bytes, from, length);
                if (new String(bytes, from, length, StandardCharsets.UTF_8).contains(text)) {
                    seen.countDown();
                }
            }
        };
    }

    private List<Received> calls() {
        return received.stream().filter(request -> request.body().contains("tools/")).toList();
    }

    // TODO-CASE An input of the agent that fails while it is read is left as a closed one: the failure goes on and the session ends at the server.
    @Test
    @DisplayName("an input of the agent that fails while it is read is left as a closed one: the failure goes on and the "
            + "session ends at the server")
    void aFailingInputEndsTheSession() throws Exception {
        try (InputStream broken = new SequenceInputStream(input(INITIALIZE, INITIALIZED), new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("the agent's pipe broke");
            }
        })) {
            McpStdioBridge pipe = pipe(new ByteArrayOutputStream());

            assertThatThrownBy(() -> pipe.run(broken)).isInstanceOf(IOException.class).hasMessage("the agent's pipe broke");
        }

        assertThat(sessionEnd.await(HANGS_SECONDS, TimeUnit.SECONDS)).isTrue();
        assertThat(received).filteredOn(request -> "DELETE".equals(request.method())).singleElement()
                .extracting(Received::session).isEqualTo("session-1");
    }

    // TODO-CASE A message reaches the program as the agent wrote it, with the secret of the address file, and after the beginning with the session and the version that the server gave; the answers are lines, and the session ends with the agent.
    @Test
    @DisplayName("a message reaches the program as the agent wrote it, with the secret of the address file, and after the beginning with the session and the version that the server gave; the answers are lines, and the session ends with the agent")
    void theMessagesAndTheAnswersAreHandedOn() throws Exception {
        CountDownLatch listens = new CountDownLatch(1);
        AtomicBoolean endedWhileListening = new AtomicBoolean();
        Thread agent = Thread.currentThread();
        streams = (exchange, _) -> {
            listens.countDown();
            endedWhileListening.set(endsWhileUnanswered(agent));
            exchange.sendResponseHeaders(405, -1);
        };
        Behaviour answer = calls;
        // the agent leaves only once the request to listen is on its way, so that every run has one to wait for
        calls = (exchange, request) -> {
            await(listens);
            answer.answer(exchange, request);
        };

        List<String> answers = answersTo(INITIALIZE, INITIALIZED, CALL);
        handlers.close();

        assertThat(answers).containsExactly(BEGUN, RESULT);
        assertThat(received.getFirst()).satisfies(first -> {
            assertThat(first.body()).isEqualTo(INITIALIZE);
            assertThat(first.session()).isNull();
            assertThat(first.protocol()).isNull();
            assertThat(first.authorization()).startsWith("Basic ");
        });
        assertThat(received.get(1).body()).as("before any call").isEqualTo(INITIALIZED);
        assertThat(calls()).singleElement().satisfies(call -> {
            assertThat(call.body()).isEqualTo(CALL);
            assertThat(call.session()).isEqualTo("session-1");
            assertThat(call.protocol()).isEqualTo("2025-11-25");
        });
        assertThat(received.getLast()).extracting(Received::method, Received::session).containsExactly("DELETE", "session-1");
        assertThat(endedWhileListening).as("the end of the session waits for the request to listen").isFalse();
    }

    /**
     * Whether the session is ended while the request to listen has no answer. It waits for what comes next in either case: the
     * end at the server, or the pipe, on the thread of the agent, waiting for that request.
     */
    private boolean endsWhileUnanswered(Thread agent) throws IOException {
        try {
            Awaiting.until(() -> sessionEnd.getCount() == 0 || Arrays.stream(agent.getStackTrace())
                    .anyMatch(frame -> Thread.class.getName().equals(frame.getClassName()) && "join".equals(frame.getMethodName())),
                    Duration.ofSeconds(HANGS_SECONDS), "the end of the session, or the wait for the request to listen");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        }
        return sessionEnd.getCount() == 0;
    }

    // TODO-CASE An answer that is a stream comes as one line for each message of it, also one whose text has several lines.
    @Test
    @DisplayName("an answer that is a stream comes as one line for each message of it, also one whose text has several lines")
    void aStreamIsLines() throws Exception {
        String progress = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}";
        calls = (exchange, _) -> send(exchange, 200, "text/event-stream;charset=UTF-8", ": a comment\n\nevent: message\ndata: " + progress
                + "\n\nid: 1\ndata: {\"jsonrpc\":\"2.0\",\"id\":7,\ndata: \"result\":{}}\n\n");

        assertThat(answersTo(INITIALIZE, INITIALIZED, CALL)).hasSize(3).contains(progress, "{\"jsonrpc\":\"2.0\",\"id\":7, \"result\":{}}");
    }

    // TODO-CASE A call that takes long does not hold up the next one.
    @Test
    @DisplayName("a call that takes long does not hold up the next one")
    void aLongCallHoldsUpNothing() throws Exception {
        CountDownLatch nextAnswered = new CountDownLatch(1);
        String next = CALL.replace("7", "8");
        calls = (exchange, request) -> {
            if (Objects.equals(CALL, request.body())) {
                await(nextAnswered);
                send(exchange, 200, "application/json", RESULT);
            } else {
                send(exchange, 200, "application/json", RESULT.replace("7", "8"));
                nextAnswered.countDown();
            }
        };

        assertThat(answersTo(INITIALIZE, INITIALIZED, CALL, next)).containsExactlyInAnyOrder(BEGUN, RESULT, RESULT.replace("7", "8"));
    }

    // TODO-CASE A session that the server does not know any more is begun again and the call sent once more, and the agent sees its answer only.
    @Test
    @DisplayName("a session that the server does not know any more is begun again and the call sent once more, and the agent sees its answer only")
    void aLostSessionIsBegunAgain() throws Exception {
        calls = (exchange, request) -> {
            if (Objects.equals("session-1", request.session())) {
                send(exchange, 404, "application/json", "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{}}");
            } else {
                send(exchange, 200, "application/json", RESULT);
            }
        };

        assertThat(answersTo(INITIALIZE, INITIALIZED, CALL)).containsExactly(BEGUN, RESULT);

        assertThat(calls()).extracting(Received::session).containsExactly("session-1", "session-2");
        assertThat(received).filteredOn(request -> Objects.equals(INITIALIZED, request.body())).extracting(Received::session)
                .containsExactly("session-1", "session-2");
    }

    // TODO-CASE A message that the server sends of its own accord reaches the agent while the agent waits.
    @Test
    @DisplayName("a message that the server sends of its own accord reaches the agent while the agent waits")
    void theMessagesOfTheServerArrive() throws Exception {
        String changed = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/tools/list_changed\"}";
        CountDownLatch arrived = new CountDownLatch(1);
        streams = (exchange, _) -> send(exchange, 200, "text/event-stream", "data: " + changed + "\n\n");
        // the call is answered when the agent has read the message
        calls = (exchange, _) -> {
            await(arrived);
            send(exchange, 200, "application/json", RESULT);
        };
        ByteArrayOutputStream out = reading("list_changed", arrived);

        pipe(out).run(inputUntil(arrived, INITIALIZE, INITIALIZED, CALL));

        assertThat(out.toString(StandardCharsets.UTF_8).lines()).containsExactly(BEGUN, changed, RESULT);
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.argumentSet("a refusal of the server", (Behaviour) (exchange, _) -> send(exchange, 400, "application/json",
                        "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"No\"}}"),
                        "{\"jsonrpc\":\"2.0\",\"id\":7,\"error\":{\"code\":-32600,\"message\":\"No\"}}"),
                Arguments.argumentSet("a status without a word", (Behaviour) (exchange, _) -> exchange.sendResponseHeaders(503, -1),
                        "with the status 503"),
                Arguments.argumentSet("an answer without a result", (Behaviour) (exchange, _) -> send(exchange, 200, "text/event-stream", ""),
                        "SERVER_ANSWER_LOST: "),
                Arguments.argumentSet("a connection that breaks off", (Behaviour) (exchange, _) -> {
                    exchange.sendResponseHeaders(200, 100);
                    exchange.getResponseBody().write('{');
                }, "SERVER_ANSWER_LOST: "));
    }

    // TODO-CASE A call without an answer gets an error with its own id and the reason, once, and is not sent again.
    @ParameterizedTest
    @MethodSource("failures")
    @DisplayName("a call without an answer gets an error with its own id and the reason, once, and is not sent again")
    void aCallIsNeverLeftWithoutAnAnswer(Behaviour behaviour, String reason) throws Exception {
        calls = behaviour;

        List<String> answers = answersTo(INITIALIZE, INITIALIZED, CALL);

        assertThat(answers).hasSize(2);
        assertThat(answers.getLast()).startsWith("{\"jsonrpc\":\"2.0\",\"id\":7,\"error\":{").contains(reason);
        assertThat(calls()).hasSize(1);
    }

    // TODO-CASE A message for which the calls before it leave no memory is answered as busy with its own id and is not sent; the call before it is answered all the same.
    @Test
    @DisplayName("a message for which the calls before it leave no memory is answered as busy with its own id and is not sent; the call before it is answered all the same")
    void aMessageBeyondTheMemoryIsAnsweredAsBusy() throws Exception {
        CountDownLatch refused = new CountDownLatch(1);
        calls = (exchange, _) -> {
            await(refused);
            send(exchange, 200, "application/json", RESULT);
        };
        ByteArrayOutputStream out = reading("CLIENT_BUSY", refused);

        // the budget of a heap of two mebibytes is one share, which one call takes
        int exit = pipe(out, System.err, HeapAdmission.ofHeap(2L * 1024 * 1024, 1, Duration.ZERO))
                .run(input(INITIALIZE, INITIALIZED, CALL, CALL.replace("7", "8")));

        assertThat(exit).isZero();
        assertThat(out.toString(StandardCharsets.UTF_8).lines()).hasSize(3).contains(BEGUN, RESULT)
                .anySatisfy(line -> assertThat(line).startsWith("{\"jsonrpc\":\"2.0\",\"id\":8,\"error\":{").contains("CLIENT_BUSY: "));
        assertThat(calls()).singleElement().extracting(Received::body).isEqualTo(CALL);
    }

    // TODO-CASE An agent that says again that it is ready has one stream of the messages of the server and not two: the one before is ended.
    @Test
    @DisplayName("an agent that says again that it is ready has one stream of the messages of the server and not two: the one before is ended")
    void theStreamBeforeIsEnded() throws Exception {
        CountDownLatch opened = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        CountDownLatch left = new CountDownLatch(1);
        streams = openStream(opened, left, ended);
        calls = (exchange, _) -> {
            await(ended);
            send(exchange, 200, "application/json", RESULT);
        };

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            // said again before the first stream is open, there is only ever one; and the agent stays until the first one has
            // ended, because it ends in any case when the agent leaves
            pipe(out).run(new SequenceInputStream(inputUntil(opened, INITIALIZE, INITIALIZED), inputUntil(ended, INITIALIZED, CALL)));
            assertThat(out.toString(StandardCharsets.UTF_8).lines()).containsExactly(BEGUN, RESULT);
        } finally {
            left.countDown();
        }
    }

    // TODO-CASE An agent that is interrupted while it waits for its last call when it leaves still ends the stream of the messages of the server.
    @Test
    @DisplayName("an agent that is interrupted while it waits for its last call when it leaves still ends the stream of the messages of the server")
    void anInterruptedLeaveEndsTheStream() throws Exception {
        CountDownLatch opened = new CountDownLatch(1);
        CountDownLatch called = new CountDownLatch(1);
        CountDownLatch ended = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        streams = openStream(opened, done, ended);
        // the last call is not answered while the agent leaves
        calls = (exchange, _) -> {
            called.countDown();
            await(done);
            send(exchange, 200, "application/json", RESULT);
        };
        Thread agent = Thread.ofPlatform().start(() -> {
            try {
                pipe(new ByteArrayOutputStream()).run(new SequenceInputStream(inputUntil(opened, INITIALIZE, INITIALIZED),
                        inputUntil(called, CALL)));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        try {
            await(called);
            agent.interrupt();

            assertThat(ended.await(30, TimeUnit.SECONDS)).as("the stream of the messages of the server is ended").isTrue();
        } finally {
            done.countDown();
            agent.join(Duration.ofSeconds(30));
        }
    }

    // TODO-CASE When the agent takes no answers any more, no further message is sent, the reason is said once and the exit code tells the failure.
    @Test
    @DisplayName("when the agent takes no answers any more, no further message is sent, the reason is said once and the exit code tells the failure")
    void aLostOutputEndsTheProgram() throws Exception {
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        OutputStream broken = new OutputStream() {
            @Override
            public void write(int one) throws IOException {
                throw new IOException("the pipe is closed");
            }
        };

        int exit = pipe(broken, new PrintStream(errors, true, StandardCharsets.UTF_8), HeapAdmission.ofHeap(256L * 1024 * 1024, 1, MEMORY_WAIT))
                .run(input(INITIALIZE, INITIALIZED, CALL));

        assertThat(exit).isEqualTo(2);
        assertThat(errors.toString(StandardCharsets.UTF_8).lines()).singleElement().asString()
                .contains("cannot be written to the standard output");
        assertThat(calls()).isEmpty();
    }

    // TODO-CASE A message with the id null is no request: an answer that fails is told to nobody.
    @Test
    @DisplayName("a message with the id null is no request: an answer that fails is told to nobody")
    void anIdOfNullIsNoRequest() throws Exception {
        calls = (exchange, _) -> exchange.sendResponseHeaders(503, -1);

        assertThat(answersTo(INITIALIZE, INITIALIZED, CALL.replace("\"id\":7", "\"id\":null"))).containsExactly(BEGUN);
        assertThat(calls()).hasSize(1);
    }

    // TODO-CASE An answer whose id the server writes with other escapes than the agent is the answer: no error follows it.
    @Test
    @DisplayName("an answer whose id the server writes with other escapes than the agent is the answer: no error follows it")
    void anIdWithOtherEscapesIsTheSame() throws Exception {
        String answer = RESULT.replace("7", "\"a\\/\\u0031\"");
        calls = (exchange, _) -> send(exchange, 200, "application/json", answer);

        assertThat(answersTo(INITIALIZE, INITIALIZED, CALL.replace("\"id\":7", "\"id\":\"a/1\""))).containsExactly(BEGUN, answer);
    }

    // TODO-CASE A message of the server that is larger than an answer may be is not kept in memory as a whole: the call gets an error that says so.
    @ParameterizedTest
    @ValueSource(strings = {"application/json", "text/event-stream"})
    @DisplayName("a message of the server that is larger than an answer may be is not kept in memory as a whole: the call gets an error that says so")
    void aMessageBeyondTheLimitIsRefused(String type) throws Exception {
        calls = (exchange, _) -> {
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("data:".getBytes(StandardCharsets.UTF_8));
            byte[] piece = "x".repeat(1024 * 1024).getBytes(StandardCharsets.UTF_8);
            // more than the limit: the agent's program has to end the connection before the last piece
            for (int sent = 0; sent <= MAX_ANSWER / piece.length; sent++) {
                exchange.getResponseBody().write(piece);
            }
        };

        // reading what the server sends takes a slow machine longer than the calls get once the agent has left
        CountDownLatch answered = new CountDownLatch(1);
        ByteArrayOutputStream out = reading("\"id\":7", answered);
        assertThat(pipe(out).run(inputUntil(answered, INITIALIZE, INITIALIZED, CALL))).isZero();

        List<String> answers = out.toString(StandardCharsets.UTF_8).lines().toList();
        assertThat(answers).hasSize(2);
        assertThat(answers.getLast()).startsWith("{\"jsonrpc\":\"2.0\",\"id\":7,\"error\":{").contains("SERVER_ANSWER_TOO_LARGE: ");
    }

    // TODO-CASE A message beyond the threads of the calls waits for one of them: no further thread is started, and it is answered all the same.
    @Test
    @DisplayName("a message beyond the threads of the calls waits for one of them: no further thread is started, and it is "
            + "answered all the same")
    void theThreadsOfTheCallsHaveABound() throws Exception {
        CountDownLatch allTaken = new CountDownLatch(1);
        calls = (exchange, request) -> {
            await(allTaken);
            send(exchange, 200, "application/json", request.body().contains("\"id\":7") ? RESULT
                    : request.body().contains("\"id\":8") ? RESULT.replace("7", "8") : RESULT.replace("7", "9"));
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        McpStdioBridge pipe = pipe(out, System.err, HeapAdmission.ofHeap(256L * 1024 * 1024, 1, MEMORY_WAIT), 2);
        // the threads that a pipe starts are of the group of the thread that runs it, so only those of this pipe are counted
        ThreadGroup ofThePipe = new ThreadGroup("the-pipe-of-this-test");
        AtomicLong threads = new AtomicLong();
        // the end of the input is read when every message before it has been taken
        InputStream in = new SequenceInputStream(input(INITIALIZE, INITIALIZED, CALL, CALL.replace("7", "8"),
                CALL.replace("7", "9")), new InputStream() {
                    @Override
                    public int read() {
                        threads.set(Thread.getAllStackTraces().keySet().stream()
                                .filter(thread -> thread.getThreadGroup() == ofThePipe
                                        && thread.getName().startsWith("calls-to-the-server-"))
                                .count());
                        allTaken.countDown();
                        return -1;
                    }
                });

        FutureTask<Integer> run = new FutureTask<>(() -> pipe.run(in));
        Thread.ofPlatform().group(ofThePipe).start(run);

        assertThat(run.get(HANGS_SECONDS, TimeUnit.SECONDS)).isZero();
        assertThat(threads).hasValue(2);
        assertThat(out.toString(StandardCharsets.UTF_8).lines())
                .containsExactlyInAnyOrder(BEGUN, RESULT, RESULT.replace("7", "8"), RESULT.replace("7", "9"));
    }

    // TODO-CASE The text of an error is a text of JSON whatever stands in the message: quotation marks, backslashes and every control character are escaped.
    @Test
    @DisplayName("the text of an error is a text of JSON whatever stands in the message: quotation marks, backslashes and every control character are escaped")
    void anErrorIsJson() {
        assertThat(McpStdioBridge.error("a\u0000\u0007\t\"\\\u001f é"))
                .isEqualTo("{\"code\":-32000,\"message\":\"a\\u0000\\u0007\\u0009\\\"\\\\\\u001f é\"}");
    }

    /**
     * A stream of the messages of the server that says when it is open, keeps itself alive until {@code over}, and says when the
     * agent has ended it before that.
     */
    private static Behaviour openStream(CountDownLatch opened, CountDownLatch over, CountDownLatch ended) {
        return (exchange, _) -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            opened.countDown();
            try {
                while (!over.await(20, TimeUnit.MILLISECONDS)) {
                    exchange.getResponseBody().write(":\n".getBytes(StandardCharsets.UTF_8));
                    exchange.getResponseBody().flush();
                }
            } catch (IOException gone) {
                ended.countDown();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };
    }

    private static void await(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(HANGS_SECONDS, TimeUnit.SECONDS)) {
                throw new IOException("the test never went on");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        }
    }
}
