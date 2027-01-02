// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.github.jaeseongs95.commons.test.Awaiting;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One page of a headless Firefox, driven with WebDriver BiDi, which Firefox serves itself: the few commands that a check of
 * the layout needs. {@link HeadlessBrowser#run} keeps the process, so nothing of it stays behind.
 */
public final class FirefoxBrowser implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Duration stuck;
    private final HttpClient http = HttpClient.newHttpClient();
    private final LinkedBlockingQueue<JsonNode> answers = new LinkedBlockingQueue<>();
    private final FutureTask<@Nullable Void> process;
    private final Thread keeper;
    private @Nullable WebSocket socket;
    private String context = "";
    private int sent;

    /** Keeps {@code process}, the run of the browser, on a thread of its own until {@link #close()}. */
    private FirefoxBrowser(FutureTask<@Nullable Void> process, Duration stuck) {
        this.stuck = stuck;
        this.process = process;
        keeper = Thread.ofPlatform().daemon().name("firefox-keeper").start(process);
    }

    /**
     * Starts Firefox with a new profile under {@code work}. The test fails when the machine has none.
     *
     * @param settings where Firefox is looked for and how long it is waited for
     * @param work an existing temporary folder of the test, which gets the profile and the output of the browser
     * @return the page
     * @throws IOException when Firefox cannot be started
     * @throws InterruptedException when interrupted
     * @throws ExecutionException when Firefox ends instead of answering
     * @throws TimeoutException when Firefox does not answer
     */
    public static FirefoxBrowser start(BrowserSettings settings, Path work)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String executable = HeadlessBrowser.executable(settings.executables());
        Path profile = Files.createDirectories(work.resolve("profile"));
        // on Windows the program that is started hands over to another process and ends, unless it is told to wait for it
        List<String> command = List.of(executable, "--headless", "--no-remote", "--wait-for-browser",
                "--remote-debugging-port=0", "--profile", profile.toString(), "about:blank");
        FutureTask<@Nullable Void> run = new FutureTask<>(() -> {
            HeadlessBrowser.run(command, work.resolve("firefox.out"), work.resolve("firefox.err"), profile,
                    settings.lifetime(), settings.endWait());
            return null;
        });
        return connected(run, settings.stuck(), profile.resolve("WebDriverBiDiServer.json"));
    }

    /**
     * Keeps {@code process}, the run of the browser, and connects to it by what it writes to {@code server}; a browser that cannot
     * be connected is closed, and what closing it throws is added to the failure.
     */
    static FirefoxBrowser connected(FutureTask<@Nullable Void> process, Duration stuck, Path server)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        FirefoxBrowser browser = new FirefoxBrowser(process, stuck);
        try {
            browser.connect(server);
            return browser;
        } catch (Throwable failure) {
            try {
                browser.close();
            } catch (Throwable closing) {
                failure.addSuppressed(closing);
            }
            throw failure;
        }
    }

    private void connect(Path server) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        List<JsonNode> found = new ArrayList<>(1);
        boolean written = Awaiting.within(() -> {
            // the file is written after the start, and may be read while it is written
            if (Files.isRegularFile(server) && Files.readString(server).strip().endsWith("}")) {
                found.add(JSON.readTree(Files.readString(server)));
                return true;
            }
            return process.isDone();
        }, stuck);
        if (!written || found.isEmpty()) {
            throw new IllegalStateException("Firefox did not offer a connection", process.isDone() ? failureOfRun() : null);
        }
        JsonNode address = found.getFirst();
        socket = http.newWebSocketBuilder().buildAsync(URI.create("ws://" + address.path("ws_host").asString() + ":"
                + address.path("ws_port").asInt() + "/session"), new Listener()).get(stuck.toNanos(), TimeUnit.NANOSECONDS);
        ObjectNode session = JSON.createObjectNode();
        session.putObject("capabilities");
        call("session.new", session);
        context = call("browsingContext.getTree", JSON.createObjectNode()).path("contexts").path(0).path("context").asString();
    }

    /** What the run that has ended failed with, or {@code null} when the browser ended and nothing else went wrong. */
    private @Nullable Throwable failureOfRun() throws InterruptedException {
        try {
            process.get();
            return null;
        } catch (ExecutionException failed) {
            return failed.getCause();
        }
    }

    /**
     * Gives the page its size.
     *
     * @param width the width
     * @param height the height
     * @throws InterruptedException when interrupted
     * @throws ExecutionException when the command cannot be sent
     * @throws TimeoutException when Firefox does not answer
     */
    public void viewport(int width, int height) throws InterruptedException, ExecutionException, TimeoutException {
        ObjectNode params = JSON.createObjectNode().put("context", context);
        params.putObject("viewport").put("width", width).put("height", height);
        call("browsingContext.setViewport", params);
    }

    /**
     * Opens the address and waits until the page is complete.
     *
     * @param url the address
     * @throws InterruptedException when interrupted
     * @throws ExecutionException when the command cannot be sent
     * @throws TimeoutException when Firefox does not answer
     */
    public void open(String url) throws InterruptedException, ExecutionException, TimeoutException {
        call("browsingContext.navigate", JSON.createObjectNode().put("context", context).put("url", url).put("wait", "complete"));
    }

    /**
     * The text that the expression gives.
     *
     * @param expression a JavaScript expression
     * @return its value as a string
     * @throws InterruptedException when interrupted
     * @throws ExecutionException when the command cannot be sent
     * @throws TimeoutException when Firefox does not answer
     */
    public String evaluate(String expression) throws InterruptedException, ExecutionException, TimeoutException {
        ObjectNode params = JSON.createObjectNode().put("expression", "String(" + expression + ")").put("awaitPromise", true);
        params.putObject("target").put("context", context);
        JsonNode result = call("script.evaluate", params);
        if (!"success".equals(result.path("type").asString())) {
            throw new IllegalStateException("the script failed: " + result);
        }
        return result.path("result").path("value").asString();
    }

    /**
     * Waits until the condition holds in the page.
     *
     * @param condition a JavaScript expression
     * @throws InterruptedException when interrupted
     * @throws AssertionError when it does not hold in time
     */
    public void until(String condition) throws InterruptedException {
        Awaiting.until(() -> "true".equals(evaluate("Boolean(" + condition + ")")), stuck, "in Firefox: " + condition);
    }

    private JsonNode call(String method, ObjectNode params) throws InterruptedException, ExecutionException, TimeoutException {
        int id = ++sent;
        ObjectNode command = JSON.createObjectNode().put("id", id).put("method", method);
        command.set("params", params);
        Objects.requireNonNull(socket).sendText(command.toString(), true).get(stuck.toNanos(), TimeUnit.NANOSECONDS);
        while (true) {
            JsonNode answer = answers.poll(stuck.toNanos(), TimeUnit.NANOSECONDS);
            if (answer == null) {
                throw new TimeoutException("Firefox did not answer " + method);
            }
            if (answer.isMissingNode()) {
                answers.add(answer);
                throw new IllegalStateException("Firefox closed the connection before it answered " + method);
            }
            if (answer.path("id").asInt(0) == id) {
                if (!"success".equals(answer.path("type").asString())) {
                    throw new IllegalStateException(method + " failed: " + answer);
                }
                return answer.path("result");
            }
        }
    }

    @Override
    public void close() throws ExecutionException, TimeoutException {
        try {
            try {
                if (socket != null && !process.isDone()) {
                    call("browser.close", JSON.createObjectNode());
                    process.get(stuck.toNanos(), TimeUnit.NANOSECONDS);
                }
            } finally {
                // a keeper that is interrupted stops the processes and removes the profile
                process.cancel(true);
                keeper.join(stuck);
                http.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while Firefox ended", e);
        }
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                answers.add(JSON.readTree(text.toString()));
                text.setLength(0);
            }
            webSocket.request(1);
            return CompletableFuture.completedStage(null);
        }

        @Override
        public @Nullable CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            answers.add(MissingNode.getInstance());
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            answers.add(MissingNode.getInstance());
        }
    }
}
