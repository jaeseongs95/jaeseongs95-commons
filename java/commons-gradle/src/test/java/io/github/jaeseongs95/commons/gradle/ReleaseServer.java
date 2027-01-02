// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import io.github.jaeseongs95.commons.test.TlsStandIn;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * The place a release is downloaded from, for the tests of the download fragments: an HTTPS server on the loopback address that can
 * also cut an answer off and send a client to another address, beside a plain HTTP server that no client may reach. The curl of a
 * script that runs with {@link #environment()} trusts the certificate of the server.
 */
final class ReleaseServer implements AutoCloseable {
    private record Answer(int status, byte[] body, long length, String location) {
    }

    /** The paths that were asked for over plain HTTP. */
    final List<String> askedInTheClear = new CopyOnWriteArrayList<>();
    private final Map<String, Answer> answers = new ConcurrentHashMap<>();
    private final Path folder;
    private final HttpsServer server;
    private final HttpServer plain;

    ReleaseServer(Path folder) throws IOException, GeneralSecurityException, InterruptedException {
        this.folder = folder;
        KeyStore keys = KeyStore.getInstance("PKCS12");
        char[] password;
        Path authority = folder.resolve("authority.pem");
        // The stand-in server makes the certificate; its own answers cannot be cut off.
        try (TlsStandIn standIn = new TlsStandIn(folder, request -> new TlsStandIn.Reply(404, ""))) {
            standIn.writeAuthority(authority);
            password = standIn.trustStorePassword();
            try (InputStream in = Files.newInputStream(standIn.trustStore())) {
                keys.load(in, password);
            }
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, null);
        // curl reads this file from CURL_HOME. A certificate of a test has no revocation list, which the TLS of Windows asks for.
        Files.writeString(folder.resolve(".curlrc"), "cacert = \"" + authority.toString().replace('\\', '/') + "\"\nssl-no-revoke\n");
        plain = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        plain.createContext("/", exchange -> {
            askedInTheClear.add(exchange.getRequestURI().getPath());
            send(exchange, new Answer(200, "in the clear".getBytes(StandardCharsets.UTF_8), 12, ""));
        });
        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            send(exchange, answers.getOrDefault(path, new Answer(404, new byte[0], 0, "")));
        });
        plain.start();
        server.start();
    }

    private static void send(HttpExchange exchange, Answer answer) throws IOException {
        try (exchange) {
            if (!answer.location().isEmpty()) {
                exchange.getResponseHeaders().set("Location", answer.location());
            }
            exchange.sendResponseHeaders(answer.status(), answer.length() == 0 ? -1 : answer.length());
            if (answer.length() > 0) {
                OutputStream out = exchange.getResponseBody();
                out.write(answer.body());
                // Closing the exchange with bytes still announced ends the connection.
                out.flush();
            }
        }
    }

    String base() {
        return "https://127.0.0.1:" + server.getAddress().getPort();
    }

    String plainBase() {
        return "http://127.0.0.1:" + plain.getAddress().getPort();
    }

    void file(String path, String content) {
        byte[] body = content.getBytes(StandardCharsets.UTF_8);
        answers.put(path, new Answer(200, body, body.length, ""));
    }

    /** Serves {@code cut.jar} of the latest release with more bytes announced than are sent. */
    void cutOffLatestCutJar() {
        byte[] body = "half".getBytes(StandardCharsets.UTF_8);
        answers.put("/releases/latest/download/cut.jar", new Answer(200, body, body.length + 100L, ""));
    }

    void redirect(String path, String location) {
        answers.put(path, new Answer(302, new byte[0], 0, location));
    }

    /** What a script needs for its curl to reach this server. */
    Map<String, String> environment() {
        return Map.of("CURL_HOME", folder.toString(), "NO_PROXY", "127.0.0.1");
    }

    @Override
    public void close() {
        server.stop(0);
        plain.stop(0);
    }
}
