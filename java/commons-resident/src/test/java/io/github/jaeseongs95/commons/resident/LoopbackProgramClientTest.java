// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.TimeBudget;

/** What the client sends to a program and what it says of what comes back. */
@VeridgerKind("INT")
class LoopbackProgramClientTest {

    private static final Duration LONG = Duration.ofSeconds(60);

    private static LoopbackProgramClient<TestAddress> client(boolean there) {
        return new LoopbackProgramClient<>("the program", "caller", _ -> there, LONG, LONG, 64 * 1024);
    }

    private static TestAddress address(int port) {
        return new TestAddress(port, 1, 1, "b", TestAddress.SECRET);
    }

    /** A program that reads the head of one request, gives the head to the test and answers with these bytes. */
    private static String answerOnce(ServerSocket program, String answer) {
        try (Socket taken = program.accept()) {
            InputStream request = taken.getInputStream();
            StringBuilder head = new StringBuilder();
            while (head.indexOf("\r\n\r\n") < 0) {
                int next = request.read();
                if (next < 0) {
                    return head.toString();
                }
                head.append((char) next);
            }
            taken.getOutputStream().write(answer.getBytes(StandardCharsets.US_ASCII));
            taken.shutdownOutput();
            // what was sent of the body, if anything
            int more = request.read();
            return head + (more < 0 ? "" : "BODY");
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static ServerSocket program() throws IOException {
        return new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    // TODO-CASE The status of any answer but 401 is the caller's to read; a 404 on one path says nothing about another.
    @Test
    @DisplayName("a 404 reaches the caller as a status")
    void theStatusIsTheCallers() throws Exception {
        try (ServerSocket program = program()) {
            CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> answerOnce(program, "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n"));

            int status = client(true).post(address(program.getLocalPort()), "/call", Map.of(), new byte[0], TimeBudget.after(LONG), (got, _, _) -> got);

            assertThat(status).isEqualTo(404);
            assertThat(request.join()).startsWith("POST /call HTTP/1.1\r\n").contains("Authorization: Basic "
                    + Base64.getEncoder().encodeToString(("caller:" + TestAddress.SECRET).getBytes(StandardCharsets.UTF_8)));
        }
    }

    // TODO-CASE A program that answers the head of a request with Expect and no continue gets no byte of the body.
    @Test
    @DisplayName("a body waits until the program takes it")
    void theBodyWaitsForContinue() throws Exception {
        try (ServerSocket program = program()) {
            CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> answerOnce(program, "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n"));

            int status = client(true).postUnbounded(address(program.getLocalPort()), "/command",
                    Map.of(LoopbackHttpConnection.EXPECT, LoopbackHttpConnection.CONTINUE_FIRST), "command".getBytes(StandardCharsets.UTF_8),
                    (got, _, _) -> got);

            assertThat(status).isEqualTo(404);
            assertThat(request.join()).doesNotContain("BODY");
        }
    }

    // TODO-CASE A connection to a program that has left its address, a 401 and a refused connection are all requests that were not taken.
    @Test
    @DisplayName("a request that was not taken says so")
    void notTaken() throws Exception {
        try (ServerSocket program = program()) {
            CompletableFuture<String> nothing = CompletableFuture.supplyAsync(() -> answerOnce(program, ""));
            assertThatThrownBy(() -> client(false).post(address(program.getLocalPort()), "/call", Map.of(), new byte[0], TimeBudget.after(LONG), (got, _, _) -> got))
                    .isInstanceOf(ResidentUnreachableException.class).hasMessageContaining("has left its address");
            assertThat(nothing.join()).as("nothing was sent").isEmpty();
        }
        try (ServerSocket program = program()) {
            CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> answerOnce(program, "HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n"));
            assertThatThrownBy(() -> client(true).post(address(program.getLocalPort()), "/call", Map.of(), new byte[0], TimeBudget.after(LONG), (got, _, _) -> got))
                    .isInstanceOf(ResidentUnreachableException.class).hasMessageContaining("does not know this client");
            request.join();
        }
        int closed;
        try (ServerSocket program = program()) {
            closed = program.getLocalPort();
        }
        assertThatThrownBy(() -> client(true).post(address(closed), "/call", Map.of(), new byte[0], TimeBudget.after(LONG), (got, _, _) -> got))
                .isInstanceOf(ResidentUnreachableException.class).hasMessageContaining("cannot be reached");
    }

    // TODO-CASE The answer is waited for only as long as the budget lasts.
    @Test
    @DisplayName("the budget bounds the wait for the answer")
    void theBudgetBoundsTheAnswer() throws IOException {
        // the connection is taken into the queue of the socket and never answered
        try (ServerSocket silent = program()) {
            assertThatThrownBy(() -> client(true).post(address(silent.getLocalPort()), "/call", Map.of(), new byte[0],
                    TimeBudget.after(Duration.ofSeconds(2)), (got, _, _) -> got))
                    .isInstanceOf(ResidentException.class).hasMessage("the program did not answer in time");
        }
    }

    // TODO-CASE A program that closes the connection without an answer has taken the call: the failure is not one of a request that was not taken.
    @Test
    @DisplayName("a connection closed without an answer is a failure")
    void aConnectionClosedWithoutAnAnswer() throws Exception {
        try (ServerSocket program = program()) {
            CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> answerOnce(program, ""));

            assertThatThrownBy(() -> client(true).post(address(program.getLocalPort()), "/call", Map.of(), new byte[0], TimeBudget.after(LONG),
                    (got, _, _) -> got))
                    .isInstanceOf(ResidentException.class).isNotInstanceOf(ResidentUnreachableException.class)
                    .hasMessage("the call to the program failed: EOFException");
            request.join();
        }
    }

    // TODO-CASE A call whose budget is spent asks nobody.
    @Test
    @DisplayName("a spent budget asks nobody")
    void aSpentBudgetAsksNobody() {
        assertThatThrownBy(() -> client(true).post(address(1), "/call", Map.of(), new byte[0], TimeBudget.after(Duration.ZERO), (got, _, _) -> got))
                .isInstanceOf(ResidentException.class).hasMessageContaining("ran out of its time before the program was asked");
    }
}
