// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.jspecify.annotations.Nullable;

/**
 * A server on another computer as far as its clients can tell: HTTPS on the loopback address with a certificate of an authority of its own (made with the JDK's {@code keytool}), which
 * records each request and answers what the test says. Of the request's headers it records {@code Authorization} and the one the test names (the protocol version header of the product).
 */
public final class TlsStandIn implements AutoCloseable {
    private static final String PASSWORD = "changeit";

    public record Received(String path, @Nullable String authorization, @Nullable String protocolVersion, String body) {
    }

    public record Reply(int status, String body) {
    }

    private final HttpsServer server;
    private final ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor();
    private final byte[] certificate;
    public final List<Received> received = new CopyOnWriteArrayList<>();

    /**
     * @param folder where the key store of the certificate is made
     * @param protocolVersionHeader the name of the request header that {@link Received#protocolVersion()} records
     */
    public TlsStandIn(Path folder, String protocolVersionHeader, Function<Received, Reply> answers) throws IOException, GeneralSecurityException, InterruptedException {
        Objects.requireNonNull(protocolVersionHeader, "protocolVersionHeader");
        Path store = folder.resolve("stand-in.p12");
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1",
                "-alias", "server", "-dname", "CN=localhost", "-ext", "SAN=ip:127.0.0.1", "-validity", "2", "-storetype", "PKCS12", "-keystore", store.toString(),
                "-storepass", PASSWORD, "-keypass", PASSWORD).redirectErrorStream(true).redirectOutput(folder.resolve("keytool.out").toFile()).start();
        if (!keytool.waitFor(60, TimeUnit.SECONDS) || keytool.exitValue() != 0) {
            keytool.destroyForcibly();
            throw new IOException("keytool made no key: " + Files.readString(folder.resolve("keytool.out")));
        }
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, PASSWORD.toCharArray());
        }
        certificate = keys.getCertificate("server").getEncoded();
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, PASSWORD.toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, null);
        server = HttpsServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.setExecutor(requests);
        server.createContext("/", exchange -> {
            try (exchange) {
                Received request = new Received(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst(protocolVersionHeader), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                received.add(request);
                Reply reply = answers.apply(request);
                byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
        });
        server.start();
    }

    public String base() {
        return "https://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The certificate as the PEM file an installation is given. */
    public Path writeAuthority(Path file) throws IOException {
        String pem = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(certificate) + "\n-----END CERTIFICATE-----\n";
        return Files.writeString(file, pem);
    }

    @Override
    public void close() {
        server.stop(0);
        requests.shutdownNow();
    }
}
