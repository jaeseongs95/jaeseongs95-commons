// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a Firefox that cannot be started tells, without a browser: a task stands for its run and a small server for its connection. */
@Timeout(120)
@VeridgerKind("INT")
class FirefoxBrowserFailureTest {
    private static final Duration STUCK = Duration.ofSeconds(30);

    @TempDir
    Path work;

    // TODO-CASE A browser whose run failed before it offered a connection tells the failure of the run.
    @Test
    void theFailureOfTheRunIsTheCause() {
        IOException broken = new IOException("the profile could not be removed");
        FutureTask<@Nullable Void> run = new FutureTask<>(() -> {
            throw broken;
        });
        FirefoxBrowser browser = new FirefoxBrowser(run, STUCK);

        assertThatThrownBy(() -> FirefoxBrowser.connected(browser, work.resolve("never-written.json")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("did not offer a connection")
                .hasCause(broken);
    }

    // TODO-CASE A start that fails after the connection stays the failure when closing the browser fails too.
    @Test
    void aFailedCloseDoesNotReplaceTheFailureOfTheStart() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        FutureTask<@Nullable Void> run = new FutureTask<>(() -> {
            never.await();
            return null;
        });
        // The socket is closed before the executor waits for its task, so that a task still waiting for a client ends.
        try (ExecutorService server = Executors.newVirtualThreadPerTaskExecutor();
                ServerSocket listening = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Future<?> refusing = server.submit(() -> {
                refuseEveryCommand(listening);
                return null;
            });
            Path offer = Files.writeString(work.resolve("WebDriverBiDiServer.json"), "{\"ws_host\":\"127.0.0.1\",\"ws_port\":" + listening.getLocalPort() + "}");
            FirefoxBrowser browser = new FirefoxBrowser(run, STUCK);

            assertThatThrownBy(() -> FirefoxBrowser.connected(browser, offer))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageStartingWith("session.new failed")
                    .satisfies(failure -> assertThat(failure.getSuppressed()).singleElement()
                            .satisfies(closing -> assertThat(closing).hasMessageStartingWith("browser.close failed")));
            assertThat(run.isCancelled()).as("the run is ended also when the browser refuses to close").isTrue();
            refusing.get(60, TimeUnit.SECONDS);
        }
    }

    /** One WebSocket connection (RFC 6455) that answers every command with an error, until the client goes. */
    private static void refuseEveryCommand(ServerSocket listening) throws IOException, NoSuchAlgorithmException {
        try (Socket client = listening.accept()) {
            DataInputStream in = new DataInputStream(new BufferedInputStream(client.getInputStream()));
            OutputStream out = client.getOutputStream();
            Matcher key = Pattern.compile("(?im)^Sec-WebSocket-Key: *(\\S+)").matcher(head(in));
            if (!key.find()) {
                throw new IOException("no key of a WebSocket handshake");
            }
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                    .digest((key.group(1) + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            for (int id = 1; id <= 2; id++) {
                skipFrame(in);
                byte[] answer = ("{\"id\":" + id + ",\"type\":\"error\"}").getBytes(StandardCharsets.US_ASCII);
                out.write(0x81);
                out.write(answer.length);
                out.write(answer);
                out.flush();
            }
            // Reads until the client drops the connection, so that it is not closed before the answers are taken.
            drain(in);
        }
    }

    private static String head(InputStream in) throws IOException {
        StringBuilder head = new StringBuilder();
        while (head.indexOf("\r\n\r\n") < 0) {
            int next = in.read();
            if (next < 0) {
                throw new EOFException("the handshake ended early");
            }
            head.append((char) next);
        }
        return head.toString();
    }

    /** A frame of a client: two bytes, a longer length if the seven bits say so, the mask and the payload. */
    private static void skipFrame(DataInputStream in) throws IOException {
        in.readUnsignedByte();
        int length = in.readUnsignedByte() & 0x7f;
        if (length == 126) {
            length = in.readUnsignedShort();
        }
        in.readFully(new byte[4 + length]);
    }

    private static void drain(InputStream in) {
        try {
            in.transferTo(OutputStream.nullOutputStream());
        } catch (IOException reset) {
            // The client gave the connection up, which is the end waited for.
        }
    }
}
